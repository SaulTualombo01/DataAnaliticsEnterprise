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
public class CsvController {
    private final CsvApi api;private final ProblemasHttp salida;
    public CsvController(CsvApi api,ProblemasHttp salida){this.api=api;this.salida=salida;}
    record ArchivoHttp(UUID id,UUID project_id,long size_bytes,String sha256,String encoding,String delimiter,
        int column_count,int sampled_rows,boolean sample_complete,Instant created_at){}
    record DescubrimientoHttp(UUID execution_id,UUID project_id,UUID source_id,long source_revision,UUID asset_id,
        UUID metadata_version_id,String outcome,int field_count,int sampled_rows,boolean sample_complete,Instant completed_at){}
    private static final JsonMapper JSON=JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static CsvException invalid(){return new CsvException(CsvException.Codigo.INVALID);}
    private static void media(HttpServletRequest req,String expected) {
        try {
            var type=org.springframework.http.MediaType.parseMediaType(req.getContentType());
            if(!(type.getType()+"/"+type.getSubtype()).equalsIgnoreCase(expected)||
                !Set.of("charset").containsAll(type.getParameters().keySet())||
                (type.getCharset()!=null&&!type.getCharset().equals(java.nio.charset.StandardCharsets.UTF_8)))throw new CsvException(CsvException.Codigo.FORMAT);
        }catch(IllegalArgumentException e){throw new CsvException(CsvException.Codigo.FORMAT);}
    }
    @PostMapping("/api/v1/projects/{project_id}/csv-files")
    public void cargar(@PathVariable String project_id,HttpServletRequest req,HttpServletResponse res)throws IOException {
        ParametrosCatalogo.query(req,Set.of("delimiter"));media(req,"text/csv");
        if(req.getContentLengthLong()>10485760)throw new CsvException(CsvException.Codigo.TOO_LARGE);
        if(req.getHeader("Content-Encoding")!=null&&!req.getHeader("Content-Encoding").equalsIgnoreCase("identity"))throw new CsvException(CsvException.Codigo.FORMAT);
        var f=api.cargar(ParametrosCatalogo.id(project_id,"path","project_id"),Objects.requireNonNullElse(req.getParameter("delimiter"),","),req.getInputStream());
        res.setStatus(201);salida.datos(req,res,new ArchivoHttp(f.id(),f.projectId(),f.sizeBytes(),f.sha256(),f.encoding(),f.delimiter(),f.columnCount(),f.sampledRows(),f.sampleComplete(),f.createdAt()));
    }
    @PostMapping("/api/v1/projects/{project_id}/sources/{source_id}/csv-discoveries")
    public void descubrir(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res)throws IOException {
        ParametrosCatalogo.query(req,Set.of());media(req,"application/json");
        byte[] body=req.getInputStream().readNBytes(4097);if(body.length>4096)throw new CsvException(CsvException.Codigo.TOO_LARGE);
        long revision;
        try {
            var n=JSON.readTree(body);
            if(n==null||!n.isObject()||!new HashSet<>(n.propertyNames()).equals(Set.of("expected_revision")))throw invalid();
            var v=n.get("expected_revision");if(!v.isIntegralNumber()||!v.canConvertToLong()||v.longValue()<0)throw invalid();revision=v.longValue();
        }catch(JacksonException e){throw invalid();}
        var r=api.descubrir(ParametrosCatalogo.id(project_id,"path","project_id"),ParametrosCatalogo.id(source_id,"path","source_id"),revision);
        res.setStatus(201);salida.datos(req,res,new DescubrimientoHttp(r.executionId(),r.projectId(),r.sourceId(),r.sourceRevision(),r.assetId(),r.metadataVersionId(),r.outcome().toLowerCase(Locale.ROOT),r.fieldCount(),r.sampledRows(),r.sampleComplete(),r.completedAt()));
    }
}
