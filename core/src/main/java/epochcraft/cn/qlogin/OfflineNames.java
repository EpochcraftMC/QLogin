package epochcraft.cn.qlogin;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Independent, case-preserving backend export for sources which only store a lowercase login key. */
final class OfflineNames {
    private final Map<String, String> names = new HashMap<>();

    OfflineNames(Path file) throws IOException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), StandardCharsets.UTF_8.newDecoder()))) {
            if (!"uuid,username".equals(line(in))) throw new IOException("Expected identity map");
            for (String text; (text = line(in)) != null;) {
                if (names.size() >= 250_000 || !text.matches("[0-9a-fA-F-]{36},[A-Za-z0-9_]{1,16}"))
                    throw new IOException("Invalid identity row");
                String name = text.substring(37);
                if (!id(name).equalsIgnoreCase(text.substring(0, 36)) ||
                        names.put(name.toLowerCase(Locale.ROOT), name) != null)
                    throw new IOException("Ambiguous offline identity");
            }
        }
    }

    static String id(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)).toString();
    }

    String take(String key) { return names.remove(key); }

    void finish() throws IOException {
        if (!names.isEmpty()) throw new IOException("Unused identity rows");
    }

    private static String line(BufferedReader in) throws IOException {
        StringBuilder text = new StringBuilder();
        for (;;) {
            int c = in.read();
            if (c == -1) return text.length() == 0 ? null : text.toString();
            if (c == '\n') return text.toString();
            if (c == '\r') {
                if (in.read() != '\n') throw new IOException("Invalid line ending");
                return text.toString();
            }
            if (text.length() >= 64) throw new IOException("Identity row too long");
            text.append((char) c);
        }
    }
}
