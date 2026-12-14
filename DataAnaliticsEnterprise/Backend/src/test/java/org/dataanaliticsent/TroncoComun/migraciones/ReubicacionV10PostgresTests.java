package org.dataanaliticsent.TroncoComun.migraciones;

import java.nio.file.*;
import java.util.*;
import org.dataanaliticsent.TroncoComun.migraciones.internal.infraestructura.ConfiguracionMigraciones;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Tag("postgres")
class ReubicacionV10PostgresTests {
    @TempDir Path temp;
    @Test void validaV10YaAplicadaDesdeLaUbicacionAnteriorSinRepararNiMigrar()throws Exception{
        String base=System.getenv("DB_RECONCILE_BASE");
        assertNotNull(base);assertTrue(base.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/tic_reconcile_"));
        String script="V10__lecturas_csv_y_concesiones_explicitas.sql";
        try(var in=getClass().getClassLoader().getResourceAsStream("db/migration-lecturas/"+script)){
            assertNotNull(in);Files.copy(in,temp.resolve(script));
        }
        var original=Flyway.configure().dataSource(base+11,System.getenv("DB_USER"),System.getenv("DB_PASSWORD"))
            .locations(ConfiguracionMigraciones.COMUN,ConfiguracionMigraciones.M0,"filesystem:"+temp.toAbsolutePath().toString().replace('\\','/')).load();
        original.migrate();var old=Arrays.stream(original.info().applied()).map(m->m.getScript()+":"+m.getChecksum()).toList();
        var conf=Flyway.configure().dataSource(base+11,System.getenv("DB_USER"),System.getenv("DB_PASSWORD"));
        ConfiguracionMigraciones.preparar(conf,true);var updated=conf.load();
        assertTrue(updated.validateWithResult().validationSuccessful);assertEquals(0,updated.migrate().migrationsExecuted);
        assertEquals(old,Arrays.stream(updated.info().applied()).map(m->m.getScript()+":"+m.getChecksum()).toList());
        assertEquals("10",updated.info().current().getVersion().getVersion());
    }
}
