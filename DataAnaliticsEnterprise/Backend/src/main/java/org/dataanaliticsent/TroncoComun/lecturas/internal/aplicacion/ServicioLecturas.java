package org.dataanaliticsent.TroncoComun.lecturas.internal.aplicacion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.time.Clock;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.dataanaliticsent.TroncoComun.errores.CorrelacionOperacionApi;
import org.dataanaliticsent.TroncoComun.lecturas.*;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.RepositorioLecturas;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.LectorContenidoCsv;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static org.dataanaliticsent.TroncoComun.lecturas.LecturasException.Codigo.*;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@Service
@Transactional(propagation=Propagation.NOT_SUPPORTED)
public class ServicioLecturas implements LecturasApi {
    private final IdentidadActualApi identidad;private final AutorizacionApi permisos;private final List<ProveedorOrigenLectura> proveedores;
    private final RepositorioLecturas datos;private final PublicadorLecturas publicador;private final CorrelacionOperacionApi correlacion;
    private final Clock clock;private final LectorContenidoCsv lector;private final Semaphore slots;private final LimitesLecturas limites;
    public ServicioLecturas(IdentidadActualApi identidad,AutorizacionApi permisos,List<ProveedorOrigenLectura> proveedores,
        RepositorioLecturas datos,PublicadorLecturas publicador,CorrelacionOperacionApi correlacion,Clock clock,LectorContenidoCsv lector,LimitesLecturas limites){
        this.identidad=identidad;this.permisos=permisos;this.proveedores=List.copyOf(proveedores);this.datos=datos;this.publicador=publicador;this.correlacion=correlacion;this.clock=clock;this.lector=lector;this.limites=limites;this.slots=new Semaphore(limites.getMaxConcurrent());
    }
    private void validar(Solicitud s){
        if(s==null||s.asset_id()==null||s.metadata_version_id()==null||s.field_ids()==null||s.field_ids().isEmpty()||s.field_ids().size()>100||new HashSet<>(s.field_ids()).size()!=s.field_ids().size()||s.max_rows()<1||s.max_rows()>limites.getMaxRows()||s.max_bytes()<2||s.max_bytes()>limites.getMaxBytes()||s.timeout_ms()<1||s.timeout_ms()>limites.getMaxTimeoutMs()||s.mode()==null||!Set.of("live","capture").contains(s.mode()))throw new LecturasException(INVALID);
    }
    private void autorizar(UUID actor,UUID project,UUID asset){for(String permission:List.of("tc13.reads.create","tc13.content.read"))permisos.exigir(actor,SolicitudAcceso.recurso(permission,project,SolicitudAcceso.TipoRecurso.ASSET,asset));}
    @Override public Resultado leer(UUID project,Solicitud s){
        validar(s);if(project==null)throw new LecturasException(INVALID);long deadline=System.nanoTime()+s.timeout_ms()*1_000_000L;
        UUID actor=identidad.usuarioId();autorizar(actor,project,s.asset_id());
        if(!s.mode().equals("live"))throw new LecturasException(CAPTURE_UNAVAILABLE);
        if(!slots.tryAcquire())throw new LecturasException(BUSY);
        try{
            if(datos.contar(project,clock.instant().minus(LimitesLecturas.VENTANA_RECIBOS))>=limites.getMaxReceiptsPerProject())throw new LecturasException(QUOTA);
            if(proveedores.size()!=1)throw new LecturasException(UNSUPPORTED_CONNECTOR);var provider=proveedores.getFirst();
            var origin=provider.resolver(project,s.asset_id(),s.metadata_version_id(),s.field_ids());
            LectorContenidoCsv.Lectura result;
            try{result=provider.conContenido(origin,deadline,r->lector.leer(r,origin,s,deadline));}
            catch(ProveedorOrigenLectura.TiempoAgotado e){result=new LectorContenidoCsv.Lectura(List.of(),"TIMEOUT",2);}
            catch(ProveedorOrigenLectura.OrigenNoVerificado e){result=new LectorContenidoCsv.Lectura(List.of(),"SOURCE_INCOMPLETE",2);}
            boolean complete=result.partialReason()==null;var rows=result.records();
            var receipt=new Recibo(UUID.randomUUID(),UUID.randomUUID(),correlacion.actual(),origin.organizationId(),project,origin.sourceId(),s.asset_id(),s.metadata_version_id(),s.field_ids(),clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS),"live",complete?"COMPLETED":"FAILED",new Alcance("asset",complete,result.partialReason()),new Conteos(rows.size(),complete?(long)rows.size():null,result.bytes(),complete&&!rows.isEmpty()?1.0:null),null,"raw_cells_v1");
            publicador.publicar(actor,provider,origin,receipt);autorizar(actor,project,s.asset_id());
            return new Resultado(receipt,rows);
        }finally{slots.release();}
    }
    @Override public Optional<Recibo> consultar(UUID project,UUID id){
        if(project==null||id==null)throw new LecturasException(INVALID);UUID actor=identidad.usuarioId();
        if(permisos.alcancesPermitidos(actor,"tc13.reads.receipts.read",project).isEmpty())permisos.exigir(actor,SolicitudAcceso.proyecto("tc13.reads.receipts.read",project));
        var result=datos.buscar(project,id);
        result.ifPresent(r->permisos.exigir(actor,SolicitudAcceso.recurso("tc13.reads.receipts.read",project,SolicitudAcceso.TipoRecurso.ASSET,r.asset_id())));
        return result;
    }
}
