package epochcraft.cn.qlogin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Protect email and authenticator secrets at rest. Keep the key separate from exported databases. */
final class SecretStore {
    private final Path keyFile;
    private final SecureRandom random = new SecureRandom();
    private SecretKeySpec key;

    SecretStore(Path directory) {
        keyFile = directory.resolve("qlogin.key");
    }

    private SecretKeySpec key(boolean create) throws IOException {
        if (key != null) return key;
        if (create && !Files.exists(keyFile)) {
            byte[] material = new byte[32];
            random.nextBytes(material);
            if (keyFile.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createFile(keyFile, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            } else {
                Files.createFile(keyFile);
            }
            Files.write(keyFile, material, StandardOpenOption.WRITE);
        }
        byte[] material = Files.readAllBytes(keyFile);
        if (material.length != 32) throw new IOException("Invalid qlogin.key");
        return key = new SecretKeySpec(material, "AES");
    }

    String seal(UUID id, String field, String value) {
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true), new GCMParameterSpec(128, iv));
            cipher.updateAAD((id + "/" + field).getBytes(StandardCharsets.UTF_8));
            byte[] ciphertext = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder encoder = Base64.getEncoder();
            return encoder.encodeToString(iv) + "." + encoder.encodeToString(ciphertext);
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Cannot store " + field, e);
        }
    }

    String open(UUID id, String field, String sealed) {
        if (sealed == null) return null;
        try {
            String[] parts = sealed.split("\\.", -1);
            if (parts.length != 2) throw new IllegalArgumentException();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, Base64.getDecoder().decode(parts[0])));
            cipher.updateAAD((id + "/" + field).getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Base64.getDecoder().decode(parts[1])), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            throw new IllegalStateException("Cannot read " + field + ". Restore the original qlogin.key.", e);
        }
    }
}
