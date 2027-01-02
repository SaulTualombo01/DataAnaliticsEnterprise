package org.dataanaliticsent.Catalogo.internal.presentacion;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import jakarta.servlet.http.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.core.*;

@RestController
public class DescubrimientoMetadatosController {
    private final DescubrimientoPostgresApi api;private final DescubrimientoMysqlApi mysql;private final ProblemasHttp salida;
    public DescubrimientoMetadatosController(DescubrimientoPostgresApi api,DescubrimientoMysqlApi mysql,ProblemasHttp salida){this.api=api;this.mysql=mysql;this.salida=salida;}
    record Tabla(UUID asset_id,UUID metadata_version_id,String namespace,String name,int column_count,int constraint_count,String outcome){}
    record Ausente(UUID asset_id,UUID metadata_version_id,String namespace,String name){}
    record Resultado(UUID request_id,UUID project_id,UUID source_id,Instant completed_at,UUID execution_id,List<Tabla> tables,List<Ausente> missing_tables){}
    private static final JsonMapper JSON=JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    @PostMapping("/api/v1/projects/{project_id}/sources/{source_id}/postgres-discoveries")
    public void descubrir(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res)throws IOException {
        var bytes=cuerpo(req);
        var schemas=new ArrayList<String>();long revision;
        try {
            var n=JSON.readTree(bytes);
            if(n==null||!n.isObject()||!new HashSet<>(n.propertyNames()).equals(Set.of("expected_revision","schemas")))throw new IllegalArgumentException();
            var v=n.get("expected_revision");if(!v.isIntegralNumber()||!v.canConvertToLong()||v.longValue()<0)throw new IllegalArgumentException();revision=v.longValue();
            var list=n.get("schemas");if(!list.isArray()||list.isEmpty()||list.size()>10)throw new IllegalArgumentException();
            for(var s:list){if(!s.isString()||s.asString().isBlank()||s.asString().length()>500)throw new IllegalArgumentException();schemas.add(s.asString());}
        }catch(JacksonException e){throw new IllegalArgumentException();}
        var r=api.descubrir(new DescubrimientoPostgresApi.Solicitud(ParametrosCatalogo.id(project_id,"path","project_id"),ParametrosCatalogo.id(source_id,"path","source_id"),schemas,revision));
        responder(req,res,r);
    }
    @PostMapping("/api/v1/projects/{project_id}/sources/{source_id}/mysql-discoveries")
    public void descubrirMysql(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res)throws IOException {
        var bytes=cuerpo(req);long revision;
        try {
            var n=JSON.readTree(bytes);
            if(n==null||!n.isObject()||!new HashSet<>(n.propertyNames()).equals(Set.of("expected_revision")))throw new IllegalArgumentException();
            var v=n.get("expected_revision");if(!v.isIntegralNumber()||!v.canConvertToLong()||v.longValue()<0)throw new IllegalArgumentException();revision=v.longValue();
        }catch(JacksonException e){throw new IllegalArgumentException();}
        responder(req,res,mysql.descubrirMysql(new DescubrimientoMysqlApi.Solicitud(ParametrosCatalogo.id(project_id,"path","project_id"),ParametrosCatalogo.id(source_id,"path","source_id"),revision)));
    }
    private static byte[] cuerpo(HttpServletRequest req)throws IOException{
        ParametrosCatalogo.query(req,Set.of());
        if(req.getContentType()==null||!req.getContentType().split(";",2)[0].strip().equalsIgnoreCase("application/json"))throw new FuentesException(FuentesException.Tipo.FORMATO);
        var bytes=req.getInputStream().readNBytes(16385);if(bytes.length>16384)throw new FuentesException(FuentesException.Tipo.DEMASIADO_GRANDE);
        return bytes;
    }
    private void responder(HttpServletRequest req,HttpServletResponse res,DescubrimientoPostgresApi.Resultado r)throws IOException{
        res.setStatus(201);salida.datos(req,res,new Resultado(r.requestId(),r.projectId(),r.sourceId(),r.completedAt(),r.executionId(),r.tables().stream()
            .map(t->new Tabla(t.assetId(),t.metadataVersionId(),t.namespace(),t.name(),t.columnCount(),t.constraintCount(),t.outcome().name())).toList(),
            r.missingTables().stream().map(t->new Ausente(t.assetId(),t.metadataVersionId(),t.namespace(),t.name())).toList()));
    }
}
