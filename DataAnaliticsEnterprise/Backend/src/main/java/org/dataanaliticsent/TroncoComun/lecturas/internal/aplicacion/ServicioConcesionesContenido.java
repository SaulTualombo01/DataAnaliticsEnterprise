package org.dataanaliticsent.TroncoComun.lecturas.internal.aplicacion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.time.Clock;
import java.util.*;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.dataanaliticsent.TroncoComun.lecturas.*;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.RepositorioConcesiones;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static org.dataanaliticsent.TroncoComun.lecturas.LecturasException.Codigo.*;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@Service
@Transactional
public class ServicioConcesionesContenido implements ConcesionesContenidoApi {
    private static final Set<String> ALLOWED=Set.of("tc13.reads.create","tc13.content.read","tc13.reads.receipts.read");
    private final IdentidadActualApi identidad;private final AutorizacionApi permisos;private final RepositorioConcesiones datos;
    private final List<ProveedorRecursosAutorizacion> recursos;private final Clock clock;
    public ServicioConcesionesContenido(IdentidadActualApi identidad,AutorizacionApi permisos,RepositorioConcesiones datos,List<ProveedorRecursosAutorizacion> recursos,Clock clock){this.identidad=identidad;this.permisos=permisos;this.datos=datos;this.recursos=List.copyOf(recursos);this.clock=clock;}
    private static LecturasException error(LecturasException.Codigo c){return new LecturasException(c);}
    private UUID actor(UUID org,UUID project,String permission,boolean write,boolean active){
        if(org==null||project==null)throw error(INVALID);UUID actor=identidad.usuarioId();var request=SolicitudAcceso.organizacion(permission,org);permisos.exigir(actor,request);
        if(write){datos.bloquear();permisos.exigir(actor,request);}
        if(!datos.proyecto(org,project,active))throw error(NOT_FOUND);return actor;
    }
    private static String reason(String r){if(r==null||r.isBlank()||r.length()>500||r.codePoints().anyMatch(Character::isISOControl))throw error(INVALID);return r.strip();}
    @Override public List<Concesion> conceder(UUID org,UUID project,Alta s){
        UUID actor=actor(org,project,"tc.company.roles.assign",true,true);
        if(s==null||s.assignment_id()==null||s.resource_id()==null||!Set.of("SOURCE","ASSET").contains(s.resource_scope())||s.permissions()==null||s.permissions().isEmpty()||s.permissions().size()>3||new HashSet<>(s.permissions()).size()!=s.permissions().size()||!ALLOWED.containsAll(s.permissions()))throw error(INVALID);
        String reason=reason(s.reason());var target=datos.asignacion(project,s.assignment_id()).orElseThrow(()->error(NOT_FOUND));
        if(!target.active()||actor.equals(target.userId()))throw error(CONFLICT);
        var type=SolicitudAcceso.TipoRecurso.valueOf(s.resource_scope());var resource=new SolicitudAcceso.Recurso(type,s.resource_id());
        var candidates=recursos.stream().filter(p->p.soporta(type)).map(p->p.resolver(resource)).flatMap(Optional::stream).filter(h->h.proyectoId().equals(project)&&h.corresponde(resource)).toList();
        if(candidates.size()!=1)throw error(NOT_FOUND);var h=candidates.getFirst();
        if(!datos.cubre(s.assignment_id(),h.fuenteId(),h.activoId()))throw error(CONFLICT);
        var result=new ArrayList<Concesion>();var now=clock.instant();
        try{for(String permission:s.permissions()){
            var grant=new Concesion(UUID.randomUUID(),project,s.assignment_id(),permission,s.resource_scope(),s.resource_id(),actor,now,"active",null,null);
            datos.insertar(grant,h.fuenteId());datos.auditar(actor,project,grant.id(),"tc13.grants.create",reason);result.add(grant);
        }}catch(DataIntegrityViolationException e){throw error(CONFLICT);}
        return List.copyOf(result);
    }
    @Override @Transactional(readOnly=true) public Pagina listar(UUID org,UUID project,UUID assignment,int page,int size){
        actor(org,project,"tc.company.roles.read",false,false);
        if(assignment==null||page<1||size<1||size>100)throw error(INVALID);
        datos.asignacion(project,assignment).orElseThrow(()->error(NOT_FOUND));
        var rows=datos.listar(project,assignment,size+1,((long)page-1)*size);
        return new Pagina(rows.stream().limit(size).toList(),page,size,rows.size()>size);
    }
    @Override public void revocar(UUID org,UUID project,UUID id,String reason){
        UUID actor=actor(org,project,"tc.company.roles.revoke",true,false);reason=reason(reason);
        var g=datos.buscar(project,id).orElseThrow(()->error(NOT_FOUND));
        if(g.status().equals("revoked"))return;
        datos.revocar(g,actor,clock.instant());datos.auditar(actor,project,g.id(),"tc13.grants.revoke",reason);
    }
}
