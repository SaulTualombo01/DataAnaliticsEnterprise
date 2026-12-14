package org.dataanaliticsent.TroncoComun.lecturas.internal.presentacion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.io.IOException;
import java.util.*;
import jakarta.servlet.http.*;
import org.dataanaliticsent.TroncoComun.lecturas.*;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.web.bind.annotation.*;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@RestController
public class LecturasController {
    private final LecturasApi api;private final ProblemasHttp salida;
    public LecturasController(LecturasApi api,ProblemasHttp salida){this.api=api;this.salida=salida;}
    @PostMapping("/api/v1/projects/{project}/reads")
    public void leer(@PathVariable String project,HttpServletRequest req,HttpServletResponse res)throws IOException {
        JsonLecturas.query(req,Set.of());var n=JsonLecturas.body(req,Set.of("asset_id","metadata_version_id","field_ids","mode","max_rows","max_bytes","timeout_ms"));
        UUID p=JsonLecturas.id(project);var request=new LecturasApi.Solicitud(JsonLecturas.id(JsonLecturas.text(n,"asset_id")),JsonLecturas.id(JsonLecturas.text(n,"metadata_version_id")),JsonLecturas.strings(n,"field_ids",100).stream().map(JsonLecturas::id).toList(),JsonLecturas.text(n,"mode"),JsonLecturas.number(n,"max_rows"),JsonLecturas.number(n,"max_bytes"),JsonLecturas.number(n,"timeout_ms"));
        var result=api.leer(p,request);res.setStatus(201);res.setHeader("Location","/api/v1/projects/"+p+"/reads/"+result.read().read_id());salida.datos(req,res,result);
    }
    @GetMapping("/api/v1/projects/{project}/reads/{read}")
    public void recibo(@PathVariable String project,@PathVariable String read,HttpServletRequest req,HttpServletResponse res)throws IOException {
        JsonLecturas.query(req,Set.of());salida.datos(req,res,api.consultar(JsonLecturas.id(project),JsonLecturas.id(read)).orElseThrow(()->new LecturasException(LecturasException.Codigo.NOT_FOUND)));
    }
}
