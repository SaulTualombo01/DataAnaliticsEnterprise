package org.dataanaliticsent.Catalogo.internal.aplicacion;

import java.net.URI;
import java.time.Clock;
import java.util.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.Catalogo.FuentesApi.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ServicioFuentes implements FuentesApi {
    private final IdentidadActualApi identidad;
    private final AutorizacionApi permisos;
    private final RepositorioFuentes datos;
    private final Clock clock;
    private final boolean local;
    private final RepositorioCsv archivos;
    private final RepositorioJson archivosJson;
    public ServicioFuentes(IdentidadActualApi identidad,AutorizacionApi permisos,RepositorioFuentes datos,Clock clock,@org.springframework.beans.factory.annotation.Value("${tic.secrets.allow-local-insecure:false}") boolean local,RepositorioCsv archivos,RepositorioJson archivosJson){
        this.identidad=identidad;this.permisos=permisos;this.datos=datos;this.clock=clock;this.local=local;this.archivos=archivos;this.archivosJson=archivosJson;
    }
    private static FuentesException error(FuentesException.Tipo t){return new FuentesException(t);}
    private static String texto(String s,int max){
        if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw error(FuentesException.Tipo.INVALIDA);
        return s.strip();
    }
    private static UUID id(UUID id){if(id==null)throw error(FuentesException.Tipo.INVALIDA);return id;}
    private static UUID archivo(Map<String,String> map){
        try{
            String ref=map.get("file_ref");UUID file=UUID.fromString(ref);
            if(file.toString().equals(ref))return file;
        }catch(IllegalArgumentException|NullPointerException e){throw error(FuentesException.Tipo.INVALIDA);}
        throw error(FuentesException.Tipo.INVALIDA);
    }
    private Map<String,String> configuration(UUID project,Tipo type,Map<String,String> map){
        if(type==Tipo.CSV){
            if(map==null||!map.keySet().equals(Set.of("file_ref","encoding","delimiter"))||!"utf-8".equals(map.get("encoding")))throw error(FuentesException.Tipo.INVALIDA);
            var registered=archivos.archivo(project,archivo(map)).orElseThrow(()->error(FuentesException.Tipo.INVALIDA));
            if(!registered.delimiter().equals(map.get("delimiter")))throw error(FuentesException.Tipo.INVALIDA);
            return Map.copyOf(map);
        }
        if(type==Tipo.JSON){
            if(map==null||!map.keySet().equals(Set.of("file_ref","records_pointer")))throw error(FuentesException.Tipo.INVALIDA);
            var registered=archivosJson.archivo(project,archivo(map)).orElseThrow(()->error(FuentesException.Tipo.INVALIDA));
            if(!registered.recordsPointer().equals(map.get("records_pointer")))throw error(FuentesException.Tipo.INVALIDA);
            return Map.copyOf(map);
        }
        if(type!=Tipo.POSTGRESQL&&type!=Tipo.MYSQL)throw error(FuentesException.Tipo.INVALIDA);
        try {
            if(map==null||!(map.keySet().equals(Set.of("host","port","database"))||map.keySet().equals(Set.of("host","port","database","sslmode"))))throw error(FuentesException.Tipo.INVALIDA);
            String host=texto(map.get("host"),253),port=texto(map.get("port"),5),database=texto(map.get("database"),200);
            if(type==Tipo.MYSQL&&(database.length()>64||Set.of("mysql","information_schema","performance_schema","sys").contains(database.toLowerCase(java.util.Locale.ROOT))))throw error(FuentesException.Tipo.INVALIDA);
            if(!port.matches("[0-9]{1,5}")||Integer.parseInt(port)<1||Integer.parseInt(port)>65535)throw error(FuentesException.Tipo.INVALIDA);
            if(host.chars().anyMatch(c->"@/?#%\\".indexOf(c)>=0))throw error(FuentesException.Tipo.INVALIDA);
            if(new URI("postgresql",null,host,Integer.parseInt(port),null,null,null).getHost()==null)throw error(FuentesException.Tipo.INVALIDA);
            var result=new HashMap<String,String>(Map.of("host",host,"port",Integer.toString(Integer.parseInt(port)),"database",database));
            String tls=map.getOrDefault("sslmode","verify-full");
            if(tls==null||!Set.of("verify-full","disable").contains(tls)||("disable".equals(tls)&&!(local&&Set.of("localhost","127.0.0.1").contains(host))))throw error(FuentesException.Tipo.INVALIDA);
            if(tls.equals("disable"))result.put("sslmode",tls);return Map.copyOf(result);
        } catch(java.net.URISyntaxException|NumberFormatException e){throw error(FuentesException.Tipo.INVALIDA);}
    }
    private UUID escribir(UUID project,UUID source,String permission){
        UUID actor=identidad.usuarioId();id(project);
        var request=source==null?SolicitudAcceso.proyecto(permission,project):SolicitudAcceso.recurso(permission,project,SolicitudAcceso.TipoRecurso.SOURCE,source);
        permisos.exigir(actor,request);datos.bloquearAdministracion();permisos.exigir(actor,request);return actor;
    }
    private static Recibo recibo(FuenteDatos f){return new Recibo(f.id(),f.projectId(),Estado.valueOf(f.status().name()),f.revision(),f.updatedAt());}
    private static Resumen resumen(RepositorioFuentes.Registro r){var f=r.fuente();return new Resumen(f.id(),r.organizationId(),f.projectId(),f.name(),Tipo.valueOf(f.type().name()),Estado.valueOf(f.status().name()),f.revision(),f.createdAt(),f.updatedAt());}
    private RepositorioFuentes.Registro modificar(UUID project,UUID source,long revision){
        if(revision<0)throw error(FuentesException.Tipo.INVALIDA);
        var r=datos.buscar(project,id(source),true).orElseThrow(()->error(FuentesException.Tipo.NO_DISPONIBLE));
        if(r.fuente().revision()!=revision)throw error(FuentesException.Tipo.REVISION);return r;
    }
    @Override public Recibo registrar(Alta s){
        if(s==null)throw error(FuentesException.Tipo.INVALIDA);
        UUID actor=escribir(s.projectId(),null,"m1.sources.create");
        String name=texto(s.name(),200),reason=texto(s.reason(),500);var config=configuration(s.projectId(),s.type(),s.configuration());var now=clock.instant();
        var f=new FuenteDatos(UUID.randomUUID(),s.projectId(),name,FuenteDatos.Tipo.valueOf(s.type().name()),FuenteDatos.Estado.DISABLED,config,null,actor,now,now,0);
        datos.crear(f,actor,reason);return recibo(f);
    }
    @Override @Transactional(readOnly=true) public Optional<Detalle> consultar(UUID project,UUID source){
        UUID actor=identidad.usuarioId();permisos.exigir(actor,SolicitudAcceso.recurso("m1.sources.read",id(project),SolicitudAcceso.TipoRecurso.SOURCE,id(source)));
        return datos.buscar(project,source,false).map(r->new Detalle(resumen(r),r.fuente().configuration()));
    }
    @Override @Transactional(readOnly=true) public Pagina listar(UUID project,Estado state,String query,int page,int size){
        UUID actor=identidad.usuarioId();id(project);
        if(page<1||size<1||size>100)throw error(FuentesException.Tipo.INVALIDA);
        if(query!=null)query=texto(query,200);
        var scopes=permisos.alcancesPermitidos(actor,"m1.sources.read",project);
        if(scopes.isEmpty())permisos.exigir(actor,SolicitudAcceso.proyecto("m1.sources.read",project));
        var rows=datos.listar(project,scopes,state==null?null:state.name().toLowerCase(Locale.ROOT),query,((long)page-1)*size,size+1);
        return new Pagina(rows.stream().limit(size).map(ServicioFuentes::resumen).toList(),page,size,rows.size()>size);
    }
    @Override public Recibo editar(Edicion s){
        if(s==null)throw error(FuentesException.Tipo.INVALIDA);
        UUID actor=escribir(s.projectId(),id(s.sourceId()),"m1.sources.update");var r=modificar(s.projectId(),s.sourceId(),s.expectedRevision());var f=r.fuente();
        String name=texto(s.name(),200),reason=texto(s.reason(),500);var config=configuration(s.projectId(),Tipo.valueOf(f.type().name()),s.configuration());
        if(f.status()==FuenteDatos.Estado.RETIRED)throw error(FuentesException.Tipo.ESTADO);
        boolean changed=!f.configuration().equals(config);
        if(changed&&(f.status()!=FuenteDatos.Estado.DISABLED||f.credentialRef()!=null||r.destinoUtilizado()))throw error(FuentesException.Tipo.DESTINO_PROTEGIDO);
        if(f.name().equals(name)&&!changed)return recibo(f);
        var next=new FuenteDatos(f.id(),f.projectId(),name,f.type(),f.status(),config,f.credentialRef(),f.createdBy(),f.createdAt(),clock.instant(),f.revision()+1);
        datos.actualizar(f,next,actor,"m1.sources.update",reason);return recibo(next);
    }
    @Override public Recibo cambiarEstado(UUID project,UUID source,Transicion operation,long revision,String reason){
        if(operation==null)throw error(FuentesException.Tipo.INVALIDA);
        String action=switch(operation){case ENABLE->"m1.sources.enable";case DISABLE->"m1.sources.disable";case RETIRE->"m1.sources.retire";};
        UUID actor=escribir(project,id(source),action);reason=texto(reason,500);var f=modificar(project,source,revision).fuente();
        var state=switch(operation){case ENABLE->FuenteDatos.Estado.ENABLED;case DISABLE->FuenteDatos.Estado.DISABLED;case RETIRE->FuenteDatos.Estado.RETIRED;};
        if(f.status()==state)return recibo(f);
        if(f.status()==FuenteDatos.Estado.RETIRED)throw error(FuentesException.Tipo.ESTADO);
        var next=new FuenteDatos(f.id(),f.projectId(),f.name(),f.type(),state,f.configuration(),f.credentialRef(),f.createdBy(),f.createdAt(),clock.instant(),f.revision()+1);
        datos.actualizar(f,next,actor,action,reason);return recibo(next);
    }
}
