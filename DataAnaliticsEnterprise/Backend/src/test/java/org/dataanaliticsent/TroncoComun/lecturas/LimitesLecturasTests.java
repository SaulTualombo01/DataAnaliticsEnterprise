package org.dataanaliticsent.TroncoComun.lecturas;

import org.dataanaliticsent.TroncoComun.lecturas.internal.aplicacion.LimitesLecturas;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LimitesLecturasTests {
    @Test void operadorPuedeReducirLimitesSinElevarTechosDeSeguridad(){
        var p=new LimitesLecturas();p.setMaxRows(100);p.setMaxBytes(1024);p.setMaxTimeoutMs(1000);p.setMaxConcurrent(1);p.setMaxReceiptsPerProject(5);
        assertEquals(100,p.getMaxRows());assertEquals(1024,p.getMaxBytes());assertEquals(1000,p.getMaxTimeoutMs());assertEquals(1,p.getMaxConcurrent());assertEquals(5,p.getMaxReceiptsPerProject());
        assertThrows(IllegalArgumentException.class,()->p.setMaxRows(10001));assertThrows(IllegalArgumentException.class,()->p.setMaxBytes(10485761));assertThrows(IllegalArgumentException.class,()->p.setMaxTimeoutMs(60001));assertThrows(IllegalArgumentException.class,()->p.setMaxConcurrent(3));
    }
}
