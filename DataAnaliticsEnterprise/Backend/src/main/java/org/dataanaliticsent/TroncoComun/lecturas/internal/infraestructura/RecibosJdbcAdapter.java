package org.dataanaliticsent.TroncoComun.lecturas.internal.infraestructura;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.sql.Timestamp;
import java.util.*;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi.Recibo;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.RepositorioLecturas;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@Repository
public class RecibosJdbcAdapter implements RepositorioLecturas {
    private final JdbcClient jdbc;private final ObjectMapper json;
    public RecibosJdbcAdapter(JdbcClient jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    @Override public void bloquear(){jdbc.sql("SELECT pg_advisory_xact_lock(937245813)").query((r,n)->true).single();}
    @Override public long contar(UUID project){return jdbc.sql("SELECT count(*) FROM lecturas.recibo WHERE project_id=:p").param("p",project).query(Long.class).single();}
    @Override public void guardar(UUID actor,Recibo r){
        jdbc.sql("""
            INSERT INTO lecturas.recibo(id,project_id,source_id,asset_id,metadata_version_id,requested_by,request_id,created_at,receipt)
            VALUES(:id,:project,:source,:asset,:version,:actor,:request,:now,CAST(:receipt AS jsonb))
            """).param("id",r.read_id()).param("project",r.project_id()).param("source",r.source_id()).param("asset",r.asset_id()).param("version",r.metadata_version_id())
            .param("actor",actor).param("request",r.origin_request_id()).param("now",Timestamp.from(r.observed_at())).param("receipt",json.writeValueAsString(r)).update();
        jdbc.sql("""
            INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,occurred_at,outcome,request_id,safe_details)
            VALUES(:id,'USER',:actor,:project,'lecturas.recibo',:resource,'tc13.read.create',:now,:outcome,:request,CAST(:details AS jsonb))
            """).param("id",UUID.randomUUID()).param("actor",actor).param("project",r.project_id()).param("resource",r.read_id()).param("now",Timestamp.from(r.observed_at()))
            .param("outcome",r.scope().complete()?"SUCCESS":"FAILURE").param("request",r.origin_request_id())
            .param("details",json.writeValueAsString(Map.of("source_id",r.source_id(),"asset_id",r.asset_id(),"execution_id",r.execution_id(),"returned_rows",r.counts().returned_rows(),"serialized_bytes",r.counts().serialized_bytes(),"complete",r.scope().complete(),"result",r.scope().complete()?"COMPLETED":r.scope().partial_reason()))).update();
    }
    @Override public Optional<Recibo> buscar(UUID project,UUID id){return jdbc.sql("SELECT receipt::text FROM lecturas.recibo WHERE id=:id AND project_id=:p").param("id",id).param("p",project).query((r,n)->json.readValue(r.getString(1),Recibo.class)).optional();}
}
