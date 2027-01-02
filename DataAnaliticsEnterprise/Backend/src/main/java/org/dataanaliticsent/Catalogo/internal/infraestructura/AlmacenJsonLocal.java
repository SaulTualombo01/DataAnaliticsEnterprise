package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.dataanaliticsent.Catalogo.JsonException;
import org.dataanaliticsent.Catalogo.internal.dominio.AlmacenJson;
import org.dataanaliticsent.Catalogo.internal.dominio.ArchivoJson;
import org.dataanaliticsent.Catalogo.internal.dominio.EsquemaJson;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static org.dataanaliticsent.Catalogo.JsonException.Codigo.*;

/** Comparte el directorio privado de archivos de origen con CSV; UUID generado en servidor y extensión .json. */
@Component
public class AlmacenJsonLocal implements AlmacenJson {
    public static final int MAX_BYTES = 10 * 1024 * 1024;
    private final String directory;
    private final Semaphore slots = new Semaphore(2);
    public AlmacenJsonLocal(@Value("${tic.catalogo.csv.directory:}") String directory) { this.directory = directory; }

    private Path path(UUID id) throws IOException {
        if (directory.isBlank()) throw new JsonException(STORAGE_UNAVAILABLE);
        Path root = Path.of(directory).normalize();
        if (!root.isAbsolute() || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) || !root.toRealPath().equals(root)) throw new JsonException(STORAGE_UNAVAILABLE);
        return root.resolve(id + ".json");
    }

    @Override public ArchivoJson guardar(UUID id, UUID project, UUID actor, String pointer, InputStream input, Instant now) {
        InferidorJson.puntero(pointer);
        if (!slots.tryAcquire()) throw new JsonException(BUSY);
        try {
            Path target = path(id);
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new JsonException(TOO_LARGE);
            var schema = inferir(bytes, pointer);
            escribir(target, bytes);
            return new ArchivoJson(id, project, actor, bytes.length, sha256(bytes), pointer, schema.campos().size(),
                schema.sampledRecords(), schema.sampleComplete(), now);
        } catch (IOException | InvalidPathException e) { throw new JsonException(STORAGE_UNAVAILABLE);
        } finally { slots.release(); }
    }

    @Override public EsquemaJson analizar(ArchivoJson file) {
        if (!slots.tryAcquire()) throw new JsonException(BUSY);
        try {
            Path p = path(file.id());
            if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS) || Files.size(p) != file.sizeBytes()) throw new JsonException(INTEGRITY);
            byte[] bytes;
            try (var in = Files.newInputStream(p, LinkOption.NOFOLLOW_LINKS)) { bytes = in.readNBytes(MAX_BYTES + 1); }
            if (!sha256(bytes).equals(file.sha256())) throw new JsonException(INTEGRITY);
            return inferir(bytes, file.recordsPointer());
        } catch (IOException | InvalidPathException e) { throw new JsonException(STORAGE_UNAVAILABLE);
        } finally { slots.release(); }
    }

    @Override public void descartar(UUID id) {
        try { Files.deleteIfExists(path(id)); } catch (IOException e) { throw new JsonException(STORAGE_UNAVAILABLE); }
    }

    private static void escribir(Path target, byte[] bytes) throws IOException {
        boolean created = false, written = false;
        try (var out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            created = true;
            out.write(bytes);
            written = true;
        } finally { if (created && !written) Files.deleteIfExists(target); }
    }

    private static EsquemaJson inferir(byte[] bytes, String pointer) {
        try {
            var chars = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
            if (chars.hasRemaining() && chars.charAt(0) == '\ufeff') chars.get();
            return InferidorJson.analizar(chars.array(), chars.arrayOffset() + chars.position(), chars.remaining(), pointer);
        } catch (CharacterCodingException e) { throw new JsonException(INVALID); }
    }

    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
