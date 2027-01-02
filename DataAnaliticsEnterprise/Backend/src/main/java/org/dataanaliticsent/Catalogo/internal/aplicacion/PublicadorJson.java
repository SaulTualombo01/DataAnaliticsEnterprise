package org.dataanaliticsent.Catalogo.internal.aplicacion;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.JsonApi;
import org.dataanaliticsent.Catalogo.JsonException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.dataanaliticsent.TroncoComun.errores.CorrelacionOperacionApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static org.dataanaliticsent.Catalogo.JsonException.Codigo.*;

/** Transacciones cortas posteriores a la lectura del archivo; reautoriza bajo el bloqueo administrativo. */
@Service
@Transactional
public class PublicadorJson {
    private final RepositorioFuentes fuentes;
    private final RepositorioJson datos;
    private final RepositorioCatalogo catalogo;
    private final AutorizacionApi permisos;
    private final CorrelacionOperacionApi correlacion;
    private final Clock clock;
    public PublicadorJson(RepositorioFuentes fuentes, RepositorioJson datos, RepositorioCatalogo catalogo,
            AutorizacionApi permisos, CorrelacionOperacionApi correlacion, Clock clock) {
        this.fuentes = fuentes; this.datos = datos; this.catalogo = catalogo;
        this.permisos = permisos; this.correlacion = correlacion; this.clock = clock;
    }

    public void registrar(ArchivoJson file, UUID actor) {
        fuentes.bloquearAdministracion();
        permisos.exigir(actor, SolicitudAcceso.proyecto("m1.sources.create", file.projectId()));
        datos.registrar(file);
    }

    public JsonApi.Descubrimiento publicar(UUID actor, FuenteDatos expected, ArchivoJson file, EsquemaJson schema) {
        fuentes.bloquearAdministracion();
        permisos.exigir(actor, SolicitudAcceso.recurso("m1.discovery.execute", expected.projectId(), SolicitudAcceso.TipoRecurso.SOURCE, expected.id()));
        var actual = fuentes.buscar(expected.projectId(), expected.id(), true).orElseThrow(() -> new JsonException(NOT_FOUND)).fuente();
        if (!actual.equals(expected)) throw new JsonException(REVISION);
        var now = clock.instant();
        UUID execution = UUID.randomUUID();
        String origin = "file:" + file.id() + (file.recordsPointer().isEmpty() ? "" : "#" + file.recordsPointer());
        var existing = datos.coleccion(expected.projectId(), expected.id());
        boolean created = existing.isEmpty();
        EstadoCatalogo state;
        if (created) {
            state = nuevo(expected, origin, schema, now);
            catalogo.registrarActivo(state, actor, correlacion.actual());
        } else {
            state = existing.get();
            if (!coincide(state, origin, schema)) throw new JsonException(STRUCTURE_CONFLICT);
        }
        datos.completar(expected, state, file, schema, actor, execution, correlacion.actual(), now, created);
        return new JsonApi.Descubrimiento(execution, expected.projectId(), expected.id(), expected.revision(), state.activo().id(),
            state.activo().metadataVersionId(), created ? "CREATED" : "UNCHANGED", state.campos().size(), schema.sampledRecords(), schema.sampleComplete(), now);
    }

    private static EstadoCatalogo nuevo(FuenteDatos fuente, String origin, EsquemaJson schema, java.time.Instant now) {
        UUID asset = UUID.randomUUID();
        var activo = new ActivoDatos(asset, fuente.projectId(), fuente.id(), fuente.name(), ActivoDatos.Tipo.JSON_COLLECTION,
            null, origin, ActivoDatos.Estado.ACTIVE, ActivoDatos.Origen.INFERRED, null, List.of(), UUID.randomUUID(), now, now, 0);
        var campos = new ArrayList<CampoDatos>();
        for (var c : schema.campos()) campos.add(new CampoDatos(UUID.randomUUID(), fuente.projectId(), asset, c.name(), c.path(),
            campos.size() + 1, c.nativeType(), c.type(), c.nullable(), null, List.of(), CampoDatos.Estado.ACTIVE));
        return new EstadoCatalogo(activo, campos, List.of());
    }

    private static boolean coincide(EstadoCatalogo state, String origin, EsquemaJson schema) {
        var a = state.activo();
        if (a.status() != ActivoDatos.Estado.ACTIVE || a.structureOrigin() != ActivoDatos.Origen.INFERRED
            || !a.originObjectPath().equals(origin) || state.campos().size() != schema.campos().size()) return false;
        for (int i = 0; i < schema.campos().size(); i++) {
            var c = schema.campos().get(i);
            var f = state.campos().get(i);
            if (!f.name().equals(c.name()) || !f.path().equals(c.path()) || f.position() != i + 1 || f.status() != CampoDatos.Estado.ACTIVE
                || !c.nativeType().equals(f.nativeType()) || f.logicalType() != c.type() || !Objects.equals(f.nullable(), c.nullable())) return false;
        }
        return true;
    }
}
