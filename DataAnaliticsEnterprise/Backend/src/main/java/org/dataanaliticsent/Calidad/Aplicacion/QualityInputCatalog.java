package org.dataanaliticsent.Calidad.Aplicacion;

import java.util.*;
import org.dataanaliticsent.Calidad.Dominio.CsvParser.ColumnType;
import org.dataanaliticsent.Calidad.Dominio.FieldCompatibility;
import org.dataanaliticsent.Calidad.Infraestructura.QualityStore;
import org.dataanaliticsent.Catalogo.CatalogoApi;
import org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** Resuelve metadatos por contratos públicos; no concede acceso a contenido. */
@Service
public class QualityInputCatalog {
    public record Profile(UUID project, UUID asset, UUID version, UUID source, UUID organization,
                          String name, Map<UUID, String> fields, Map<String, ColumnType> types) {
        public Profile { fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields)); types = Map.copyOf(types); }
        public Map<String, Object> metadata() {
            var value = new LinkedHashMap<String, Object>();
            value.put("asset_id", asset); value.put("metadata_version_id", version);
            value.put("input_kind", "TC13_LIVE"); value.put("input_availability", "LIVE_ONLY");
            value.put("scope", Map.of("kind", "TC13", "headers", List.copyOf(fields.values()),
                    "column_types", types, "rule_column_types", types, "field_ids", fields.keySet(), "name", name));
            return value;
        }
    }

    private final ObjectProvider<CatalogoApi> catalog;
    private final CsvQualityService csv;
    private final QualityStore store;
    public QualityInputCatalog(ObjectProvider<CatalogoApi> catalog, CsvQualityService csv, QualityStore store) {
        this.catalog = catalog; this.csv = csv; this.store = store;
    }

    public Map<String, Object> metadata(UUID project, UUID asset) {
        var local = store.find(QualityStore.Table.CSV_INPUTS, project, asset);
        return local != null ? csv.ruleMetadata(project, asset) : profile(project, asset, null).metadata();
    }
    public Map<String, ColumnType> types(UUID project, UUID asset) {
        var local = store.find(QualityStore.Table.CSV_INPUTS, project, asset);
        return local != null ? csv.ruleTypes(project, local) : profile(project, asset, null).types();
    }

    public Profile profile(UUID project, UUID asset, UUID expectedVersion) {
        try { return catalogProfile(project, asset, expectedVersion); }
        catch (AccesoDenegadoException denied) {
            throw new QualityProblem(403, "CATALOG_METADATA_ACCESS_REQUIRED", "M1 requiere acceso autorizado al detalle y diccionario del activo. Coordina ese acceso antes de evaluar mediante TC13.");
        }
    }
    private Profile catalogProfile(UUID project, UUID asset, UUID expectedVersion) {
        var api = catalog.getIfAvailable();
        if (api == null) throw new QualityProblem(503, "CATALOG_UNAVAILABLE", "El catálogo no está habilitado.");
        if (!api.existeActivo(project, asset)) throw QualityProblem.missing();
        var detail = api.consultarActivo(project, asset).orElseThrow(QualityProblem::missing);
        if (!project.equals(detail.projectId()) || !asset.equals(detail.id())) throw QualityProblem.missing();
        if (detail.status() != CatalogoApi.EstadoActivo.ACTIVE) throw QualityProblem.conflict();
        UUID version = expectedVersion == null ? detail.metadataVersionId() : expectedVersion;
        if (!version.equals(detail.metadataVersionId())) throw QualityProblem.conflict();
        var fields = new LinkedHashMap<UUID, String>();
        var types = new LinkedHashMap<String, ColumnType>();
        for (int page = 1; ; page++) {
            var result = api.consultarCamposVersion(project, asset, version, page, 100).orElseThrow(QualityProblem::missing);
            if (!project.equals(result.projectId()) || !asset.equals(result.assetId()) || !version.equals(result.metadataVersionId())
                    || !detail.organizationId().equals(result.organizationId())) throw QualityProblem.conflict();
            for (var field : result.fields()) {
                if (field.status() != CatalogoApi.EstadoCampo.ACTIVE) continue;
                if (!project.equals(field.projectId()) || !asset.equals(field.assetId())
                        || fields.putIfAbsent(field.id(), field.name()) != null || types.containsKey(field.name())) throw QualityProblem.conflict();
                ColumnType type = switch (field.logicalType()) {
                    case INTEGER, NUMBER -> ColumnType.NUMBER;
                    case DATE, DATETIME -> ColumnType.DATE;
                    default -> FieldCompatibility.semanticType(field.name());
                };
                types.put(field.name(), type);
            }
            if (fields.size() > 100) throw new IllegalArgumentException("TC13 admite como máximo 100 campos por lectura.");
            if (!result.hasNext()) break;
            if (page >= 100) throw QualityProblem.conflict();
        }
        if (fields.isEmpty()) throw new IllegalArgumentException("El activo no tiene campos evaluables.");
        return new Profile(project, asset, version, detail.sourceId(), detail.organizationId(), detail.name(), fields, types);
    }
}
