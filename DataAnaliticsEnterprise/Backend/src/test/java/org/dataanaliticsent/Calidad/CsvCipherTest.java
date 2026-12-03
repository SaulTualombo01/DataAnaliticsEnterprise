package org.dataanaliticsent.Calidad;

import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.dataanaliticsent.Calidad.Infraestructura.CsvCipher;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class CsvCipherTest {
    @Test void ciphertextNoPuedeMoverseAUnProyectoORegistroDistinto() {
        var cipher = new CsvCipher(JsonMapper.builder().build(), Base64.getEncoder().encodeToString(new byte[32]), "", "v1");
        UUID project = UUID.randomUUID(), record = UUID.randomUUID();
        String encrypted = cipher.encrypt("dato de prueba", project, record);
        assertEquals("dato de prueba", cipher.decrypt(encrypted, project, record));
        assertNotEquals(encrypted, cipher.encrypt("dato de prueba", project, record));
        assertThrows(CsvCipher.Unavailable.class, () -> cipher.decrypt(encrypted, UUID.randomUUID(), record));
        assertThrows(CsvCipher.Unavailable.class, () -> cipher.decrypt(encrypted, project, UUID.randomUUID()));
        assertThrows(CsvCipher.Unavailable.class, () -> new CsvCipher(JsonMapper.builder().build(), "", "", "v1").encrypt("dato", project, record));
    }
    @Test void rotacionConservaLecturaDeSobresAntiguosSinReutilizarLaClaveActiva() {
        var mapper = JsonMapper.builder().build();
        String oldKey = Base64.getEncoder().encodeToString(new byte[32]);
        byte[] bytes = new byte[32]; java.util.Arrays.fill(bytes, (byte) 1);
        String ring = mapper.writeValueAsString(Map.of("v1", oldKey, "v2", Base64.getEncoder().encodeToString(bytes)));
        var old = new CsvCipher(mapper, oldKey, "", "v1");
        var rotated = new CsvCipher(mapper, "", ring, "v2");
        UUID project = UUID.randomUUID(), record = UUID.randomUUID();
        assertEquals("histórico", rotated.decrypt(old.encrypt("histórico", project, record), project, record));
        String current = rotated.encrypt("nuevo", project, record);
        assertTrue(current.startsWith("v2:"));
        assertThrows(CsvCipher.Unavailable.class, () -> old.decrypt(current, project, record));
    }
}
