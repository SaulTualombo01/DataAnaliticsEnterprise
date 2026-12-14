package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.dataanaliticsent.Catalogo.CsvException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.errores.CorrelacionOperacionApi;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class CsvJdbcAdapter implements RepositorioCsv {
    private final JdbcClient jdbc;private final RepositorioCatalogo catalogo;private final ObjectMapper json;private final CorrelacionOperacionApi correlacion;
    public CsvJdbcAdapter(JdbcClient jdbc,RepositorioCatalogo catalogo,ObjectMapper json,CorrelacionOperacionApi correlacion) {
        this.jdbc=jdbc;this.catalogo=catalogo;this.json=json;this.correlacion=correlacion;
    }
    @Override public Optional<ArchivoCsv> archivo(UUID project,UUID id) {
        return jdbc.sql("SELECT * FROM catalogo.archivo_csv WHERE id=:id AND project_id=:project")
            .param("id",id).param("project",project).query((r,n)->new ArchivoCsv(id,project,r.getObject("created_by",UUID.class),
                r.getLong("size_bytes"),r.getString("sha256"),r.getString("delimiter"),r.getInt("column_count"),r.getInt("sampled_rows"),r.getBoolean("sample_complete"),r.getTimestamp("created_at").toInstant())).optional();
    }
    @Override public void registrar(ArchivoCsv f) {
        boolean capacity=jdbc.sql("SELECT count(*)<100 AND COALESCE(sum(size_bytes),0)+:bytes<=104857600 FROM catalogo.archivo_csv WHERE project_id=:project")
            .param("bytes",f.sizeBytes()).param("project",f.projectId()).query(Boolean.class).single();
        if(!capacity)throw new CsvException(CsvException.Codigo.QUOTA);
        jdbc.sql("""
            INSERT INTO catalogo.archivo_csv(id,project_id,created_by,size_bytes,sha256,delimiter,column_count,sampled_rows,sample_complete,created_at)
            VALUES(:id,:project,:actor,:bytes,:hash,:delimiter,:columns,:rows,:complete,:now)
            """).param("id",f.id()).param("project",f.projectId()).param("actor",f.createdBy()).param("bytes",f.sizeBytes()).param("hash",f.sha256())
            .param("delimiter",f.delimiter()).param("columns",f.columnCount()).param("rows",f.sampledRows()).param("complete",f.sampleComplete()).param("now",Timestamp.from(f.createdAt())).update();
        evento(f.projectId(),f.id(),f.createdBy(),"catalogo.archivo_csv","m1.csv.upload",correlacion.actual(),Map.of("size_bytes",f.sizeBytes(),"column_count",f.columnCount(),"sampled_rows",f.sampledRows(),"sample_complete",f.sampleComplete()));
    }
    @Override public Optional<EstadoCatalogo> dataset(UUID project,UUID source) {
        return jdbc.sql("SELECT id FROM catalogo.activo WHERE project_id=:project AND source_id=:source AND kind='csv_dataset'")
            .param("project",project).param("source",source).query(UUID.class).optional().map(id->new EstadoCatalogo(catalogo.buscarActivo(project,id).orElseThrow(),catalogo.listarCampos(project,id),List.of()));
    }
    @Override public void completar(FuenteDatos f,EstadoCatalogo state,ArchivoCsv file,EsquemaCsv schema,UUID actor,UUID execution,UUID request,Instant now,boolean created) {
        var scope=Map.of("file_ref",file.id(),"file_sha256",file.sha256(),"sampled_rows",schema.sampledRows(),"sample_complete",schema.sampleComplete());
        jdbc.sql("""
            INSERT INTO catalogo.ejecucion_descubrimiento(id,source_id,project_id,requested_by,request_id,status,requested_scope,started_at,finished_at,scope_complete,expected_count,processed_count)
            VALUES(:id,:source,:project,:actor,:request,'COMPLETED',CAST(:scope AS jsonb),:now,:now,true,1,1)
            """).param("id",execution).param("source",f.id()).param("project",f.projectId()).param("actor",actor).param("request",request)
            .param("scope",json.writeValueAsString(scope)).param("now",Timestamp.from(now)).update();
        jdbc.sql("""
            INSERT INTO catalogo.resultado_descubrimiento_activo(id,discovery_execution_id,project_id,asset_id,origin_locator,outcome,previous_metadata_version_id,result_metadata_version_id)
            VALUES(:id,:execution,:project,:asset,:locator,:outcome,:previous,:version)
            """).param("id",UUID.randomUUID()).param("execution",execution).param("project",f.projectId()).param("asset",state.activo().id())
            .param("locator",state.activo().originObjectPath()).param("outcome",created?"CREATED":"UNCHANGED")
            .param("previous",created?null:state.activo().metadataVersionId()).param("version",state.activo().metadataVersionId()).update();
        jdbc.sql("UPDATE catalogo.fuente SET last_discovery_at=:now WHERE id=:id AND project_id=:project")
            .param("now",Timestamp.from(now)).param("id",f.id()).param("project",f.projectId()).update();
        jdbc.sql("UPDATE catalogo.activo SET last_discovery_at=:now WHERE id=:id AND project_id=:project")
            .param("now",Timestamp.from(now)).param("id",state.activo().id()).param("project",f.projectId()).update();
        evento(f.projectId(),f.id(),actor,"catalogo.fuente","m1.csv.discovery.complete",request,Map.of("execution_id",execution,
            "outcome",created?"CREATED":"UNCHANGED","field_count",schema.columnas().size(),"sampled_rows",schema.sampledRows(),"sample_complete",schema.sampleComplete(),"metadata_only",true));
    }
    private void evento(UUID project,UUID resource,UUID actor,String type,String action,UUID request,Map<String,?> details) {
        jdbc.sql("""
            INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,occurred_at,outcome,request_id,safe_details)
            VALUES(:id,'USER',:actor,:project,:type,:resource,:action,clock_timestamp(),'SUCCESS',:request,CAST(:details AS jsonb))
            """).param("id",UUID.randomUUID()).param("actor",actor).param("project",project).param("type",type).param("resource",resource)
            .param("action",action).param("request",request).param("details",json.writeValueAsString(details)).update();
    }
}
