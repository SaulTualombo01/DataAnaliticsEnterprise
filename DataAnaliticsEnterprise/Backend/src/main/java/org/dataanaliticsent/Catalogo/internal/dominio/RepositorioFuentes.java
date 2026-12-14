package org.dataanaliticsent.Catalogo.internal.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.dataanaliticsent.TroncoComun.autorizacion.AlcanceAutorizado;

/** Puerto exclusivo del caso de uso de fuentes; no concede autorización. */
public interface RepositorioFuentes {
    record Registro(FuenteDatos fuente,UUID organizationId,boolean destinoUtilizado){}
    void bloquearAdministracion();
    Optional<Registro> buscar(UUID proyecto,UUID fuente,boolean bloquear);
    List<Registro> listar(UUID proyecto,List<AlcanceAutorizado> alcances,String estado,String query,long offset,int limit);
    void crear(FuenteDatos fuente,UUID actor,String reason);
    void vincular(FuenteDatos anterior,FuenteDatos nueva,UUID actor);
    void auditarPrueba(FuenteDatos fuente,UUID actor,String resultado);
    void actualizar(FuenteDatos anterior,FuenteDatos nueva,UUID actor,String action,String reason);
}
