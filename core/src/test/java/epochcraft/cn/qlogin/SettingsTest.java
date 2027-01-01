package epochcraft.cn.qlogin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {
    @TempDir Path directory;

    private Settings load(String json) throws IOException {
        Files.write(directory.resolve("loginmod.json"), json.getBytes(StandardCharsets.UTF_8));
        return Settings.read(directory);
    }

    @Test
    void createsEnglishSettingsAndHonorsAnExistingTranslation() throws Exception {
        Settings defaults = Settings.read(directory);
        assertEquals("en_us", defaults.language);
        assertEquals("Permission denied", defaults.text("command.denied"));
        assertTrue(Files.isRegularFile(directory.resolve("loginmod.json")));
        Settings translated = load("{\"language\":\"zh_cn\"}");
        assertEquals("权限不足", translated.text("command.denied"));
        assertTrue(translated.text("admin.status", 2, 3).contains("2"));
        assertEquals("Permission denied", load("{\"language\":\"unknown\"}").text("command.denied"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{", "{\"password_min_length\":0}", "{\"password_max_length\":3}",
            "{\"login_timeout_seconds\":-1}", "{\"max_login_attempts\":-1}", "{\"ban_duration_seconds\":-1}"})
    void rejectsInvalidSettings(String json) {
        assertThrows(IOException.class, () -> load(json));
    }
}
