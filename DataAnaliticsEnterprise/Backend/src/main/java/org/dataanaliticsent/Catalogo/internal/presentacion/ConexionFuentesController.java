package org.dataanaliticsent.Catalogo.internal.presentacion;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import jakarta.servlet.http.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.dataanaliticsent.TroncoComun.secretos.CredencialPostgres;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.core.*;
@RestController
@RequestMapping("/api/v1/projects/{project_id}/sources/{source_id}")
public class ConexionFuentesController {
    private final ConexionFuentesApi api;private final ProblemasHttp salida;private final boolean local;
    private static final JsonMapper JSON=JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    public ConexionFuentesController(ConexionFuentesApi api,ProblemasHttp salida,@Value("${tic.secrets.allow-local-insecure:false}") boolean local){this.api=api;this.salida=salida;this.local=local;}
    record CredencialesHttp(UUID source_id,UUID project_id,long source_revision,Long credential_revision,String status,boolean configured){}
    record PruebaHttp(UUID source_id,UUID project_id,long source_revision,String code,long duration_ms,Instant checked_at){}
    private static ConexionFuenteException invalid(){return new ConexionFuenteException(ConexionFuenteException.Codigo.INVALID);}
    private static UUID id(String s,String name){return ParametrosCatalogo.id(s,"path",name);}
    private static JsonNode body(HttpServletRequest req,Set<String> fields)throws IOException{
        String type=req.getContentType();if(type==null||!type.split(";",2)[0].strip().equalsIgnoreCase("application/json"))throw new ConexionFuenteException(ConexionFuenteException.Codigo.FORMAT);
        byte[] raw=req.getInputStream().readNBytes(32769);
        try{
            if(raw.length>32768)throw new ConexionFuenteException(ConexionFuenteException.Codigo.TOO_LARGE);
            var node=JSON.readTree(raw);if(node==null||!node.isObject()||!new HashSet<>(node.propertyNames()).equals(fields))throw invalid();return node;
        }catch(JacksonException e){throw invalid();}finally{Arrays.fill(raw,(byte)0);}
    }
    private static long revision(JsonNode n,String key){var v=n.get(key);if(v==null||!v.isIntegralNumber()||!v.canConvertToLong()||v.longValue()<0)throw invalid();return v.longValue();}
    private static String text(JsonNode n,String key){var v=n.get(key);if(v==null||!v.isString())throw invalid();return v.asString();}
    private void result(ConexionFuentesApi.Credenciales r,HttpServletRequest req,HttpServletResponse res)throws IOException{
        salida.datos(req,res,new CredencialesHttp(r.sourceId(),r.projectId(),r.sourceRevision(),r.credentialRevision(),r.status(),r.configured()));
    }
    @GetMapping("/credentials") public void consultar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res)throws IOException{
        ParametrosCatalogo.query(req,Set.of());result(api.consultar(id(project_id,"project_id"),id(source_id,"source_id")),req,res);
    }
    @PutMapping("/credentials") public void guardar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res)throws IOException{
        if(!req.isSecure()&&!(local&&Set.of("127.0.0.1","::1","0:0:0:0:0:0:0:1").contains(req.getRemoteAddr())))throw new ConexionFuenteException(ConexionFuenteException.Codigo.INSECURE_TRANSPORT);
        var n=body(req,Set.of("expected_revision","expected_credential_revision","username","password","reason"));ParametrosCatalogo.query(req,Set.of());
        char[] u=text(n,"username").toCharArray(),p=text(n,"password").toCharArray();
        try(var material=new CredencialPostgres(u,p)){
            Long expected=n.get("expected_credential_revision").isNull()?null:revision(n,"expected_credential_revision");
            result(api.guardar(id(project_id,"project_id"),id(source_id,"source_id"),revision(n,"expected_revision"),expected,material,text(n,"reason")),req,res);
        }finally{Arrays.fill(u,'\0');Arrays.fill(p,'\0');}
    }
    private void cambiar(String project,String source,boolean retired,HttpServletRequest req,HttpServletResponse res)throws IOException{
        var n=body(req,Set.of("expected_revision","expected_credential_revision","reason"));ParametrosCatalogo.query(req,Set.of());
        var p=id(project,"project_id");var s=id(source,"source_id");var r=retired?api.retirar(p,s,revision(n,"expected_revision"),revision(n,"expected_credential_revision"),text(n,"reason")):
            api.deshabilitar(p,s,revision(n,"expected_revision"),revision(n,"expected_credential_revision"),text(n,"reason"));result(r,req,res);
    }
    @PostMapping("/credentials/deactivations") public void deshabilitar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res)throws IOException{cambiar(project_id,source_id,false,req,res);}
    @PostMapping("/credentials/retirements") public void retirar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res)throws IOException{cambiar(project_id,source_id,true,req,res);}
    @PostMapping("/connection-tests") public void probar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res)throws IOException{
        var n=body(req,Set.of("expected_revision"));ParametrosCatalogo.query(req,Set.of());var r=api.probar(id(project_id,"project_id"),id(source_id,"source_id"),revision(n,"expected_revision"));
        salida.datos(req,res,new PruebaHttp(r.sourceId(),r.projectId(),r.sourceRevision(),r.code().name().toLowerCase(Locale.ROOT),r.durationMs(),r.checkedAt()));
    }
}
