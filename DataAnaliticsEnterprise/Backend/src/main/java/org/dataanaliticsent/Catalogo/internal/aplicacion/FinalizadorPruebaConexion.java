package org.dataanaliticsent.Catalogo.internal.aplicacion;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class FinalizadorPruebaConexion {
    private final RepositorioFuentes repo;private final AutorizacionApi permisos;
    public FinalizadorPruebaConexion(RepositorioFuentes repo,AutorizacionApi permisos){this.repo=repo;this.permisos=permisos;}
    @Transactional public void confirmar(FuenteDatos before,UUID actor,ConexionFuentesApi.Codigo code){
        repo.bloquearAdministracion();permisos.exigir(actor,SolicitudAcceso.recurso("m1.sources.connection.test",before.projectId(),SolicitudAcceso.TipoRecurso.SOURCE,before.id()));
        var now=repo.buscar(before.projectId(),before.id(),true).orElseThrow(()->new ConexionFuenteException(ConexionFuenteException.Codigo.CONFLICT)).fuente();
        if(!before.equals(now))throw new ConexionFuenteException(ConexionFuenteException.Codigo.CONFLICT);
        repo.auditarPrueba(now,actor,code.name());
    }
}
