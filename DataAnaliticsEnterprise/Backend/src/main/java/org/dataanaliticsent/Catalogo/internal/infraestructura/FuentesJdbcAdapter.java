package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.sql.*;
import java.util.*;
import org.dataanaliticsent.Catalogo.FuentesException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.AlcanceAutorizado;
import org.dataanaliticsent.TroncoComun.errores.CorrelacionOperacionApi;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Repository
public class FuentesJdbcAdapter implements RepositorioFuentes {
    private final JdbcClient jdbc;private final ObjectMapper json;private final CorrelacionOperacionApi correlacion;
    public FuentesJdbcAdapter(JdbcClient jdbc,ObjectMapper json,CorrelacionOperacionApi correlacion){this.jdbc=jdbc;this.json=json;this.correlacion=correlacion;}
    @Override public void bloquearAdministracion(){jdbc.sql("SELECT pg_advisory_xact_lock(937245813)").query((r,n)->true).single();}
    private static final String SELECT="""
        SELECT f.*,p.organization_id,(f.last_discovery_at IS NOT NULL OR EXISTS(SELECT 1 FROM catalogo.activo a WHERE a.source_id=f.id)) AS used
        FROM catalogo.fuente f JOIN contexto.proyecto p ON p.id=f.project_id
        """;
    private Registro registro(ResultSet r,int n) throws SQLException {
        var f=new FuenteDatos(r.getObject("id",UUID.class),r.getObject("project_id",UUID.class),r.getString("name"),
            FuenteDatos.Tipo.valueOf(r.getString("type").toUpperCase(Locale.ROOT)),FuenteDatos.Estado.valueOf(r.getString("status").toUpperCase(Locale.ROOT)),
            json.readValue(r.getString("connection_configuration"),new TypeReference<Map<String,String>>(){}),r.getString("credential_ref"),
            r.getObject("created_by",UUID.class),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant(),r.getLong("revision"));
        return new Registro(f,r.getObject("organization_id",UUID.class),r.getBoolean("used"));
    }
    @Override public Optional<Registro> buscar(UUID project,UUID source,boolean lock){
        return jdbc.sql(SELECT+" WHERE f.project_id=:project AND f.id=:source"+(lock?" FOR UPDATE OF f":""))
            .param("project",project).param("source",source).query(this::registro).optional();
    }
    @Override public List<Registro> listar(UUID project,List<AlcanceAutorizado> scopes,String status,String query,long offset,int limit){
        boolean all=scopes.stream().anyMatch(a->a.proyectoId().equals(project)&&a.tipo()==AlcanceAutorizado.Tipo.PROJECT);
        var ids=scopes.stream().filter(a->a.proyectoId().equals(project)&&a.tipo()==AlcanceAutorizado.Tipo.SOURCE).map(AlcanceAutorizado::recursoId).toList();
        if(!all&&ids.isEmpty())return List.of();
        String sql=SELECT+" WHERE f.project_id=:project"+(!all?" AND f.id IN (:ids)":"")+(status!=null?" AND f.status=:status":"")
            +(query!=null?" AND f.name ILIKE :query ESCAPE '!'":"")+" ORDER BY f.created_at,f.id LIMIT :limit OFFSET :offset";
        var q=jdbc.sql(sql).param("project",project).param("limit",limit).param("offset",offset);
        if(!all)q=q.param("ids",ids);if(status!=null)q=q.param("status",status);
        if(query!=null)q=q.param("query","%"+query.replace("!","!!").replace("%","!%").replace("_","!_")+"%");
        return q.query(this::registro).list();
    }
    @Override public void crear(FuenteDatos f,UUID actor,String reason){
        jdbc.sql("""
            INSERT INTO catalogo.fuente(id,project_id,name,type,status,connection_configuration,created_by,created_at,updated_at,revision)
            VALUES(:id,:project,:name,:type,'disabled',CAST(:config AS jsonb),:actor,:instant,:instant,0)
            """).param("id",f.id()).param("project",f.projectId()).param("name",f.name()).param("type",f.type().name().toLowerCase(Locale.ROOT)).param("config",json.writeValueAsString(f.configuration()))
            .param("actor",actor).param("instant",Timestamp.from(f.createdAt())).update();
        auditar(f,actor,"m1.sources.create",reason);
    }
    @Override public void actualizar(FuenteDatos before,FuenteDatos next,UUID actor,String action,String reason){
        int n=jdbc.sql("""
            UPDATE catalogo.fuente SET name=:name,status=:status,connection_configuration=CAST(:config AS jsonb),updated_at=:instant,revision=:next
            WHERE id=:id AND project_id=:project AND revision=:expected
            """).param("name",next.name()).param("status",next.status().name().toLowerCase(Locale.ROOT)).param("config",json.writeValueAsString(next.configuration()))
            .param("instant",Timestamp.from(next.updatedAt())).param("next",next.revision()).param("id",next.id()).param("project",next.projectId()).param("expected",before.revision()).update();
        if(n!=1)throw new FuentesException(FuentesException.Tipo.REVISION);
        auditar(next,actor,action,reason);
    }
    @Override public void vincular(FuenteDatos before,FuenteDatos next,UUID actor){
        int n=jdbc.sql("UPDATE catalogo.fuente SET credential_ref=:ref,revision=:next,updated_at=:instant WHERE id=:id AND project_id=:project AND revision=:expected")
            .param("ref",next.credentialRef()).param("next",next.revision()).param("instant",Timestamp.from(next.updatedAt())).param("id",next.id()).param("project",next.projectId()).param("expected",before.revision()).update();
        if(n!=1)throw new org.dataanaliticsent.Catalogo.ConexionFuenteException(org.dataanaliticsent.Catalogo.ConexionFuenteException.Codigo.CONFLICT);
        eventoConexion(next,actor,"m1.sources.credentials.write","CHANGED");
    }
    @Override public void auditarPrueba(FuenteDatos f,UUID actor,String result){eventoConexion(f,actor,"m1.sources.connection.test",result);}
    private void eventoConexion(FuenteDatos f,UUID actor,String action,String result){
        jdbc.sql("""
            INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,occurred_at,outcome,request_id,safe_details)
            VALUES(:id,'USER',:actor,:project,'catalogo.fuente',:source,:action,clock_timestamp(),:outcome,:request,
                jsonb_build_object('source_revision',CAST(:revision AS bigint),'result',CAST(:result AS text)))
            """).param("id",UUID.randomUUID()).param("actor",actor).param("project",f.projectId()).param("source",f.id()).param("action",action)
            .param("outcome",result.equals("CHANGED")||result.equals("SUCCESS")?"SUCCESS":"FAILURE").param("request",correlacion.actual()).param("revision",f.revision()).param("result",result).update();
    }
    private void auditar(FuenteDatos f,UUID actor,String action,String reason){
        jdbc.sql("""
            INSERT INTO auditoria.evento(id,actor_type,actor_id,project_id,resource_type,resource_id,action,occurred_at,outcome,request_id,safe_details)
            VALUES(:id,'USER',:actor,:project,'catalogo.fuente',:source,:action,:instant,'SUCCESS',:request,CAST(:details AS jsonb))
            """).param("id",UUID.randomUUID()).param("actor",actor).param("project",f.projectId()).param("source",f.id()).param("action",action)
            .param("instant",Timestamp.from(f.updatedAt())).param("request",correlacion.actual())
            .param("details",json.writeValueAsString(Map.of("reason",reason,"revision",f.revision(),"status",f.status().name().toLowerCase(Locale.ROOT)))).update();
    }
}
