package org.dataanaliticsent.Gobierno.fichas.internal.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.dataanaliticsent.Gobierno.auditoria.internal.aplicacion.ServicioAuditoria;
import org.dataanaliticsent.Gobierno.comun.DoblesGobierno;
import org.dataanaliticsent.Gobierno.comun.PermisosGobierno;
import org.dataanaliticsent.Gobierno.fichas.FichasGobiernoApi.Clasificacion;
import org.dataanaliticsent.Gobierno.fichas.FichasGobiernoApi.DatosFicha;
import org.dataanaliticsent.Gobierno.fichas.FichasGobiernoApi.Ficha;
import org.dataanaliticsent.Gobierno.versionado.internal.aplicacion.ServicioVersionado;
import org.junit.jupiter.api.Test;

class ServicioFichasTests {
    private static final UUID P = DoblesGobierno.PROYECTO;
    private static final UUID ACTIVO = UUID.fromString("00000000-0000-4000-8000-0000000000d1");
    private static final UUID EXTERNO = UUID.fromString("00000000-0000-4000-8000-0000000000e1");

    private final DoblesGobierno.Auditoria eventos = new DoblesGobierno.Auditoria();
    private final DoblesGobierno.Versiones versiones = new DoblesGobierno.Versiones();
    private final DoblesGobierno.Autorizacion autorizacion = new DoblesGobierno.Autorizacion()
            .conceder(PermisosGobierno.FICHAS_ACTUALIZAR, P).conceder(PermisosGobierno.FICHAS_LEER, P);
    private final DoblesGobierno.Fichas fichas = new DoblesGobierno.Fichas();
    private final DoblesGobierno.Participantes participantes = new DoblesGobierno.Participantes();
    private final ServicioFichas servicio = new ServicioFichas(fichas,
            new ServicioAuditoria(eventos, DoblesGobierno.identidad(), autorizacion),
            new ServicioVersionado(versiones, DoblesGobierno.identidad(), autorizacion),
            DoblesGobierno.identidad(), autorizacion, new DoblesGobierno.Catalogo().registrar(P, ACTIVO),
            participantes, DoblesGobierno.sinTransaccion(), DoblesGobierno.RELOJ);

    @Test
    void unResponsableQueNoParticipaSeRechazaSinGuardarNada() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> servicio.guardar(new DatosFicha(P, ACTIVO, null, EXTERNO, Clasificacion.INTERNA, "Alta")));

        assertTrue(error.getMessage().contains("owner_id"));
        assertTrue(fichas.datos.isEmpty());
        assertTrue(eventos.eventos.isEmpty());
        assertTrue(versiones.versiones.isEmpty());
    }

    @Test
    void sinResponsableOConUnParticipanteSeGuarda() {
        Ficha sinResponsable = servicio.guardar(new DatosFicha(P, ACTIVO, null, null, Clasificacion.INTERNA, "Alta"));
        assertNull(sinResponsable.ownerId());

        Ficha conResponsable = servicio.guardar(new DatosFicha(P, ACTIVO, 0L, DoblesGobierno.ACTOR, Clasificacion.INTERNA, "Asignar"));
        assertEquals(DoblesGobierno.ACTOR, conResponsable.ownerId());
    }

    @Test
    void conservarUnResponsableQueYaNoParticipaNoBloqueaOtrosCambios() {
        participantes.registrar(P, EXTERNO);
        servicio.guardar(new DatosFicha(P, ACTIVO, null, EXTERNO, Clasificacion.INTERNA, "Alta"));
        participantes.retirar(P, EXTERNO);

        Ficha reclasificada = servicio.guardar(new DatosFicha(P, ACTIVO, 0L, EXTERNO, Clasificacion.CONFIDENCIAL, "Reclasificar"));
        assertEquals(Clasificacion.CONFIDENCIAL, reclasificada.classification());
        assertEquals(EXTERNO, reclasificada.ownerId());
    }
}
