package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.JsonException;
import org.dataanaliticsent.Catalogo.internal.dominio.ArchivoJson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.dataanaliticsent.Catalogo.JsonException.Codigo.*;
import static org.junit.jupiter.api.Assertions.*;

class AlmacenJsonLocalTests {
    @TempDir Path dir;
    private AlmacenJsonLocal almacen() { return new AlmacenJsonLocal(dir.toString()); }
    private static ArchivoJson guardar(AlmacenJsonLocal a, InputStream in) {
        return a.guardar(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "", in, Instant.now());
    }
    private static InputStream texto(String s) { return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)); }
    private static void rechaza(JsonException.Codigo codigo, org.junit.jupiter.api.function.Executable e) {
        var error = assertThrows(JsonException.class, e);
        assertEquals(codigo, error.codigo());
        assertNull(error.getCause());
    }
    private long archivos() throws IOException { try (var list = Files.list(dir)) { return list.count(); } }

    @Test void guardaReabreYDescarta() throws Exception {
        var a = almacen();
        var f = guardar(a, texto("\ufeff[{\"id\":1}]"));
        assertEquals(13, f.sizeBytes());
        assertEquals(1, f.fieldCount());
        assertEquals("/id", a.analizar(f).campos().getFirst().path());
        assertTrue(Files.exists(dir.resolve(f.id() + ".json")));
        a.descartar(f.id());
        assertEquals(0, archivos());
    }

    @Test void contenidoInvalidoDemasiadoGrandeOInterrumpidoNoDejaArchivos() throws Exception {
        var a = almacen();
        rechaza(INVALID, () -> guardar(a, new ByteArrayInputStream(new byte[] {'[', '{', '"', (byte) 0xff, '"', ':', '1', '}', ']'})));
        rechaza(INVALID, () -> guardar(a, new ByteArrayInputStream("[{\"a\":1}]".getBytes(StandardCharsets.UTF_16LE))));
        rechaza(INVALID, () -> guardar(a, texto("")));
        rechaza(TOO_LARGE, () -> guardar(a, new ByteArrayInputStream(new byte[AlmacenJsonLocal.MAX_BYTES + 1])));
        rechaza(STORAGE_UNAVAILABLE, () -> guardar(a, new InputStream() { @Override public int read() throws IOException { throw new IOException("NO_EXPONER"); } }));
        assertEquals(0, archivos());
        assertDoesNotThrow(() -> guardar(a, texto("{\"a\":1}")));
    }

    @Test void manipulacionDelMismoTamanoOAusenciaSeDetecta() throws Exception {
        var a = almacen();
        var f = guardar(a, texto("[{\"id\":1}]"));
        Files.writeString(dir.resolve(f.id() + ".json"), "[{\"id\":2}]");
        rechaza(INTEGRITY, () -> a.analizar(f));
        Files.delete(dir.resolve(f.id() + ".json"));
        rechaza(INTEGRITY, () -> a.analizar(f));
    }

    @Test void directorioNoConfiguradoORelativoFallaSinImpedirElArranque() {
        for (String root : List.of("", "relativo", dir.resolve("ausente").toString()))
            rechaza(STORAGE_UNAVAILABLE, () -> guardar(new AlmacenJsonLocal(root), texto("{\"a\":1}")));
    }
}
