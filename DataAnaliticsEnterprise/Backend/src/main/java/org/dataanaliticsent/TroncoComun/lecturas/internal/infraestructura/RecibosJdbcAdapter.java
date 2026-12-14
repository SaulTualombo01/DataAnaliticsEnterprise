package org.dataanaliticsent.TroncoComun.lecturas.internal.infraestructura;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi.*;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.RepositorioLecturas;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** Recibos TC13 en lectura.recibo (V9 + V67): columnas del contrato, nunca filas ni valores empresariales. */
@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@Repository
public class RecibosJdbcAdapter implements RepositorioLecturas {
    private static final String COLUMNAS="""
        id,execution_id,origin_request_id,organization_id,project_id,source_id,asset_id,metadata_version_id,field_ids,
        observed_at,mode,execution_state,scope_complete,partial_reason,returned_rows,expected_rows,serialized_bytes,coverage_ratio,representation""";
    private final JdbcClient jdbc;private final ObjectMapper json;
    public RecibosJdbcAdapter(JdbcClient jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    @Override public void bloquear(){jdbc.sql("SELECT pg_advisory_xact_lock(937245813)").query((r,n)->true).single();}
    /** Tope D1: recibos del proyecto observados después de {@code desde} (ventana móvil; índice recibo_project_time_idx). */
    @Override public long contar(UUID project,Instant desde){
        return jdbc.sql("SELECT count(*) FROM lectura.recibo WHERE project_id=:p AND observed_at>:desde")
            .param("p",project).param("desde",Timestamp.from(desde)).query(Long.class).single();
    }
    @Override public void guardar(UUID actor,Recibo r){
        jdbc.sql("INSERT INTO lectura.recibo("+COLUMNAS+",requested_by) VALUES("
            +":id,:execution,:request,:org,:project,:source,:asset,:version,CAST(:fields AS uuid[]),"
            +":observed,:mode,:state,:complete,:reason,:returned,:expected,:bytes,:coverage,:representation,:actor)")
            .param("id",r.read_id()).param("execution",r.execution_id()).param("request",r.origin_request_id()).param("org",r.organization_id())
            .param("project",r.project_id()).param("source",r.source_id()).param("asset",r.asset_id()).param("version",r.metadata_version_id())
            .param("fields",r.field_ids().stream().map(UUID::toString).collect(Collectors.joining(",","{","}")))
            .param("observed",Timestamp.from(r.observed_at())).param("mode",r.mode()).param("state",r.execution_state())
            .param("complete",r.scope().complete()).param("reason",r.scope().partial_reason(),Types.VARCHAR)
            .param("returned",r.counts().returned_rows()).param("expected",r.counts().expected_rows(),Types.BIGINT)
            .param("bytes",r.counts().serialized_bytes())
            .param("coverage",r.counts().coverage_ratio()==null?null:BigDecimal.valueOf(r.counts().coverage_ratio()),Types.NUMERIC)
            .param("representation",r.representation()).param("actor",actor).update();
        jdbc.sql("""
            INSERT INTO auditoria.evento(id,actor_type,actor_id,organization_id,project_id,resource_type,resource_id,action,occurred_at,outcome,request_id,safe_details)
            VALUES(:id,'USER',:actor,:org,:project,'lectura.recibo',:resource,'tc13.read.create',:now,:outcome,:request,CAST(:details AS jsonb))
            """).param("id",UUID.randomUUID()).param("actor",actor).param("org",r.organization_id()).param("project",r.project_id()).param("resource",r.read_id()).param("now",Timestamp.from(r.observed_at()))
            .param("outcome",r.scope().complete()?"SUCCESS":"FAILURE").param("request",r.origin_request_id())
            .param("details",json.writeValueAsString(Map.of("source_id",r.source_id(),"asset_id",r.asset_id(),"execution_id",r.execution_id(),"returned_rows",r.counts().returned_rows(),"serialized_bytes",r.counts().serialized_bytes(),"complete",r.scope().complete(),"result",r.scope().complete()?"COMPLETED":r.scope().partial_reason()))).update();
    }
    @Override public Optional<Recibo> buscar(UUID project,UUID id){
        return jdbc.sql("SELECT "+COLUMNAS+" FROM lectura.recibo WHERE id=:id AND project_id=:p").param("id",id).param("p",project)
            .query((rs,n)->recibo(rs)).optional();
    }
    private static Recibo recibo(ResultSet rs)throws SQLException{
        UUID[] fields=(UUID[])rs.getArray("field_ids").getArray();
        long expected=rs.getLong("expected_rows");Long expectedRows=rs.wasNull()?null:expected;
        BigDecimal coverage=rs.getBigDecimal("coverage_ratio");
        return new Recibo(rs.getObject("id",UUID.class),rs.getObject("execution_id",UUID.class),rs.getObject("origin_request_id",UUID.class),
            rs.getObject("organization_id",UUID.class),rs.getObject("project_id",UUID.class),rs.getObject("source_id",UUID.class),
            rs.getObject("asset_id",UUID.class),rs.getObject("metadata_version_id",UUID.class),List.of(fields),
            rs.getTimestamp("observed_at").toInstant(),rs.getString("mode"),rs.getString("execution_state"),
            new Alcance("asset",rs.getBoolean("scope_complete"),rs.getString("partial_reason")),
            new Conteos(rs.getInt("returned_rows"),expectedRows,rs.getLong("serialized_bytes"),coverage==null?null:coverage.doubleValue()),
            null,rs.getString("representation"));
    }
}
