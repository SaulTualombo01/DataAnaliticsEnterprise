package org.dataanaliticsent.Gobierno;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Empresa y proyecto reales en el tronco común. Desde V63 los eventos y versiones de M3 viven en
 * auditoria.evento y versionado.version_recurso, cuyas claves foráneas exigen que el proyecto exista.
 */
final class ProyectoDePrueba {
    private ProyectoDePrueba() { }

    static UUID crear(JdbcClient jdbc) {
        UUID org = UUID.randomUUID();
        UUID proyecto = UUID.randomUUID();
        jdbc.sql("INSERT INTO contexto.organizacion(id,name) VALUES(:id,:n)").param("id", org).param("n", "Empresa " + org).update();
        jdbc.sql("INSERT INTO contexto.proyecto(id,organization_id,name) VALUES(:id,:o,'Gobierno de prueba')")
                .param("id", proyecto).param("o", org).update();
        return proyecto;
    }

    static UUID organizacion(JdbcClient jdbc, UUID proyecto) {
        return jdbc.sql("SELECT organization_id FROM contexto.proyecto WHERE id=:p").param("p", proyecto).query(UUID.class).single();
    }
}
