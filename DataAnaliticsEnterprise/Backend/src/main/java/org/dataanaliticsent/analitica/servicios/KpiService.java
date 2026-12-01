package org.dataanaliticsent.analitica.servicios;

import java.util.UUID;
import org.dataanaliticsent.analitica.dto.KpiEvaluateRequest;
import org.dataanaliticsent.analitica.dto.KpiEvaluateResponse;

public interface KpiService {

    /**
     * Exige identidad verificada y permiso de analítica sobre {@code projectId}. El controlador lo
     * invoca antes de leer el cuerpo, para que un actor sin permiso nunca reciba errores de validación.
     */
    void exigirPermisoEvaluacion(UUID projectId);

    /**
     * Evalúa los KPIs solicitados dentro del proyecto indicado. Exige identidad verificada y
     * permiso de analítica sobre {@code projectId} antes de leer cualquier dato.
     */
    KpiEvaluateResponse evaluar(UUID projectId, KpiEvaluateRequest solicitud);
}
