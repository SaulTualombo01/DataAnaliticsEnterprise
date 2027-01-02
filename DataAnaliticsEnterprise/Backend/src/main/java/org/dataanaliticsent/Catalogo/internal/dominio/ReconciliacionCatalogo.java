package org.dataanaliticsent.Catalogo.internal.dominio;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.dataanaliticsent.Catalogo.DescubrimientoPostgresApi.Cambio;

/**
 * M1-11: reconcilia un descubrimiento completo con el catálogo vigente sin duplicar.
 * Conserva los IDs de activos, campos y restricciones ya catalogados y el contenido manual
 * (descripciones y sinónimos). Solo un cambio técnico efectivo produce una versión nueva.
 */
public final class ReconciliacionCatalogo {
    private ReconciliacionCatalogo() { }

    /** Estado a persistir. En UNCHANGED es el vigente; versionAnterior es null solo en CREATED. */
    public record Plan(EstadoCatalogo estado, Cambio cambio, UUID versionAnterior) { }

    public static LocalizadorTabla localizador(ActivoDatos activo) {
        return new LocalizadorTabla(activo.originNamespace(), activo.originObjectPath());
    }

    public static List<Plan> reconciliar(List<EstadoCatalogo> lote, Map<LocalizadorTabla,EstadoCatalogo> vigentes,
            Instant ahora, Supplier<UUID> ids) {
        Map<UUID,UUID> activos = new HashMap<>();
        for (EstadoCatalogo nuevo : lote) {
            EstadoCatalogo vigente = vigentes.get(localizador(nuevo.activo()));
            activos.put(nuevo.activo().id(), vigente == null ? nuevo.activo().id() : vigente.activo().id());
        }
        List<Plan> planes = new ArrayList<>();
        for (EstadoCatalogo nuevo : lote) {
            EstadoCatalogo vigente = vigentes.get(localizador(nuevo.activo()));
            if (vigente == null) planes.add(new Plan(new EstadoCatalogo(nuevo.activo(),nuevo.campos(),restricciones(nuevo,activos,Map.of(),List.of())),Cambio.CREATED,null));
            else if (vigente.activo().status() == ActivoDatos.Estado.RETIRED) planes.add(new Plan(vigente,Cambio.UNCHANGED,vigente.activo().metadataVersionId()));
            else planes.add(actualizar(nuevo,vigente,activos,ahora,ids));
        }
        return planes;
    }

    /** Activos activos del alcance descubierto que el origen ya no devuelve: pasan a missing con versión nueva. */
    public static List<Plan> ausentes(Collection<EstadoCatalogo> vigentes, Set<String> alcance, Set<LocalizadorTabla> descubiertos,
            Instant ahora, Supplier<UUID> ids) {
        List<Plan> planes = new ArrayList<>();
        for (EstadoCatalogo v : vigentes) {
            ActivoDatos a = v.activo();
            if (a.status() != ActivoDatos.Estado.ACTIVE || !alcance.contains(a.originNamespace()) || descubiertos.contains(localizador(a))) continue;
            var activo = new ActivoDatos(a.id(),a.projectId(),a.sourceId(),a.name(),a.kind(),a.originNamespace(),a.originObjectPath(),
                    ActivoDatos.Estado.MISSING,a.structureOrigin(),a.businessDescription(),a.synonyms(),ids.get(),ahora,ahora,a.revision()+1);
            planes.add(new Plan(new EstadoCatalogo(activo,v.campos(),v.restricciones()),Cambio.CHANGED,a.metadataVersionId()));
        }
        return planes;
    }

