package top.chenray.qlogin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

final class Settings {
    int login_timeout_seconds = 60;
    int max_login_attempts = 5;
    int ban_duration_seconds = 300;
    boolean kick_on_timeout = true;
    int password_min_length = 4;
    int password_max_length = 32;
    String language = "zh_cn";
    private transient Map<?,?> messages;

    static Settings read(Path dir) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve("loginmod.json");
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        if (!Files.exists(file)) {
            Files.write(file,gson.toJson(new Settings()).getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
        }
        Settings s;
        try (Reader r = Files.newBufferedReader(file,StandardCharsets.UTF_8)) {
            s = gson.fromJson(r, Settings.class);
        }
        if (s == null || s.password_min_length < 1 || s.password_max_length < s.password_min_length ||
                s.login_timeout_seconds < 0 || s.max_login_attempts < 0 || s.ban_duration_seconds < 0)
            throw new IOException("Invalid QLogin settings");
        String locale = "en_us".equals(s.language) ? "en_us" : "zh_cn";
        try (InputStream in = Settings.class.getResourceAsStream("/assets/qlogin/lang/" + locale + ".json")) {
            if (in == null) throw new IOException("Missing QLogin translation");
            s.messages = gson.fromJson(new InputStreamReader(in,StandardCharsets.UTF_8),Map.class);
        }
        return s;
    }

    String text(String key,Object... args) {
        Object value = messages.get(key);
        return String.format(Locale.ROOT, value instanceof String ? (String)value : key,args);
    }

    boolean valid(String p) {
        return p.length() >= password_min_length && p.length() <= password_max_length;
    }
}
