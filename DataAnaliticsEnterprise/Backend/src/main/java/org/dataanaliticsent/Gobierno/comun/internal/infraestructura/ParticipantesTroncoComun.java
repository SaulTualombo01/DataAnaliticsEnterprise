package org.dataanaliticsent.Gobierno.comun.internal.infraestructura;

import java.util.UUID;
import org.dataanaliticsent.Gobierno.comun.PermisosGobierno;
import org.dataanaliticsent.Gobierno.comun.PuertoParticipantes;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.springframework.stereotype.Component;

/**
 * Participación evaluada con el RBAC del tronco común, sin leer sus tablas: un usuario participa si
 * tiene m3.policies.read en el proyecto. V34 concede ese permiso a los cuatro roles funcionales, así
 * que equivale a cuenta activa + membresía vigente + rol funcional activo. Los administradores sin
 * rol funcional en el proyecto no cuentan como participantes.
 */
@Component
class ParticipantesTroncoComun implements PuertoParticipantes {
    private final AutorizacionApi autorizacion;

    ParticipantesTroncoComun(AutorizacionApi autorizacion) { this.autorizacion = autorizacion; }

    @Override
    public boolean participaEnProyecto(UUID projectId, UUID userId) {
        return autorizacion.evaluar(userId, SolicitudAcceso.proyecto(PermisosGobierno.POLITICAS_LEER, projectId)).permitido();
    }
}
