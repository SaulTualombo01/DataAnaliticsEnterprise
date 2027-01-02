package org.dataanaliticsent.Catalogo.internal.aplicacion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.dataanaliticsent.Catalogo.ConflictoCatalogoException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transacción corta de plataforma, posterior a cerrar la conexión del origen. */
@Service
public class PublicadorDescubrimiento {
    private final AutorizacionApi autorizacion;
    private final RepositorioCatalogo datos;
    private final RepositorioFuentes fuentes;
    public PublicadorDescubrimiento(AutorizacionApi autorizacion, RepositorioCatalogo datos,RepositorioFuentes fuentes) {
        this.autorizacion=autorizacion; this.datos=datos;this.fuentes=fuentes;
    }
    @Transactional
    public ResultadoPublicacion publicar(UUID actor, FuenteDatos fuente, List<String> schemas, List<EstadoCatalogo> estados,
            UUID requestId, Instant instante) {
        fuentes.bloquearAdministracion();
        autorizacion.exigir(actor,SolicitudAcceso.recurso("m1.discovery.execute",fuente.projectId(),
                SolicitudAcceso.TipoRecurso.SOURCE,fuente.id()));
        try { return datos.registrarDescubrimiento(fuente,schemas,estados,actor,requestId,instante); }
        catch (DataIntegrityViolationException conflicto) { throw new ConflictoCatalogoException(); }
    }
}
