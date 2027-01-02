package epochcraft.cn.qlogin;

import java.io.IOException;
import javax.net.ssl.SSLHandshakeException;

/** Only the ephemeral loopback SMTP fixture is eligible to receive a message. */
public final class Delivery {
    public static void main(String[] args) throws Exception {
        Settings settings = new Settings();
        String scenario = args[0];
        settings.smtp_host = scenario.equals("mismatch") ? "127.0.0.1" : "localhost";
        settings.smtp_port = Integer.parseInt(args[1]);
        settings.smtp_username = "fixture";
        settings.smtp_from = "noreply@example.invalid";
        settings.smtp_security = args[2];
        settings.smtp_password_env = "QLOGIN_SYNTHETIC_MAIL";
        try {
            Smtp.send(settings, "player@example.invalid", "QLogin 临时测试 · sign-in");
            if (!scenario.equals("plain") && !scenario.equals("login"))
                throw new AssertionError("Required TLS check was skipped");
        } catch (SSLHandshakeException failure) {
            if (!scenario.equals("mismatch")) throw failure;
        } catch (IOException failure) {
            if (!scenario.equals("no-upgrade") || !"TLS required".equals(failure.getMessage())) throw failure;
        }
    }
}
