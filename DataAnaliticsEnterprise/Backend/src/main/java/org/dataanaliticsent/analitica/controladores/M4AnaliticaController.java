package org.dataanaliticsent.analitica.controladores;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.dataanaliticsent.analitica.dto.KpiEvaluateRequest;
import org.dataanaliticsent.analitica.servicios.KpiService;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * Las respuestas de éxito usan la envoltura {data, meta} del tronco común. La evaluación recibe el
 * cuerpo sin convertir: primero se autoriza el proyecto de la ruta y solo después se valida la solicitud.
 */
@RestController
public class M4AnaliticaController {

    private final KpiService kpiService;
    private final ProblemasHttp salida;
    private final ObjectMapper json;

    public M4AnaliticaController(KpiService kpiService, ProblemasHttp salida, ObjectMapper json) {
        this.kpiService = kpiService;
        this.salida = salida;
        this.json = json;
    }

    @GetMapping("/api/v1/analitica/ping")
    public void ping(HttpServletRequest request, HttpServletResponse response) throws IOException {
        salida.datos(request, response, Map.of("message", "M4 Analitica operativo"));
    }

    @PostMapping("/api/v1/projects/{projectId}/analytics/kpis/evaluate")
    public void evaluarKpis(
            @PathVariable UUID projectId,
            @RequestBody(required = false) String cuerpo,
            HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        // Zero-Trust: sesión (401) y CSRF ya validados por Spring Security; permiso del proyecto
        // (403) se exige ANTES de deserializar el cuerpo.
        kpiService.exigirPermisoEvaluacion(projectId);
        response.setStatus(201); // contrato 0.3.0: evaluación aceptada
        salida.datos(request, response, kpiService.evaluar(projectId, leerSolicitud(cuerpo)));
    }

    private KpiEvaluateRequest leerSolicitud(String cuerpo) {
        if (cuerpo == null || cuerpo.isBlank()) {
            throw new IllegalArgumentException("La solicitud de evaluación es obligatoria");
        }
        KpiEvaluateRequest solicitud = json.readValue(cuerpo, KpiEvaluateRequest.class);
        if (solicitud == null) {
            throw new IllegalArgumentException("La solicitud de evaluación es obligatoria");
        }
        return solicitud;
    }
}
