package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.dataanaliticsent.Catalogo.DescubrimientoPostgresApi;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Repository
public class CatalogoJdbcAdapter implements RepositorioCatalogo {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public CatalogoJdbcAdapter(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional
    public void registrarFuente(FuenteDatos fuente) {
        comprobarContextoActivo(fuente.projectId(), fuente.createdBy());
        jdbc.sql("""
                INSERT INTO catalogo.fuente(id,project_id,name,type,status,connection_configuration,
                    credential_ref,created_by,created_at,updated_at,revision)
                VALUES(:id,:project,:name,:type,:status,CAST(:configuration AS jsonb),
                    :credential,:actor,:created,:updated,:revision)
                """)
                .paramSource(new MapSqlParameterSource()
                    .addValue("id", fuente.id()).addValue("project", fuente.projectId())
                    .addValue("name", fuente.name()).addValue("type", code(fuente.type()))
                    .addValue("status", code(fuente.status())).addValue("configuration", json.writeValueAsString(fuente.configuration()))
                    .addValue("credential", fuente.credentialRef()).addValue("actor", fuente.createdBy())
                    .addValue("created", Timestamp.from(fuente.createdAt())).addValue("updated", Timestamp.from(fuente.updatedAt()))
                    .addValue("revision", fuente.revision())).update();
        jdbc.sql("""
                INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,occurred_at,outcome)
                VALUES(:id,'USER',:actor,:project,'catalogo.fuente',:source,'m1.sources.create',:instant,'SUCCESS')
                """).param("id", UUID.randomUUID()).param("actor", fuente.createdBy()).param("project", fuente.projectId())
                .param("source", fuente.id()).param("instant", Timestamp.from(fuente.updatedAt())).update();
    }

    @Override
    public Optional<FuenteDatos> buscarFuente(UUID projectId, UUID sourceId) {
        return jdbc.sql("SELECT * FROM catalogo.fuente WHERE project_id=:project AND id=:id")
                .param("project", projectId).param("id", sourceId)
                .query((rs, row) -> new FuenteDatos(uuid(rs,"id"), uuid(rs,"project_id"), rs.getString("name"),
                    FuenteDatos.Tipo.valueOf(rs.getString("type").toUpperCase(Locale.ROOT)),
                    FuenteDatos.Estado.valueOf(rs.getString("status").toUpperCase(Locale.ROOT)),
                    json.readValue(rs.getString("connection_configuration"), new TypeReference<Map<String,String>>() { }),
                    rs.getString("credential_ref"), uuid(rs,"created_by"), instant(rs,"created_at"), instant(rs,"updated_at"),
                    rs.getLong("revision"))).optional();
    }

    @Override
    @Transactional
    public void registrarActivo(EstadoCatalogo estado, UUID actorId, UUID requestId) {
        publicarLote(List.of(estado),actorId,requestId);
    }

    @Override
    @Transactional
    public ResultadoPublicacion registrarDescubrimiento(FuenteDatos esperada, List<String> schemas, List<EstadoCatalogo> estados,
            UUID actorId, UUID requestId, Instant instante) {
        jdbc.sql("SELECT id FROM catalogo.fuente WHERE id=:id AND project_id=:project FOR UPDATE")
                .param("id",esperada.id()).param("project",esperada.projectId()).query(UUID.class).optional()
                .orElseThrow(() -> new IllegalStateException("Fuente no disponible"));
        if (!buscarFuente(esperada.projectId(),esperada.id()).filter(esperada::equals).isPresent()) {
            throw new IllegalStateException("La fuente cambió durante el descubrimiento");
        }
        if (esperada.status()!=FuenteDatos.Estado.ENABLED || estados.stream().anyMatch(e ->
                !e.activo().sourceId().equals(esperada.id()) || !e.activo().projectId().equals(esperada.projectId()))) {
            throw new IllegalArgumentException("Publicación fuera de la fuente habilitada");
        }
        comprobarContextoActivo(esperada.projectId(),actorId);
        Map<LocalizadorTabla,EstadoCatalogo> vigentes = new LinkedHashMap<>();
        for (UUID id : jdbc.sql("""
                SELECT id FROM catalogo.activo WHERE project_id=:project AND source_id=:source AND kind='table'
                ORDER BY origin_namespace,origin_object_path FOR UPDATE
                """).param("project",esperada.projectId()).param("source",esperada.id()).query(UUID.class).list()) {
            var activo = buscarActivo(esperada.projectId(),id).orElseThrow();
            vigentes.put(ReconciliacionCatalogo.localizador(activo),new EstadoCatalogo(activo,
                    listarCampos(esperada.projectId(),id),listarRestricciones(esperada.projectId(),id)));
        }
        var planes = ReconciliacionCatalogo.reconciliar(estados,vigentes,instante,UUID::randomUUID);
        Set<LocalizadorTabla> descubiertos = new HashSet<>();
        estados.forEach(e -> descubiertos.add(ReconciliacionCatalogo.localizador(e.activo())));
        var ausentes = ReconciliacionCatalogo.ausentes(vigentes.values(),new HashSet<>(schemas),descubiertos,instante,UUID::randomUUID);
        List<ReconciliacionCatalogo.Plan> cambios = new ArrayList<>(planes);
        cambios.addAll(ausentes);

        // Primero existen todos los activos/campos; luego se resuelven FK incluso cíclicas.
        for (var plan : cambios) {
            switch (plan.cambio()) {
                case CREATED -> insertarActivoYCampos(plan.estado(),actorId);
                case CHANGED -> actualizarActivoYCampos(plan.estado());
                case UNCHANGED -> jdbc.sql("UPDATE catalogo.activo SET last_discovery_at=:instant WHERE id=:id AND project_id=:project AND status<>'retired'")
                        .param("instant",Timestamp.from(instante)).param("id",plan.estado().activo().id())
                        .param("project",esperada.projectId()).update();
            }
        }
        for (var plan : planes) {
            if (plan.cambio()==DescubrimientoPostgresApi.Cambio.CHANGED) borrarRestricciones(plan.estado().activo());
            if (plan.cambio()!=DescubrimientoPostgresApi.Cambio.UNCHANGED) insertarRestricciones(plan.estado());
        }
        for (var plan : planes) {
            if (plan.cambio()==DescubrimientoPostgresApi.Cambio.CREATED) registrarHistoria(plan.estado(),actorId,requestId);
            else if (plan.cambio()==DescubrimientoPostgresApi.Cambio.CHANGED)
                registrarVersion(plan,actorId,requestId,"m1.assets.rediscover","Redescubrimiento: cambio técnico de metadatos");
        }
        for (var plan : ausentes) registrarVersion(plan,actorId,requestId,"m1.assets.missing","Redescubrimiento: el activo ya no aparece en el origen");

        UUID ejecucion = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO catalogo.ejecucion_descubrimiento(id,source_id,project_id,requested_by,request_id,status,requested_scope,
                    started_at,finished_at,scope_complete,expected_count,processed_count)
                VALUES(:id,:source,:project,:actor,:request,'COMPLETED',CAST(:scope AS jsonb),:instant,:instant,true,:count,:count)
                """).param("id",ejecucion).param("source",esperada.id()).param("project",esperada.projectId()).param("actor",actorId)
                .param("request",requestId).param("scope",json.writeValueAsString(Map.of("schemas",schemas)))
                .param("instant",Timestamp.from(instante)).param("count",(long) estados.size()).update();
        for (var plan : cambios) {
            boolean ausente = ausentes.contains(plan);
            jdbc.sql("""
                    INSERT INTO catalogo.resultado_descubrimiento_activo(id,discovery_execution_id,project_id,asset_id,origin_locator,
                        outcome,previous_metadata_version_id,result_metadata_version_id,safe_issue)
                    VALUES(:id,:execution,:project,:asset,:locator,:outcome,:previous,:version,:issue)
                    """).param("id",UUID.randomUUID()).param("execution",ejecucion).param("project",esperada.projectId())
                    .param("asset",plan.estado().activo().id())
                    .param("locator",json.writeValueAsString(ReconciliacionCatalogo.localizador(plan.estado().activo())))
                    .param("outcome",plan.cambio().name()).param("previous",plan.versionAnterior())
                    .param("version",plan.estado().activo().metadataVersionId()).param("issue",ausente ? "MISSING_IN_SOURCE" : null).update();
        }
        jdbc.sql("UPDATE catalogo.fuente SET last_discovery_at=:instant WHERE id=:id")
                .param("instant",Timestamp.from(instante)).param("id",esperada.id()).update();
        Map<String,Object> detalles = new LinkedHashMap<>();
        detalles.put("schemas",schemas); detalles.put("table_count",estados.size()); detalles.put("execution_id",ejecucion);
        for (var cambio : DescubrimientoPostgresApi.Cambio.values()) {
            detalles.put(cambio.name().toLowerCase(Locale.ROOT)+"_count",planes.stream().filter(p -> p.cambio()==cambio).count());
        }
        detalles.put("missing_count",ausentes.size()); detalles.put("metadata_only",true);
        jdbc.sql("""
                INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,
                    occurred_at,outcome,request_id,safe_details)
                VALUES(:id,'USER',:actor,:project,'catalogo.fuente',:source,'m1.discovery.complete',
                    :instant,'SUCCESS',:request,CAST(:details AS jsonb))
                """).param("id",UUID.randomUUID()).param("actor",actorId).param("project",esperada.projectId())
                .param("source",esperada.id()).param("instant",Timestamp.from(instante)).param("request",requestId)
                .param("details",json.writeValueAsString(detalles)).update();
        return new ResultadoPublicacion(ejecucion,
                planes.stream().map(p -> new DescubrimientoPostgresApi.TablaRegistrada(p.estado().activo().id(),
                        p.estado().activo().metadataVersionId(),p.estado().activo().originNamespace(),p.estado().activo().originObjectPath(),
                        (int) p.estado().campos().stream().filter(c -> c.status()==CampoDatos.Estado.ACTIVE).count(),
                        p.estado().restricciones().size(),p.cambio())).toList(),
                ausentes.stream().map(p -> new DescubrimientoPostgresApi.TablaAusente(p.estado().activo().id(),
                        p.estado().activo().metadataVersionId(),p.estado().activo().originNamespace(),p.estado().activo().originObjectPath())).toList());
    }

    /** Actualiza solo metadatos técnicos: descripciones, sinónimos y etiquetas manuales no se tocan. */
    private void actualizarActivoYCampos(EstadoCatalogo estado) {
        ActivoDatos a = estado.activo();
        if (jdbc.sql("""
                UPDATE catalogo.activo SET name=:name,status=:status,structure_origin=:origin,current_metadata_version_id=:version,
                    last_discovery_at=:discovery,updated_at=:updated,revision=:revision
                WHERE id=:id AND project_id=:project AND revision=:previous
                """).param("name",a.name()).param("status",code(a.status())).param("origin",code(a.structureOrigin()))
                .param("version",a.metadataVersionId()).param("discovery",Timestamp.from(a.lastDiscoveryAt()))
                .param("updated",Timestamp.from(a.updatedAt())).param("revision",a.revision()).param("id",a.id())
                .param("project",a.projectId()).param("previous",a.revision()-1).update() != 1) {
            throw new IllegalStateException("El activo cambió durante el redescubrimiento");
        }
        if (a.status()!=ActivoDatos.Estado.ACTIVE) return;
        // Los índices únicos de ruta y posición solo cubren campos activos: se liberan antes de reasignarlos.
        jdbc.sql("UPDATE catalogo.campo SET status='missing' WHERE asset_id=:asset AND project_id=:project")
                .param("asset",a.id()).param("project",a.projectId()).update();
        Set<UUID> existentes = new HashSet<>(jdbc.sql("SELECT id FROM catalogo.campo WHERE asset_id=:asset AND project_id=:project")
                .param("asset",a.id()).param("project",a.projectId()).query(UUID.class).list());
        for (CampoDatos c : estado.campos()) {
            if (!existentes.contains(c.id())) { insertarCampo(c); continue; }
            jdbc.sql("""
                    UPDATE catalogo.campo SET name=:name,path=:path,position=:position,native_type=:native,logical_type=:logical,
                        nullable=:nullable,status=:status WHERE id=:id AND asset_id=:asset AND project_id=:project
                    """).param("name",c.name()).param("path",c.path()).param("position",c.position()).param("native",c.nativeType())
                    .param("logical",code(c.logicalType())).param("nullable",c.nullable()).param("status",code(c.status()))
                    .param("id",c.id()).param("asset",c.assetId()).param("project",c.projectId()).update();
        }
    }

    private void borrarRestricciones(ActivoDatos a) {
        jdbc.sql("DELETE FROM catalogo.miembro_restriccion WHERE asset_id=:asset AND project_id=:project")
                .param("asset",a.id()).param("project",a.projectId()).update();
        jdbc.sql("DELETE FROM catalogo.restriccion WHERE asset_id=:asset AND project_id=:project")
                .param("asset",a.id()).param("project",a.projectId()).update();
    }

    private void registrarVersion(ReconciliacionCatalogo.Plan plan, UUID actorId, UUID requestId, String accion, String motivo) {
        ActivoDatos a = plan.estado().activo();
        UUID eventId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,occurred_at,outcome,request_id)
                VALUES(:id,'USER',:actor,:project,'catalogo.activo',:asset,:action,:instant,'SUCCESS',:request)
                """).param("id",eventId).param("actor",actorId).param("project",a.projectId()).param("asset",a.id())
                .param("action",accion).param("instant",Timestamp.from(a.updatedAt())).param("request",requestId).update();
        String payload = json.writeValueAsString(plan.estado());
        jdbc.sql("""
                INSERT INTO versionado.version_recurso(id,project_id,resource_type,resource_id,number,previous_version_id,created_at,
                    actor_type,actor_id,reason,representation_version,state_payload,content_hash,audit_event_id)
                SELECT :id,:project,'catalogo.activo',:asset,number+1,id,:instant,'USER',:actor,:reason,1,CAST(:payload AS jsonb),:hash,:event
                FROM versionado.version_recurso WHERE id=:previous AND project_id=:project AND resource_type='catalogo.activo' AND resource_id=:asset
                """).param("id",a.metadataVersionId()).param("project",a.projectId()).param("asset",a.id())
                .param("instant",Timestamp.from(a.updatedAt())).param("actor",actorId).param("reason",motivo)
                .param("payload",payload).param("hash",hash(payload)).param("event",eventId).param("previous",plan.versionAnterior()).update();
    }

    private void publicarLote(List<EstadoCatalogo> estados, UUID actorId, UUID requestId) {
        // Primero existen todos los activos/campos; luego se resuelven FK incluso cíclicas.
        for (EstadoCatalogo estado : estados) insertarActivoYCampos(estado,actorId);
        for (EstadoCatalogo estado : estados) insertarRestricciones(estado);
        for (EstadoCatalogo estado : estados) registrarHistoria(estado,actorId,requestId);
    }

    private void insertarActivoYCampos(EstadoCatalogo estado, UUID actorId) {
        ActivoDatos a = estado.activo();
        if (a.revision() != 0 || a.status() != ActivoDatos.Estado.ACTIVE) {
            throw new IllegalArgumentException("El alta exige activo nuevo, revisión cero y estado active");
        }
        comprobarContextoActivo(a.projectId(), actorId);
        String sourceStatus = jdbc.sql("SELECT status FROM catalogo.fuente WHERE id=:source AND project_id=:project FOR UPDATE")
                .param("source", a.sourceId()).param("project", a.projectId()).query(String.class)
                .optional().orElseThrow(() -> new IllegalArgumentException("Fuente fuera del proyecto"));
        if (!"enabled".equals(sourceStatus)) throw new IllegalArgumentException("Fuente no habilitada");

        jdbc.sql("""
                INSERT INTO catalogo.activo(id,project_id,source_id,name,kind,origin_namespace,origin_object_path,
                    status,structure_origin,business_description,synonyms,current_metadata_version_id,last_discovery_at,updated_at,revision)
                VALUES(:id,:project,:source,:name,:kind,:namespace,:path,:status,:origin,:description,:synonyms,:version,:discovery,:updated,0)
                """).paramSource(new MapSqlParameterSource()
                    .addValue("id", a.id()).addValue("project", a.projectId()).addValue("source", a.sourceId())
                    .addValue("name", a.name()).addValue("kind", code(a.kind())).addValue("namespace", a.originNamespace())
                    .addValue("path", a.originObjectPath()).addValue("status", code(a.status()))
                    .addValue("origin", code(a.structureOrigin())).addValue("description", a.businessDescription())
                    .addValue("synonyms", a.synonyms().toArray(String[]::new)).addValue("version", a.metadataVersionId())
                    .addValue("discovery", Timestamp.from(a.lastDiscoveryAt())).addValue("updated", Timestamp.from(a.updatedAt()))).update();

        for (CampoDatos c : estado.campos()) insertarCampo(c);
    }

    private void insertarCampo(CampoDatos c) {
        jdbc.sql("""
                INSERT INTO catalogo.campo(id,project_id,asset_id,name,path,position,native_type,logical_type,nullable,business_description,synonyms,status)
                VALUES(:id,:project,:asset,:name,:path,:position,:native,:logical,:nullable,:description,:synonyms,:status)
                """).paramSource(new MapSqlParameterSource()
                    .addValue("id", c.id()).addValue("project", c.projectId()).addValue("asset", c.assetId())
                    .addValue("name", c.name()).addValue("path", c.path()).addValue("position", c.position())
                    .addValue("native", c.nativeType()).addValue("logical", code(c.logicalType())).addValue("nullable", c.nullable())
                    .addValue("description", c.businessDescription()).addValue("synonyms", c.synonyms().toArray(String[]::new))
                    .addValue("status", code(c.status()))).update();
    }

    private void insertarRestricciones(EstadoCatalogo estado) {
        for (RestriccionDatos c : estado.restricciones()) {
            jdbc.sql("""
                    INSERT INTO catalogo.restriccion(id,asset_id,project_id,name,kind,target_asset_id,target_locator,resolution_status)
                    VALUES(:id,:asset,:project,:name,:kind,:target,:locator,:resolution)
                    """).param("id",c.id()).param("asset",c.assetId()).param("project",c.projectId()).param("name",c.name())
                    .param("kind",c.kind().name()).param("target",c.targetAssetId())
                    .param("locator",c.targetLocator()==null ? null : json.writeValueAsString(c.targetLocator()))
                    .param("resolution",code(c.resolution())).update();
            for (RestriccionDatos.Miembro m : c.members()) {
                jdbc.sql("""
                        INSERT INTO catalogo.miembro_restriccion(constraint_id,asset_id,project_id,position,source_field_id,target_field_name)
                        VALUES(:constraint,:asset,:project,:position,:field,:target)
                        """).param("constraint",c.id()).param("asset",c.assetId()).param("project",c.projectId())
                        .param("position",m.position()).param("field",m.sourceFieldId()).param("target",m.targetFieldName()).update();
            }
        }
    }

    private void registrarHistoria(EstadoCatalogo estado, UUID actorId, UUID requestId) {
        ActivoDatos a = estado.activo();
        UUID eventId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,occurred_at,outcome,request_id)
                VALUES(:id,'USER',:actor,:project,'catalogo.activo',:asset,'m1.assets.register',:instant,'SUCCESS',:request)
                """).param("id", eventId).param("actor", actorId).param("project", a.projectId())
                .param("asset", a.id()).param("instant", Timestamp.from(a.updatedAt())).param("request", requestId).update();
        String payload = json.writeValueAsString(estado);
        jdbc.sql("""
                INSERT INTO versionado.version_recurso(id,project_id,resource_type,resource_id,number,created_at,
                    actor_type,actor_id,reason,representation_version,state_payload,content_hash,audit_event_id)
                VALUES(:id,:project,'catalogo.activo',:asset,1,:instant,'USER',:actor,'Registro inicial de metadatos',1,CAST(:payload AS jsonb),:hash,:event)
                """).param("id", a.metadataVersionId()).param("project", a.projectId()).param("asset", a.id())
                .param("instant", Timestamp.from(a.updatedAt())).param("actor", actorId).param("payload", payload)
                .param("hash", hash(payload)).param("event", eventId).update();
    }

    @Override
    public Optional<ActivoDatos> buscarActivo(UUID projectId, UUID assetId) {
        return jdbc.sql("SELECT * FROM catalogo.activo WHERE project_id=:project AND id=:asset")
                .param("project", projectId).param("asset", assetId).query((rs, row) -> new ActivoDatos(
                    uuid(rs,"id"), uuid(rs,"project_id"), uuid(rs,"source_id"), rs.getString("name"),
                    ActivoDatos.Tipo.valueOf(rs.getString("kind").toUpperCase(Locale.ROOT)), rs.getString("origin_namespace"),
                    rs.getString("origin_object_path"), ActivoDatos.Estado.valueOf(rs.getString("status").toUpperCase(Locale.ROOT)),
                    ActivoDatos.Origen.valueOf(rs.getString("structure_origin").toUpperCase(Locale.ROOT)),
                    rs.getString("business_description"), strings(rs,"synonyms"), uuid(rs,"current_metadata_version_id"),
                    instant(rs,"last_discovery_at"), instant(rs,"updated_at"), rs.getLong("revision"))).optional();
    }

    @Override
    public List<CampoDatos> listarCampos(UUID projectId, UUID assetId) {
        return jdbc.sql("SELECT * FROM catalogo.campo WHERE project_id=:project AND asset_id=:asset ORDER BY position,id")
                .param("project", projectId).param("asset", assetId).query((rs, row) -> new CampoDatos(
                    uuid(rs,"id"), uuid(rs,"project_id"), uuid(rs,"asset_id"), rs.getString("name"), rs.getString("path"),
                    rs.getInt("position"), rs.getString("native_type"), CampoDatos.TipoLogico.valueOf(rs.getString("logical_type").toUpperCase(Locale.ROOT)),
                    rs.getObject("nullable", Boolean.class), rs.getString("business_description"), strings(rs,"synonyms"),
                    CampoDatos.Estado.valueOf(rs.getString("status").toUpperCase(Locale.ROOT)))).list();
    }

    @Override
    public List<RestriccionDatos> listarRestricciones(UUID projectId, UUID assetId) {
        var miembros = jdbc.sql("""
                SELECT constraint_id,position,source_field_id,target_field_name FROM catalogo.miembro_restriccion
                WHERE project_id=:project AND asset_id=:asset ORDER BY constraint_id,position
                """).param("project",projectId).param("asset",assetId).query((rs,row) -> Map.entry(uuid(rs,"constraint_id"),
                    new RestriccionDatos.Miembro(rs.getInt("position"),uuid(rs,"source_field_id"),rs.getString("target_field_name"))))
                .list().stream().collect(java.util.stream.Collectors.groupingBy(Map.Entry::getKey,
                    java.util.stream.Collectors.mapping(Map.Entry::getValue,java.util.stream.Collectors.toList())));
        return jdbc.sql("""
                SELECT * FROM catalogo.restriccion WHERE project_id=:project AND asset_id=:asset ORDER BY kind,name,id
                """).param("project",projectId).param("asset",assetId).query((rs,row) -> new RestriccionDatos(
                    uuid(rs,"id"),projectId,assetId,rs.getString("name"),RestriccionDatos.Tipo.valueOf(rs.getString("kind")),
                    uuid(rs,"target_asset_id"),rs.getString("target_locator")==null ? null :
                        json.readValue(rs.getString("target_locator"),LocalizadorTabla.class),
                    RestriccionDatos.Resolucion.valueOf(rs.getString("resolution_status").toUpperCase(Locale.ROOT)),
                    miembros.getOrDefault(uuid(rs,"id"),List.of()))).list();
    }

    @Override
    public UUID organizacionDelProyecto(UUID projectId) {
        return jdbc.sql("SELECT organization_id FROM contexto.proyecto WHERE id=:id")
                .param("id",projectId).query(UUID.class).single();
    }

    @Override
    public List<String> etiquetasActivo(UUID projectId,UUID assetId) {
        return jdbc.sql("""
                SELECT e.name FROM catalogo.activo_etiqueta a
                JOIN catalogo.etiqueta e ON e.id=a.tag_id AND e.project_id=a.project_id
                WHERE a.project_id=:project AND a.asset_id=:asset AND e.status='active'
                ORDER BY e.normalized_name,e.id
                """).param("project",projectId).param("asset",assetId).query(String.class).list();
    }

    @Override
    public Optional<VersionCatalogo> buscarVersion(UUID projectId,UUID assetId,UUID versionId) {
        return jdbc.sql("""
                SELECT id,number,created_at FROM versionado.version_recurso WHERE project_id=:project
                    AND resource_id=:asset AND id=:version AND resource_type='catalogo.activo' AND representation_version=1
                """).param("project",projectId).param("asset",assetId).param("version",versionId)
                .query((rs,row)->new VersionCatalogo(uuid(rs,"id"),rs.getLong("number"),instant(rs,"created_at"))).optional();
    }

    @Override
    public Optional<List<RestriccionDatos>> restriccionesVersion(UUID projectId,UUID assetId,UUID versionId) {
        return jdbc.sql("""
                SELECT (state_payload->'restricciones')::text FROM versionado.version_recurso
                WHERE project_id=:project AND resource_id=:asset AND id=:version
                    AND resource_type='catalogo.activo' AND representation_version=1
                    AND state_payload->'activo'->>'structureOrigin'='DECLARED'
                    AND jsonb_typeof(state_payload->'restricciones')='array'
                """).param("project",projectId).param("asset",assetId).param("version",versionId)
                .query((rs,row)->json.readValue(rs.getString(1),new TypeReference<List<RestriccionDatos>>() { })).optional();
    }

    @Override
    public List<CampoDatos> paginaCamposVersion(UUID projectId,UUID assetId,UUID versionId,long offset,int limit) {
        return jdbc.sql("""
                SELECT campo::text FROM versionado.version_recurso v
                CROSS JOIN LATERAL jsonb_array_elements(COALESCE(v.state_payload->'campos','null'::jsonb)) AS campos(campo)
                WHERE v.project_id=:project AND v.resource_id=:asset AND v.id=:version
                    AND v.resource_type='catalogo.activo' AND v.representation_version=1
                ORDER BY (campo->>'position')::integer,(campo->>'id')::uuid LIMIT :limit OFFSET :offset
                """).param("project",projectId).param("asset",assetId).param("version",versionId)
                .param("limit",limit).param("offset",offset)
                .query((rs,row)->json.readValue(rs.getString(1),CampoDatos.class)).list();
    }

    @Override
    public Optional<EstadoCatalogo> consultarVersion(UUID projectId, UUID assetId, UUID metadataVersionId) {
        return jdbc.sql("""
                SELECT state_payload::text FROM versionado.version_recurso
                WHERE project_id=:project AND resource_id=:asset AND id=:version
                    AND resource_type='catalogo.activo' AND representation_version=1
                """).param("project", projectId).param("asset", assetId).param("version", metadataVersionId)
                .query((rs, row) -> json.readValue(rs.getString(1), EstadoCatalogo.class)).optional();
    }

    private void comprobarContextoActivo(UUID projectId, UUID actorId) {
        boolean valid = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM contexto.proyecto p JOIN contexto.organizacion o ON o.id=p.organization_id
                    CROSS JOIN identidad.usuario u WHERE p.id=:project AND u.id=:actor
                    AND p.status='active' AND o.status='active' AND u.status='active')
                """).param("project", projectId).param("actor", actorId).query(Boolean.class).single();
        if (!valid) throw new IllegalArgumentException("Actor o contexto no activo");
    }

    private static String code(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private static UUID uuid(ResultSet rs, String column) throws SQLException { return rs.getObject(column, UUID.class); }
    private static Instant instant(ResultSet rs, String column) throws SQLException { return rs.getTimestamp(column).toInstant(); }
    private static List<String> strings(ResultSet rs, String column) throws SQLException { return Arrays.asList((String[]) rs.getArray(column).getArray()); }
    private static String hash(String payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
