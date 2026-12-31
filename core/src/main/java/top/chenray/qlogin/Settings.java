package top.chenray.qlogin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Map;

final class Settings {
    int login_timeout_seconds = 60;
    int max_login_attempts = 5;
    int ban_duration_seconds = 300;
    boolean kick_on_timeout = true;
    int password_min_length = 4;
    int password_max_length = 32;
    String language = "en_us";
    private transient Map<String, String> messages;

    static Settings read(Path dir) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve("loginmod.json");
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        if (!Files.exists(file)) {
            Files.write(file, gson.toJson(new Settings()).getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE_NEW);
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Settings s = gson.fromJson(reader, Settings.class);
            if (s == null || s.password_min_length < 1 || s.password_max_length < s.password_min_length ||
                    s.login_timeout_seconds < 0 || s.max_login_attempts < 0 || s.ban_duration_seconds < 0) {
                throw new IOException("Invalid QLogin settings");
            }
            String locale = "zh_cn".equals(s.language) ? "zh_cn" : "en_us";
            try (InputStream in = Settings.class.getResourceAsStream("/qlogin/" + locale + ".json")) {
                if (in == null) throw new IOException("Missing QLogin translation for " + locale);
                s.messages = gson.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, String>>() {}.getType());
            }
            return s;
        } catch (JsonParseException e) {
            throw new IOException("Cannot read QLogin settings or translations", e);
        }
    }

    String text(String key, Object... args) {
        return String.format(Locale.ROOT, messages.getOrDefault(key, key), args);
    }

    boolean valid(String password) {
        return password.length() >= password_min_length && password.length() <= password_max_length;
    }
}
