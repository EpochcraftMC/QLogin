package epochcraft.cn.qlogin;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.IllegalFormatException;
import java.util.Locale;
import java.util.Map;

final class Settings {
    @SerializedName("config-version") int configVersion = 1;
    transient boolean legacyConfig;
    int login_timeout_seconds = 60;
    int max_login_attempts = 5;
    int ban_duration_seconds = 300;
    boolean kick_on_timeout = true;
    int password_min_length = 8;
    int password_max_length = 64;
    String language = "en_us";
    boolean show_title = true;
    boolean show_action_bar = true;
    boolean show_countdown_bar = true;
    int reminder_seconds = 10;
    boolean premium_auto_login = false;
    boolean floodgate_auto_login = false;
    boolean require_verified_identity = false;
    int reconnect_grace_minutes = 0;
    boolean reconnect_trusted_direct = false;
    boolean totp_enrollment = true;
    boolean email_enabled = false;
    String smtp_host = "";
    int smtp_port = 465;
    String smtp_security = "TLS";
    String smtp_from = "";
    String smtp_username = "";
    String smtp_password_env = "QLOGIN_SMTP_PASSWORD";
    int email_code_seconds = 300;
    int email_cooldown_seconds = 60;
    private transient Map<String, String> messages;
    private transient Map<String, String> fallback;

    private static final Type STRINGS = new TypeToken<Map<String, String>>() {}.getType();
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    static Settings read(Path dir) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve("loginmod.json");
        Path guide = dir.resolve("CONFIG-1.2.2.md");
        if (!Files.exists(guide)) {
            try (InputStream in = Settings.class.getResourceAsStream("/qlogin/CONFIG.md")) {
                if (in != null) Files.copy(in, guide);
            }
        }
        byte[] defaults = JSON.toJson(new Settings()).getBytes(StandardCharsets.UTF_8);
        Path reference = dir.resolve("loginmod.defaults-1.2.2.json");
        if (!Files.exists(reference)) Files.write(reference, defaults, StandardOpenOption.CREATE_NEW);
        if (!Files.exists(file)) {
            Files.write(file, defaults, StandardOpenOption.CREATE_NEW);
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject raw = JSON.fromJson(reader, JsonObject.class);
            if (raw == null) throw new IOException("Missing QLogin configuration");
            if (raw.has("config-version") && !"1".equals(raw.get("config-version").toString()))
                throw new IOException("Unsupported QLogin configuration version");
            if (raw.has("reconnect_grace_minutes") && !raw.get("reconnect_grace_minutes").toString().matches("[0-5]"))
                throw new IOException("Expected an integer grace period between 0 and 5 minutes");
            if (raw.has("reconnect_trusted_direct") && !raw.get("reconnect_trusted_direct").toString().matches("true|false"))
                throw new IOException("Expected a boolean trusted direct connection setting");
            Settings s = JSON.fromJson(raw, Settings.class);
            s.legacyConfig = !raw.has("config-version");
            if (s.password_min_length < 1 || s.password_max_length < s.password_min_length ||
                    s.password_max_length > 256 || s.login_timeout_seconds < 0 || s.max_login_attempts < 0 ||
                    s.ban_duration_seconds < 0 || s.reminder_seconds < 0 || s.language == null ||
                    !s.language.matches("[a-zA-Z0-9_-]{1,32}") || s.email_cooldown_seconds < 1 ||
                    s.email_code_seconds < 30 || s.email_code_seconds > 1800 ||
                    (s.email_enabled && !Smtp.valid(s))) {
                throw new IOException("Invalid QLogin settings");
            }
            Path lang = Files.createDirectories(dir.resolve("lang"));
            s.fallback = bundled("en_us", lang);
            Map<String, String> chinese = bundled("zh_cn", lang);
            s.messages = new HashMap<>(s.fallback);
            if (s.language.equals("zh_cn")) s.messages.putAll(chinese);
            Path overrides = lang.resolve(s.language + ".json");
            if (Files.exists(overrides)) {
                try (Reader translation = Files.newBufferedReader(overrides, StandardCharsets.UTF_8)) {
                    Map<String, String> data = JSON.fromJson(translation, STRINGS);
                    if (data == null || data.containsValue(null)) throw new IOException("Invalid language file");
                    for (Map.Entry<String, String> entry : data.entrySet()) {
                        // Only allow text, simple string/integer substitutions and escaped percent signs.
                        String value = entry.getValue();
                        if (value.length() > 2048 || value.replaceAll("%(?:%|[sd]|[1-9]\\$[sd])", "").contains("%"))
                            throw new IOException("Invalid message format for " + entry.getKey());
                    }
                    s.messages.putAll(data);
                }
            }
            return s;
        } catch (JsonParseException e) {
            throw new IOException("Cannot read QLogin settings or translations", e);
        }
    }

    private static Map<String, String> bundled(String locale, Path lang) throws IOException {
        try (InputStream in = Settings.class.getResourceAsStream("/qlogin/" + locale + ".json")) {
            if (in == null) throw new IOException("Missing QLogin translation for " + locale);
            Map<String, String> values = JSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), STRINGS);
            Path file = lang.resolve(locale + ".json");
            if (!Files.exists(file)) {
                Files.write(file, JSON.toJson(values).getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
            }
            return values;
        }
    }

    String text(String key, Object... args) {
        try {
            return String.format(Locale.ROOT, messages.getOrDefault(key, key), args);
        } catch (IllegalFormatException invalidOverride) {
            return String.format(Locale.ROOT, fallback.getOrDefault(key, key), args);
        }
    }

    boolean valid(String password) {
        return password.length() >= password_min_length && password.length() <= password_max_length;
    }
}
