package org.dataanaliticsent.TroncoComun.lecturas.internal.presentacion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.io.IOException;
import java.util.*;
import jakarta.servlet.http.*;
import org.dataanaliticsent.TroncoComun.lecturas.ConcesionesContenidoApi;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.web.bind.annotation.*;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@RestController
@RequestMapping("/api/v1/organizations/{org}/projects/{project}/content-grants")
public class ConcesionesContenidoController {
    private final ConcesionesContenidoApi api;private final ProblemasHttp salida;
    public ConcesionesContenidoController(ConcesionesContenidoApi api,ProblemasHttp salida){this.api=api;this.salida=salida;}
    record PageInfo(int page,int page_size,int returned_count,boolean has_next){}
    @PostMapping public void conceder(@PathVariable String org,@PathVariable String project,HttpServletRequest req,HttpServletResponse res)throws IOException {
        JsonLecturas.query(req,Set.of());var n=JsonLecturas.body(req,Set.of("assignment_id","resource_scope","resource_id","permissions","reason"));
        var result=api.conceder(JsonLecturas.id(org),JsonLecturas.id(project),new ConcesionesContenidoApi.Alta(JsonLecturas.id(JsonLecturas.text(n,"assignment_id")),JsonLecturas.text(n,"resource_scope"),JsonLecturas.id(JsonLecturas.text(n,"resource_id")),JsonLecturas.strings(n,"permissions",3),JsonLecturas.text(n,"reason")));
        res.setStatus(201);salida.datos(req,res,result);
    }
    @GetMapping public void listar(@PathVariable String org,@PathVariable String project,HttpServletRequest req,HttpServletResponse res)throws IOException {
        JsonLecturas.query(req,Set.of("assignment_id","page","page_size"));var r=api.listar(JsonLecturas.id(org),JsonLecturas.id(project),JsonLecturas.id(req.getParameter("assignment_id")),JsonLecturas.page(req,"page",1),JsonLecturas.page(req,"page_size",25));
        salida.datos(req,res,r.data(),Map.of("page_info",new PageInfo(r.page(),r.page_size(),r.data().size(),r.has_next())));
    }
    @PostMapping("/{grant}/revocations") public void revocar(@PathVariable String org,@PathVariable String project,@PathVariable String grant,HttpServletRequest req,HttpServletResponse res)throws IOException {
        JsonLecturas.query(req,Set.of());var n=JsonLecturas.body(req,Set.of("reason"));api.revocar(JsonLecturas.id(org),JsonLecturas.id(project),JsonLecturas.id(grant),JsonLecturas.text(n,"reason"));res.setStatus(204);
    }
}
