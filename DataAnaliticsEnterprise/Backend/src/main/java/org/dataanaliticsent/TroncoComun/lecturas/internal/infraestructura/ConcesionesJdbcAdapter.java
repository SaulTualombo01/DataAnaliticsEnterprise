package org.dataanaliticsent.TroncoComun.lecturas.internal.infraestructura;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.dataanaliticsent.TroncoComun.lecturas.ConcesionesContenidoApi.Concesion;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.RepositorioConcesiones;
import org.dataanaliticsent.TroncoComun.errores.CorrelacionOperacionApi;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@Repository
public class ConcesionesJdbcAdapter implements RepositorioConcesiones {
    private final JdbcClient jdbc;private final CorrelacionOperacionApi correlacion;private final ObjectMapper json;
    public ConcesionesJdbcAdapter(JdbcClient jdbc,CorrelacionOperacionApi correlacion,ObjectMapper json){this.jdbc=jdbc;this.correlacion=correlacion;this.json=json;}
    @Override public void bloquear(){jdbc.sql("SELECT pg_advisory_xact_lock(937245813)").query((r,n)->true).single();}
    @Override public boolean proyecto(UUID org,UUID project,boolean active){return jdbc.sql("SELECT EXISTS(SELECT 1 FROM contexto.proyecto WHERE id=:p AND organization_id=:o"+(active?" AND status='active'":"")+")").param("p",project).param("o",org).query(Boolean.class).single();}
    @Override public Optional<Asignacion> asignacion(UUID project,UUID id){return jdbc.sql("""
        SELECT a.user_id,(a.status='active' AND a.revoked_at IS NULL AND r.status='active' AND m.status='active' AND mo.status='active' AND u.status='active') active
        FROM autorizacion.asignacion_rol a JOIN autorizacion.rol r ON r.id=a.role_id JOIN contexto.membresia_proyecto m ON m.id=a.project_membership_id
        JOIN contexto.membresia_organizacion mo ON mo.id=m.organization_membership_id JOIN identidad.usuario u ON u.id=a.user_id
        WHERE a.id=:id AND a.project_id=:p AND a.scope_type='PROJECT' AND r.code IN ('GESTOR_CATALOGO','ANALISTA_CALIDAD','RESPONSABLE_GOBIERNO','ANALISTA_NEGOCIO')
        """).param("id",id).param("p",project).query((r,n)->new Asignacion(r.getObject(1,UUID.class),r.getBoolean(2))).optional();}
    @Override public boolean cubre(UUID assignment,UUID source,UUID asset){return jdbc.sql("""
        SELECT EXISTS(SELECT 1 FROM autorizacion.alcance_asignacion WHERE role_assignment_id=:id AND
            (resource_scope='PROJECT' OR (resource_scope='SOURCE' AND source_id=:source) OR (CAST(:asset AS uuid) IS NOT NULL AND resource_scope='ASSET' AND asset_id=:asset)))
        """).param("id",assignment).param("source",source).param("asset",asset,Types.OTHER).query(Boolean.class).single();}
    private Concesion row(ResultSet r,int n)throws SQLException{return new Concesion(r.getObject("id",UUID.class),r.getObject("project_id",UUID.class),r.getObject("role_assignment_id",UUID.class),r.getString("permission_code"),r.getString("resource_scope"),r.getObject(r.getString("resource_scope").equals("SOURCE")?"source_id":"asset_id",UUID.class),r.getObject("assigned_by",UUID.class),r.getTimestamp("assigned_at").toInstant(),r.getString("status"),r.getObject("revoked_by",UUID.class),r.getTimestamp("revoked_at")==null?null:r.getTimestamp("revoked_at").toInstant());}
    @Override public void insertar(Concesion g,UUID source){jdbc.sql("""
        INSERT INTO autorizacion.concesion_contenido(id,role_assignment_id,project_id,permission_code,resource_scope,source_id,asset_id,assigned_by,assigned_at)
        VALUES(:id,:assignment,:project,:permission,:scope,:source,:asset,:actor,:now)
        """).param("id",g.id()).param("assignment",g.assignment_id()).param("project",g.project_id()).param("permission",g.permission_code()).param("scope",g.resource_scope())
        .param("source",source).param("asset",g.resource_scope().equals("ASSET")?g.resource_id():null).param("actor",g.assigned_by()).param("now",Timestamp.from(g.assigned_at())).update();}
    @Override public List<Concesion> listar(UUID p,UUID a,int limit,long offset){return jdbc.sql("SELECT * FROM autorizacion.concesion_contenido WHERE project_id=:p AND role_assignment_id=:a ORDER BY assigned_at,id LIMIT :l OFFSET :o").param("p",p).param("a",a).param("l",limit).param("o",offset).query(this::row).list();}
    @Override public Optional<Concesion> buscar(UUID p,UUID id){return jdbc.sql("SELECT * FROM autorizacion.concesion_contenido WHERE project_id=:p AND id=:id").param("p",p).param("id",id).query(this::row).optional();}
    @Override public void revocar(Concesion g,UUID actor,Instant now){jdbc.sql("UPDATE autorizacion.concesion_contenido SET status='revoked',revoked_by=:actor,revoked_at=:now WHERE id=:id AND project_id=:p AND status='active'").param("actor",actor).param("now",Timestamp.from(now)).param("id",g.id()).param("p",g.project_id()).update();}
    @Override public void auditar(UUID actor,UUID project,UUID grant,String action,String reason){jdbc.sql("""
        INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,occurred_at,outcome,request_id,safe_details)
        VALUES(:id,'USER',:actor,:project,'autorizacion.concesion_contenido',:grant,:action,clock_timestamp(),'SUCCESS',:request,CAST(:details AS jsonb))
        """).param("id",UUID.randomUUID()).param("actor",actor).param("project",project).param("grant",grant).param("action",action).param("request",correlacion.actual()).param("details",json.writeValueAsString(Map.of("reason",reason))).update();}
}
