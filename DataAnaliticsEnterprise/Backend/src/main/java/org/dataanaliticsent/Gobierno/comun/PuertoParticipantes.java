package org.dataanaliticsent.Gobierno.comun;

import java.util.UUID;

/**
 * Comprueba que un usuario participa en un proyecto: cuenta activa, membresía vigente y un rol
 * funcional activo en él. Lo usa M3 para que el responsable (owner_id) de una política o de una
 * ficha sea una persona real del proyecto. Lo implementa un adaptador sobre el tronco común.
 */
public interface PuertoParticipantes {
    boolean participaEnProyecto(UUID projectId, UUID userId);

    /** Lanza IllegalArgumentException (422) si el responsable indicado no participa en el proyecto. */
    default void exigirResponsable(UUID projectId, UUID ownerId) {
        if (ownerId != null && !participaEnProyecto(projectId, ownerId)) {
            throw new IllegalArgumentException("owner_id debe ser un usuario con un rol vigente en el proyecto");
        }
    }
}
