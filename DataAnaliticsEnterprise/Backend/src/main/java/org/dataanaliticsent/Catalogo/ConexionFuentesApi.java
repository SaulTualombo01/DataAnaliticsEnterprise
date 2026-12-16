package org.dataanaliticsent.Catalogo;
import java.time.Instant;
import java.util.UUID;
import org.dataanaliticsent.TroncoComun.secretos.CredencialPostgres;
/** Fachada autorizada; el material se consume/cierra y nunca se devuelve. */
public interface ConexionFuentesApi {
    record Credenciales(UUID sourceId,UUID projectId,long sourceRevision,Long credentialRevision,String status,boolean configured){}
    enum Codigo { SUCCESS, AUTHENTICATION_FAILED, ORIGIN_UNAVAILABLE, TIMEOUT }
    record Prueba(UUID sourceId,UUID projectId,long sourceRevision,Codigo code,long durationMs,Instant checkedAt){}
    Credenciales guardar(UUID project,UUID source,long expectedRevision,Long expectedCredentialRevision,CredencialPostgres material,String reason);
    Credenciales consultar(UUID project,UUID source);
    Credenciales retirar(UUID project,UUID source,long expectedRevision,long expectedCredentialRevision,String reason);
    Credenciales deshabilitar(UUID project,UUID source,long expectedRevision,long expectedCredentialRevision,String reason);
    Prueba probar(UUID project,UUID source,long expectedRevision);
}
