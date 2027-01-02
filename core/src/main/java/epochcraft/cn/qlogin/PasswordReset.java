package epochcraft.cn.qlogin;

import java.io.Console;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Standalone local helper, also usable directly from a mod JAR without the game classpath.
 * Never accept passwords on the command line, via environment variables or via redirected stdin.
 */
public final class PasswordReset {
    private static final SecureRandom RANDOM = new SecureRandom();
    static final String REQUEST = ".qlogin-reset-request";
    static final String RESPONSE = ".qlogin-reset-response";

    private PasswordReset() {}

    public static void main(String[] args) {
        Console terminal = System.console();
        try {
            if (args.length != 2 || terminal == null || !interactive(terminal)) {
                throw new IOException("Run interactively with the QLogin data directory and player name");
            }
            Path directory = Paths.get(args[0]);
            String request = read(directory.resolve(REQUEST));
            validate(request, args[1]);
            char[] password = terminal.readPassword("New password for %s: ", args[1]);
            try {
                char[] repeat = terminal.readPassword("Confirm password: ");
                try {
                    prepare(directory, args[1], request, password, repeat);
                } finally {
                    if (repeat != null) Arrays.fill(repeat, '\0');
                }
            } finally {
                if (password != null) Arrays.fill(password, '\0');
            }
            terminal.printf("Prepared. Repeat qlogin reset %s in the server console to confirm.%n", args[1]);
        } catch (IOException | RuntimeException error) {
            System.err.println("Reset not prepared. Check the private terminal, active request, player and password policy.");
            System.exit(1);
        }
    }

    private static boolean interactive(Console terminal) {
        // Newer JDKs can expose a Console when stdin is redirected.
        try { return (boolean) Console.class.getMethod("isTerminal").invoke(terminal); }
        catch (NoSuchMethodException oldJdk) { return true; }
        catch (ReflectiveOperationException failure) { return false; }
    }

    private static String[] validate(String request, String name) throws IOException {
        String[] fields = request.split(" ", -1);
        if (fields.length != 5 || !fields[0].equals(name) || !name.matches("[A-Za-z0-9_.-]{1,32}")
                || !fields[1].matches("[A-Za-z0-9_-]{43}") || System.currentTimeMillis() >= Long.parseLong(fields[2]))
            throw new IOException("Invalid or expired request");
        return fields;
    }

    static void prepare(Path directory, String name, String request, char[] password, char[] repeat) throws IOException {
        String[] fields = validate(request, name);
        if (password == null || !Arrays.equals(password, repeat) || password.length < Integer.parseInt(fields[3])
                || password.length > Integer.parseInt(fields[4])) throw new IOException("Password policy");
        for (char c : password) {
            if (Character.isWhitespace(c) || Character.isISOControl(c) || c == '§')
                throw new IOException("Unsupported password character");
        }
        String encoded = hash(password);
        if (!request.equals(read(directory.resolve(REQUEST)))) throw new IOException("Request changed");
        validate(request, name);
        write(directory.resolve(RESPONSE), fields[1] + " " + encoded);
    }

    static void write(Path file, String value) throws IOException {
        FileAttribute<?>[] attributes = file.getFileSystem().supportedFileAttributeViews().contains("posix")
                ? new FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))}
                : new FileAttribute<?>[0];
        try (SeekableByteChannel stream = Files.newByteChannel(file, new HashSet<OpenOption>(Arrays.asList(
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)), attributes)) {
            ByteBuffer data = StandardCharsets.US_ASCII.encode(value);
            while (data.hasRemaining()) stream.write(data);
        }
    }

    static String read(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing reset file");
        try (InputStream stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = new byte[512];
            int size = 0;
            for (int n; (n = stream.read(data, size, data.length - size)) > 0;) {
                size += n;
                if (size == data.length) throw new IOException("Oversize reset file");
            }
            return new String(data, 0, size, StandardCharsets.US_ASCII);
        }
    }

    static String hash(char[] password) {
        byte[] salt = new byte[24];
        RANDOM.nextBytes(salt);
        Base64.Encoder enc = Base64.getEncoder();
        return "pbkdf2$600000$" + enc.encodeToString(salt) + "$" + enc.encodeToString(derive(password, salt));
    }

    static byte[] derive(char[] password, byte[] salt) {
        return derive(password, salt, 600_000);
    }

    static byte[] derive(char[] password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 unavailable", e);
        } finally {
            spec.clearPassword();
        }
    }
}
