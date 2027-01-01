package epochcraft.cn.qlogin;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Small SMTP submission client. Requires authenticated TLS, with no cleartext fallback. */
final class Smtp {
    private static final Pattern ADDRESS = Pattern.compile(
            "[a-zA-Z0-9_+.-]{1,64}@[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+");

    static boolean address(String address) {
        return address != null && address.length() <= 254 && ADDRESS.matcher(address).matches();
    }

    static boolean valid(Settings cfg) {
        return cfg.smtp_host != null && cfg.smtp_host.matches("[A-Za-z0-9.-]{1,253}") &&
                cfg.smtp_port > 0 && cfg.smtp_port < 65536 && address(cfg.smtp_from) &&
                cfg.smtp_username != null && !cfg.smtp_username.isEmpty() &&
                cfg.smtp_password_env != null && cfg.smtp_password_env.matches("[a-zA-Z_][a-zA-Z0-9_]{0,127}") &&
                ("TLS".equals(cfg.smtp_security) || "STARTTLS".equals(cfg.smtp_security));
    }

    private final BufferedReader in;
    private final OutputStream out;

    private Smtp(Socket socket) throws IOException {
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        out = socket.getOutputStream();
    }

    private static String b64(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private String request(String command, int expected) throws IOException {
        if (command != null) {
            out.write((command + "\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }
        StringBuilder reply = new StringBuilder();
        for (int line = 0; line < 64; line++) {
            String response = in.readLine();
            if (response == null || response.length() < 3 || response.length() > 4096 ||
                    !response.startsWith(Integer.toString(expected))) {
                throw new IOException("SMTP rejected a request");
            }
            reply.append(response).append('\n');
            if (response.length() == 3 || response.charAt(3) == ' ') return reply.toString().toUpperCase(Locale.ROOT);
            if (response.charAt(3) != '-') throw new IOException("Invalid SMTP response");
        }
        throw new IOException("SMTP response exceeded line limit");
    }

    static void send(Settings cfg, String recipient, String body) throws IOException {
        if (!valid(cfg) || !address(recipient)) throw new IOException("Invalid mail configuration");
        String password = System.getenv(cfg.smtp_password_env);
        if (password == null || password.isEmpty()) throw new IOException("SMTP password is missing");
        try (Socket plain = new Socket()) {
            plain.connect(new InetSocketAddress(cfg.smtp_host, cfg.smtp_port), 8000);
            plain.setSoTimeout(8000);
            boolean upgrade = cfg.smtp_security.equals("STARTTLS");
            if (upgrade) {
                Smtp initial = new Smtp(plain);
                initial.request(null, 220);
                if (!initial.request("EHLO localhost", 250).contains("STARTTLS")) throw new IOException("TLS required");
                initial.request("STARTTLS", 220);
            }
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            try (SSLSocket tls = (SSLSocket) factory.createSocket(plain, cfg.smtp_host, cfg.smtp_port, true)) {
                tls.setSoTimeout(8000);
                SSLParameters options = tls.getSSLParameters();
                options.setEndpointIdentificationAlgorithm("HTTPS");
                tls.setSSLParameters(options);
                tls.startHandshake();
                Smtp smtp = new Smtp(tls);
                if (!upgrade) smtp.request(null, 220);
                String features = smtp.request("EHLO localhost", 250);
                if (features.contains("PLAIN")) {
                    smtp.request("AUTH PLAIN " + b64("\0" + cfg.smtp_username + "\0" + password), 235);
                } else {
                    smtp.request("AUTH LOGIN", 334);
                    smtp.request(b64(cfg.smtp_username), 334);
                    smtp.request(b64(password), 235);
                }
                smtp.request("MAIL FROM:<" + cfg.smtp_from + ">", 250);
                smtp.request("RCPT TO:<" + recipient + ">", 250);
                smtp.request("DATA", 354);
                String encoded = Base64.getMimeEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8));
                smtp.request("From: QLogin <" + cfg.smtp_from + ">\r\nTo: <" + recipient + ">\r\n" +
                        "Subject: QLogin verification code\r\nMIME-Version: 1.0\r\n" +
                        "Content-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n" +
                        encoded + "\r\n.", 250);
                try { smtp.request("QUIT", 221); } catch (IOException ignored) { /* already accepted */ }
            }
        }
    }
}
