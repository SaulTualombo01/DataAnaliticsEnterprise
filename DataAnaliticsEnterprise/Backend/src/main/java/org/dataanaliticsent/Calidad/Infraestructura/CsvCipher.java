package org.dataanaliticsent.Calidad.Infraestructura;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** El identificador de clave permanece en el sobre para permitir rotación sin perder históricos. */
@Component
public class CsvCipher {
    private final Map<String, SecretKey> keys = new HashMap<>();
    private final String active;
    private final SecureRandom random = new SecureRandom();

    public CsvCipher(ObjectMapper mapper, @Value("${m2.csv.key:}") String key,
                     @Value("${m2.csv.keys:}") String ring, @Value("${m2.csv.active-key:v1}") String active) {
        this.active = active;
        Map<String, String> values = ring.isBlank() ? Map.of() : mapper.readValue(ring, new TypeReference<>() {});
        if (!key.isBlank()) values = new HashMap<>(values);
        if (!key.isBlank()) values.putIfAbsent("v1", key);
        values.forEach((id, encoded) -> {
            byte[] material = Base64.getDecoder().decode(encoded);
            if (!id.matches("[a-zA-Z0-9_-]{1,40}") || material.length != 32) {
                throw new IllegalArgumentException("Revisa las claves de cifrado de CSV.");
            }
            keys.put(id, new SecretKeySpec(material, "AES"));
        });
    }

    public void requireConfigured() {
        if (!keys.containsKey(active)) throw new Unavailable();
    }

    public String encrypt(String text, UUID project, UUID resource) {
        requireConfigured();
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(active), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(aad(project, resource));
            return active + ":" + Base64.getEncoder().encodeToString(nonce) + ":"
                    + Base64.getEncoder().encodeToString(cipher.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException failure) {
            throw new Unavailable();
        }
    }

    public String decrypt(String value, UUID project, UUID resource) {
        try {
            String[] parts = value.split(":", -1);
            if (parts.length != 3 || !keys.containsKey(parts[0])) throw new Unavailable();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keys.get(parts[0]), new GCMParameterSpec(128, Base64.getDecoder().decode(parts[1])));
            cipher.updateAAD(aad(project, resource));
            return new String(cipher.doFinal(Base64.getDecoder().decode(parts[2])), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException failure) {
            throw new Unavailable();
        }
    }

    private static byte[] aad(UUID project, UUID resource) {
        return ("m2.csv.v1|" + project + "|" + resource).getBytes(StandardCharsets.UTF_8);
    }

    public static class Unavailable extends RuntimeException {
        public Unavailable() { super("El administrador debe configurar la clave de cifrado de CSV."); }
    }
}
