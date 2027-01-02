package org.dataanaliticsent.Catalogo.internal.presentacion;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import jakarta.servlet.http.*;
import org.dataanaliticsent.Catalogo.FuentesApi;
import org.dataanaliticsent.Catalogo.FuentesException;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.JacksonException;

@RestController
@RequestMapping("/api/v1/projects/{project_id}/sources")
public class FuentesController {
    private final FuentesApi api;private final ProblemasHttp salida;
    public FuentesController(FuentesApi api,ProblemasHttp salida){this.api=api;this.salida=salida;}
    record FuenteHttp(UUID id,UUID organization_id,UUID project_id,String name,String type,String status,long revision,Instant created_at,Instant updated_at){}
    record DetalleHttp(UUID id,UUID organization_id,UUID project_id,String name,String type,String status,long revision,Instant created_at,Instant updated_at,Map<String,String> configuration){}
    record ReciboHttp(UUID id,UUID project_id,String status,long revision,Instant updated_at){}
    record PageInfo(int page,int page_size,int returned_count,boolean has_next){}
    private static String code(Enum<?> e){return e.name().toLowerCase(Locale.ROOT);}
    private static UUID id(String s,String field){return ParametrosCatalogo.id(s,"path",field);}
    private static FuenteHttp resumen(FuentesApi.Resumen s){return new FuenteHttp(s.id(),s.organizationId(),s.projectId(),s.name(),code(s.type()),code(s.status()),s.revision(),s.createdAt(),s.updatedAt());}
    private static final JsonMapper BODY=JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static FuentesException invalid(){return new FuentesException(FuentesException.Tipo.INVALIDA);}
    private static JsonNode body(HttpServletRequest req,Set<String> fields)throws IOException{
        String contentType=req.getContentType();
        if(contentType==null||!contentType.split(";",2)[0].strip().equalsIgnoreCase("application/json"))throw new FuentesException(FuentesException.Tipo.FORMATO);
        byte[] bytes=req.getInputStream().readNBytes(16385);
        if(bytes.length>16384)throw new FuentesException(FuentesException.Tipo.DEMASIADO_GRANDE);
        try{
            JsonNode node=BODY.readTree(bytes);
            if(node==null||!node.isObject()||!new HashSet<>(node.propertyNames()).equals(fields))throw invalid();
            return node;
        }catch(JacksonException e){throw invalid();}
    }
    private static String text(JsonNode node,String key){var n=node.get(key);if(n==null||!n.isString())throw invalid();return n.asString();}
    private static Map<String,String> config(JsonNode node){
        var n=node.get("configuration");if(n==null||!n.isObject())throw invalid();
        var result=new HashMap<String,String>();
        for(var e:n.properties()){if(!e.getValue().isString())throw invalid();result.put(e.getKey(),e.getValue().asString());}
        return result;
    }
    private static long revision(JsonNode node){var n=node.get("expected_revision");if(n==null||!n.isIntegralNumber()||!n.canConvertToLong()||n.longValue()<0)throw invalid();return n.longValue();}
    private void recibo(FuentesApi.Recibo r,HttpServletRequest req,HttpServletResponse res) throws IOException {salida.datos(req,res,new ReciboHttp(r.id(),r.projectId(),code(r.status()),r.revision(),r.updatedAt()));}
    @PostMapping public void crear(@PathVariable String project_id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        var body=body(req,Set.of("name","type","configuration","reason"));
        ParametrosCatalogo.query(req,Set.of());
        String type=text(body,"type");if(!Set.of("postgresql","mysql","csv","json").contains(type))throw new FuentesException(FuentesException.Tipo.INVALIDA);
        var r=api.registrar(new FuentesApi.Alta(id(project_id,"project_id"),text(body,"name"),FuentesApi.Tipo.valueOf(type.toUpperCase(Locale.ROOT)),config(body),text(body,"reason")));
        res.setStatus(201);res.setHeader("Location","/api/v1/projects/"+r.projectId()+"/sources/"+r.id());recibo(r,req,res);
    }
    @GetMapping public void listar(@PathVariable String project_id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        ParametrosCatalogo.query(req,Set.of("page","page_size","status","q"));
        FuentesApi.Estado state=null;String status=req.getParameter("status");
        if(status!=null){if(!Set.of("enabled","disabled","retired").contains(status))throw new FuentesException(FuentesException.Tipo.INVALIDA);state=FuentesApi.Estado.valueOf(status.toUpperCase(Locale.ROOT));}
        var r=api.listar(id(project_id,"project_id"),state,req.getParameter("q"),ParametrosCatalogo.entero(req,"page",1,Integer.MAX_VALUE),ParametrosCatalogo.entero(req,"page_size",25,100));
        salida.datos(req,res,r.data().stream().map(FuentesController::resumen).toList(),Map.of("page_info",new PageInfo(r.page(),r.pageSize(),r.data().size(),r.hasNext())));
    }
    @GetMapping("/{source_id}") public void detalle(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        ParametrosCatalogo.query(req,Set.of());var r=api.consultar(id(project_id,"project_id"),id(source_id,"source_id")).orElseThrow(()->new FuentesException(FuentesException.Tipo.NO_DISPONIBLE));
        var s=r.source();salida.datos(req,res,new DetalleHttp(s.id(),s.organizationId(),s.projectId(),s.name(),code(s.type()),code(s.status()),s.revision(),s.createdAt(),s.updatedAt(),r.configuration()));
    }
    @PutMapping(value="/{source_id}") public void editar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        var body=body(req,Set.of("name","configuration","expected_revision","reason"));ParametrosCatalogo.query(req,Set.of());recibo(api.editar(new FuentesApi.Edicion(id(project_id,"project_id"),id(source_id,"source_id"),text(body,"name"),config(body),revision(body),text(body,"reason"))),req,res);
    }
    private void estado(String project,String source,FuentesApi.Transicion op,HttpServletRequest req,HttpServletResponse res) throws IOException {
        var body=body(req,Set.of("expected_revision","reason"));ParametrosCatalogo.query(req,Set.of());recibo(api.cambiarEstado(id(project,"project_id"),id(source,"source_id"),op,revision(body),text(body,"reason")),req,res);
    }
    @PostMapping(value="/{source_id}/activations") public void activar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res) throws IOException {estado(project_id,source_id,FuentesApi.Transicion.ENABLE,req,res);}
    @PostMapping(value="/{source_id}/deactivations") public void pausar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res) throws IOException {estado(project_id,source_id,FuentesApi.Transicion.DISABLE,req,res);}
    @PostMapping(value="/{source_id}/retirements") public void retirar(@PathVariable String project_id,@PathVariable String source_id,HttpServletRequest req,HttpServletResponse res) throws IOException {estado(project_id,source_id,FuentesApi.Transicion.RETIRE,req,res);}
}
