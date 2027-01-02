package org.dataanaliticsent.Catalogo.internal.aplicacion;
import java.time.Clock;
import java.util.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.Catalogo.ConexionFuentesApi.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.dataanaliticsent.TroncoComun.secretos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class ServicioConexionFuentes implements ConexionFuentesApi {
    private final IdentidadActualApi identidad;private final AutorizacionApi permisos;private final RepositorioFuentes repo;
    private final SecretosApi secretos;private final PoliticaConexionFuentes politica;private final PruebaConexionFuente acceso;
    private final FinalizadorPruebaConexion finalizador;private final Clock clock;
    public ServicioConexionFuentes(IdentidadActualApi identidad,AutorizacionApi permisos,RepositorioFuentes repo,SecretosApi secretos,
        PoliticaConexionFuentes politica,PruebaConexionFuente acceso,FinalizadorPruebaConexion finalizador,Clock clock){
        this.identidad=identidad;this.permisos=permisos;this.repo=repo;this.secretos=secretos;this.politica=politica;this.acceso=acceso;this.finalizador=finalizador;this.clock=clock;
    }
    private UUID actor(UUID p,UUID s,String permission,boolean write){
        var a=identidad.usuarioId();var r=SolicitudAcceso.recurso(permission,p,SolicitudAcceso.TipoRecurso.SOURCE,s);permisos.exigir(a,r);
        if(write){repo.bloquearAdministracion();permisos.exigir(a,r);}return a;
    }
    private FuenteDatos fuente(UUID p,UUID s,long expected,boolean lock){
        var f=repo.buscar(p,s,lock).orElseThrow(()->new ConexionFuenteException(ConexionFuenteException.Codigo.CONFLICT)).fuente();
        if(expected<0||f.revision()!=expected)throw new ConexionFuenteException(ConexionFuenteException.Codigo.CONFLICT);return f;
    }
    private static Credenciales dto(FuenteDatos f,SecretosApi.Referencia ref){return new Credenciales(f.id(),f.projectId(),f.revision(),ref==null?null:ref.revision(),ref==null?"needs_configuration":ref.status().name().toLowerCase(Locale.ROOT),ref!=null&&ref.status()!=SecretosApi.Estado.RETIRED);}
    private FuenteDatos vincular(FuenteDatos f,UUID reference,UUID actor){
        var next=new FuenteDatos(f.id(),f.projectId(),f.name(),f.type(),f.status(),f.configuration(),reference.toString(),f.createdBy(),f.createdAt(),clock.instant(),f.revision()+1);
        repo.vincular(f,next,actor);return next;
    }
    @Override @Transactional public Credenciales guardar(UUID p,UUID s,long expected,Long credentialRevision,CredencialConexion material,String reason){
        if(material==null)throw new ConexionFuenteException(ConexionFuenteException.Codigo.INVALID);
        try(material){
            UUID a=actor(p,s,"m1.sources.credentials.write",true);var f=fuente(p,s,expected,true);
            if(f.status()==FuenteDatos.Estado.RETIRED)throw new ConexionFuenteException(ConexionFuenteException.Codigo.SOURCE_DISABLED);
            var d=DestinoFuenteConexion.destino(f);politica.exigir(f.type(),d);
            var ref=credentialRevision==null?secretos.registrar(p,s,d,material,reason):secretos.reemplazar(p,s,DestinoFuenteConexion.referencia(f),credentialRevision,d,material,reason);
            return dto(vincular(f,ref.id(),a),ref);
        }
    }
    @Override @Transactional(readOnly=true) public Credenciales consultar(UUID p,UUID s){
        actor(p,s,"m1.sources.read",false);var f=repo.buscar(p,s,false).orElseThrow(()->new ConexionFuenteException(ConexionFuenteException.Codigo.CONFLICT)).fuente();
        UUID ref;try{ref=DestinoFuenteConexion.referencia(f);}catch(ConexionFuenteException e){return dto(f,null);}
        return dto(f,secretos.consultar(p,s,ref));
    }
    private Credenciales estado(UUID p,UUID s,long expected,long credentialRevision,String reason,boolean retired){
        UUID a=actor(p,s,"m1.sources.credentials.write",true);var f=fuente(p,s,expected,true);UUID ref=DestinoFuenteConexion.referencia(f);
        var next=retired?secretos.retirar(p,s,ref,credentialRevision,reason):secretos.deshabilitar(p,s,ref,credentialRevision,reason);
        return dto(vincular(f,next.id(),a),next);
    }
    @Override @Transactional public Credenciales retirar(UUID p,UUID s,long expected,long credentialRevision,String reason){return estado(p,s,expected,credentialRevision,reason,true);}
    @Override @Transactional public Credenciales deshabilitar(UUID p,UUID s,long expected,long credentialRevision,String reason){return estado(p,s,expected,credentialRevision,reason,false);}
    @Override public Prueba probar(UUID p,UUID s,long expected){
        UUID a=actor(p,s,"m1.sources.connection.test",false);var f=fuente(p,s,expected,false);long start=System.nanoTime();Codigo code;
        try{
            acceso.probar(f);code=Codigo.SUCCESS;
        }catch(ConexionFuenteException e){code=switch(e.codigo()){
            case AUTHENTICATION_FAILED->Codigo.AUTHENTICATION_FAILED;case ORIGIN_UNAVAILABLE->Codigo.ORIGIN_UNAVAILABLE;case TIMEOUT->Codigo.TIMEOUT;default->throw e;
        };}
        finalizador.confirmar(f,a,code);return new Prueba(s,p,f.revision(),code,(System.nanoTime()-start)/1_000_000,clock.instant());
    }
}
