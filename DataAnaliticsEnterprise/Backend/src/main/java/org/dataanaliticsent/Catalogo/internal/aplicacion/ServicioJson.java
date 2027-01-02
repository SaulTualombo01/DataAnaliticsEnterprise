package org.dataanaliticsent.Catalogo.internal.aplicacion;

import java.io.InputStream;
import java.time.Clock;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.JsonApi;
import org.dataanaliticsent.Catalogo.JsonException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static org.dataanaliticsent.Catalogo.JsonException.Codigo.*;

@Service
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class ServicioJson implements JsonApi {
    private final IdentidadActualApi identidad;
    private final AutorizacionApi permisos;
    private final RepositorioFuentes fuentes;
    private final RepositorioJson datos;
    private final AlmacenJson almacen;
    private final PublicadorJson publicador;
    private final Clock clock;
    public ServicioJson(IdentidadActualApi identidad, AutorizacionApi permisos, RepositorioFuentes fuentes,
            RepositorioJson datos, AlmacenJson almacen, PublicadorJson publicador, Clock clock) {
        this.identidad = identidad; this.permisos = permisos; this.fuentes = fuentes; this.datos = datos;
        this.almacen = almacen; this.publicador = publicador; this.clock = clock;
    }

    @Override public Archivo cargar(UUID project, String pointer, InputStream input) {
        if (project == null || input == null) throw new JsonException(INVALID);
        UUID actor = identidad.usuarioId();
        permisos.exigir(actor, SolicitudAcceso.proyecto("m1.sources.create", project));
        UUID id = UUID.randomUUID();
        var file = almacen.guardar(id, project, actor, pointer, input, clock.instant());
        try { publicador.registrar(file, actor); }
        catch (RuntimeException e) {
            // Un commit incierto puede haber registrado el archivo: solo se borra si la base confirma que no existe.
            try { if (datos.archivo(project, id).isEmpty()) almacen.descartar(id); }
            catch (RuntimeException cleanup) { LoggerFactory.getLogger(ServicioJson.class).warn("JSON requiere conciliación de almacenamiento; file_id={}", id); }
            throw e;
        }
        return new Archivo(file.id(), project, file.sizeBytes(), file.sha256(), file.recordsPointer(), file.fieldCount(),
            file.sampledRecords(), file.sampleComplete(), file.createdAt());
    }

    @Override public Descubrimiento descubrir(UUID project, UUID source, long revision) {
        if (project == null || source == null || revision < 0) throw new JsonException(INVALID);
        UUID actor = identidad.usuarioId();
        permisos.exigir(actor, SolicitudAcceso.recurso("m1.discovery.execute", project, SolicitudAcceso.TipoRecurso.SOURCE, source));
        var f = fuentes.buscar(project, source, false).orElseThrow(() -> new JsonException(NOT_FOUND)).fuente();
        if (f.revision() != revision) throw new JsonException(REVISION);
        if (f.type() != FuenteDatos.Tipo.JSON || f.status() != FuenteDatos.Estado.ENABLED) throw new JsonException(SOURCE_STATE);
        var file = datos.archivo(project, UUID.fromString(f.configuration().get("file_ref"))).orElseThrow(() -> new JsonException(NOT_FOUND));
        if (!file.recordsPointer().equals(f.configuration().get("records_pointer"))) throw new JsonException(INVALID);
        return publicador.publicar(actor, f, file, almacen.analizar(file));
    }
}
