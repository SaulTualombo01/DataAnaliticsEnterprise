package org.dataanaliticsent.Gobierno.comun.internal.infraestructura;

import java.util.UUID;
import org.dataanaliticsent.Gobierno.comun.PuertoCorrelacion;
import org.dataanaliticsent.TroncoComun.errores.CorrelacionOperacionApi;
import org.springframework.stereotype.Component;

/** El request_id que fija CorrelacionHttpFilter del tronco: el mismo de la cabecera X-Request-Id. */
@Component
class CorrelacionTroncoComun implements PuertoCorrelacion {
    private final CorrelacionOperacionApi correlacion;

    CorrelacionTroncoComun(CorrelacionOperacionApi correlacion) { this.correlacion = correlacion; }

    @Override
    public UUID actual() { return correlacion.actual(); }
}