    private static Plan actualizar(EstadoCatalogo nuevo, EstadoCatalogo vigente, Map<UUID,UUID> activos, Instant ahora, Supplier<UUID> ids) {
        ActivoDatos v = vigente.activo(), n = nuevo.activo();
        Map<String,CampoDatos> porRuta = new HashMap<>();
        for (CampoDatos c : vigente.campos()) {
            if (c.status() == CampoDatos.Estado.ACTIVE || !porRuta.containsKey(c.path())) porRuta.put(c.path(),c);
        }
        Map<UUID,UUID> campos = new HashMap<>();
        List<CampoDatos> resultado = new ArrayList<>();
        Set<UUID> usados = new HashSet<>();
        for (CampoDatos c : nuevo.campos()) {
            CampoDatos previo = porRuta.get(c.path());
            UUID id = previo == null ? c.id() : previo.id();
            campos.put(c.id(),id);
            usados.add(id);
            resultado.add(new CampoDatos(id,v.projectId(),v.id(),c.name(),c.path(),c.position(),c.nativeType(),c.logicalType(),c.nullable(),
                    previo == null ? c.businessDescription() : previo.businessDescription(),
                    previo == null ? c.synonyms() : previo.synonyms(),CampoDatos.Estado.ACTIVE));
        }
        for (CampoDatos c : vigente.campos()) {
            if (usados.contains(c.id())) continue;
            resultado.add(new CampoDatos(c.id(),c.projectId(),c.assetId(),c.name(),c.path(),c.position(),c.nativeType(),c.logicalType(),
                    c.nullable(),c.businessDescription(),c.synonyms(),CampoDatos.Estado.MISSING));
        }
        activos = new HashMap<>(activos);
        activos.put(n.id(),v.id());
        var candidato = new ActivoDatos(v.id(),v.projectId(),v.sourceId(),n.name(),n.kind(),n.originNamespace(),n.originObjectPath(),
                ActivoDatos.Estado.ACTIVE,n.structureOrigin(),v.businessDescription(),v.synonyms(),v.metadataVersionId(),ahora,v.updatedAt(),v.revision());
        var restricciones = restricciones(nuevo,activos,campos,vigente.restricciones());
        var propuesto = new EstadoCatalogo(candidato,resultado,restricciones);
        if (firma(propuesto).equals(firma(vigente))) return new Plan(vigente,Cambio.UNCHANGED,v.metadataVersionId());
        var activo = new ActivoDatos(v.id(),v.projectId(),v.sourceId(),n.name(),n.kind(),n.originNamespace(),n.originObjectPath(),
                ActivoDatos.Estado.ACTIVE,n.structureOrigin(),v.businessDescription(),v.synonyms(),ids.get(),ahora,ahora,v.revision()+1);
        return new Plan(new EstadoCatalogo(activo,resultado,restricciones),Cambio.CHANGED,v.metadataVersionId());
    }

    private static List<RestriccionDatos> restricciones(EstadoCatalogo estado, Map<UUID,UUID> activos, Map<UUID,UUID> campos, List<RestriccionDatos> previas) {
        UUID asset = activos.getOrDefault(estado.activo().id(),estado.activo().id());
        Map<ClaveRestriccion,UUID> reutilizables = new HashMap<>();
        for (RestriccionDatos r : previas) reutilizables.putIfAbsent(clave(r),r.id());
        List<RestriccionDatos> restricciones = new ArrayList<>();
        for (RestriccionDatos r : estado.restricciones()) {
            UUID target = r.targetAssetId() == null ? null : activos.getOrDefault(r.targetAssetId(),r.targetAssetId());
            var miembros = r.members().stream().map(m -> new RestriccionDatos.Miembro(m.position(),
                    campos.getOrDefault(m.sourceFieldId(),m.sourceFieldId()),m.targetFieldName())).toList();
            var candidata = new RestriccionDatos(r.id(),r.projectId(),asset,r.name(),r.kind(),target,r.targetLocator(),r.resolution(),miembros);
            UUID id = reutilizables.remove(clave(candidata));
            restricciones.add(id == null ? candidata : new RestriccionDatos(id,r.projectId(),asset,r.name(),r.kind(),target,r.targetLocator(),r.resolution(),miembros));
        }
        return restricciones;
    }

    private record ClaveRestriccion(String name, RestriccionDatos.Tipo kind, UUID target, LocalizadorTabla locator,
            RestriccionDatos.Resolucion resolution, List<RestriccionDatos.Miembro> members) { }
    private record FirmaCampo(UUID id, String name, String path, int position, String nativeType, CampoDatos.TipoLogico logicalType,
            Boolean nullable, CampoDatos.Estado status) { }
    private record Firma(String name, ActivoDatos.Tipo kind, String namespace, String path, ActivoDatos.Estado status,
            ActivoDatos.Origen origin, Set<FirmaCampo> campos, Set<ClaveRestriccion> restricciones) { }

    private static ClaveRestriccion clave(RestriccionDatos r) {
        return new ClaveRestriccion(r.name(),r.kind(),r.targetAssetId(),r.targetLocator(),r.resolution(),r.members());
    }

    /** Solo metadatos técnicos: el contenido manual y los IDs de restricción no cuentan como cambio. */
    private static Firma firma(EstadoCatalogo e) {
        ActivoDatos a = e.activo();
        Set<FirmaCampo> campos = new HashSet<>();
        for (CampoDatos c : e.campos()) campos.add(new FirmaCampo(c.id(),c.name(),c.path(),c.position(),c.nativeType(),c.logicalType(),c.nullable(),c.status()));
        Set<ClaveRestriccion> restricciones = new HashSet<>();
        for (RestriccionDatos r : e.restricciones()) restricciones.add(clave(r));
        return new Firma(a.name(),a.kind(),a.originNamespace(),a.originObjectPath(),a.status(),a.structureOrigin(),campos,restricciones);
    }
}
