package org.dataanaliticsent.analitica.servicios;

/** El bean LecturasApi no está disponible en el perfil de arranque actual (p. ej. M0 aislado). */
public class LecturasApiNoDisponibleException extends RuntimeException {

    public LecturasApiNoDisponibleException() {
        super("LecturasApi no disponible: TC13/M1 no integrado en este perfil");
    }
}
