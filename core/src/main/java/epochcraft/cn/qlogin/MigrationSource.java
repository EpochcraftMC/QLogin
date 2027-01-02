package epochcraft.cn.qlogin;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Trusted, offline format adapters. No class names, SQL, identifiers or filenames from command input. */
interface MigrationSource {
    enum Mapping { EXPLICIT, OFFLINE_IF_MISSING }
    enum Format { AUTHME_SQLITE, QLOGIN_CSV, SOURCE_SQLITE }
    Format format();
    Mapping identity();
    String file();
    default String companion() { return null; }
    boolean supports(String verifier);
    void read(Path copy, Sink sink) throws IOException, SQLException;

    interface Sink {
        /** Reference is a physical CSV line number or a SQLite rowid. Never send data fields to a report. */
        void add(long reference, String uuid, String name, String verifier,
                 boolean secondFactor, boolean review) throws IOException;
    }

    static MigrationSource select(String source) throws IOException {
        switch (source) {
            case "csv": return new Csv();
            case "mixauth-export": return new Csv(Export.MIXAUTH);
            case "beaconauth-export": return new Csv(Export.BEACON);
            case "authme": return new AuthMe(Mapping.EXPLICIT);
            case "authme-offline": return new AuthMe(Mapping.OFFLINE_IF_MISSING);
            default:
                for (SqliteSource adapter : SqliteSource.values()) if (adapter.label.equals(source)) return adapter;
                throw new IOException("Unsupported migration source");
        }
    }

    enum Export { GENERIC, MIXAUTH, BEACON }

    final class Csv implements MigrationSource {
        private static final int LINE_LIMIT = 512;
        private final Export export;
        Csv() { this(Export.GENERIC); }
        Csv(Export export) { this.export = export; }
        @Override public Format format() { return Format.QLOGIN_CSV; }
        @Override public Mapping identity() { return Mapping.EXPLICIT; }
        @Override public String file() {
            if (export == Export.MIXAUTH) return "mixauth.csv";
            return export == Export.BEACON ? "beaconauth.csv" : "accounts.csv";
        }
        @Override public boolean supports(String hash) {
            if (export == Export.MIXAUTH) return hash != null && hash.startsWith("$2a$12$") && Accounts.supportedHash(hash);
            if (export == Export.BEACON) return ArgonPassword.valid(hash, ArgonPassword.LOONG);
            return Accounts.supportedHash(hash);
        }

        private String header() {
            if (export == Export.MIXAUTH)
                return "\"uuid\",\"username\",\"login_mode\",\"blocked\",\"aliased\",\"password_hash\"";
            return export == Export.BEACON ? "uuid,username,login_key,password_hash" : "uuid,username,password_hash";
        }

        private void record(Sink sink, int line, String value) throws IOException {
            // Only the last BeaconAuth field is quoted and may include commas (PHC parameters).
            String[] fields = value.split(",", export == Export.BEACON ? 4 : -1);
            if (export == Export.GENERIC && fields.length == 3) {
                sink.add(line, fields[0], fields[1], fields[2], false, false);
            } else if (export == Export.MIXAUTH && fields.length == 6) {
                // H2 CSVWRITE quotes TEXT. These fields cannot legally contain commas or escapes.
                for (int i = 0; i < fields.length; i++) {
                    String item = fields[i];
                    if (item.length() < 2 || item.charAt(0) != '"' || item.charAt(item.length()-1) != '"') {
                        sink.add(line, null, null, null, false, true);
                        return;
                    }
                    fields[i] = item.substring(1, item.length()-1);
                }
                boolean review = !"OFFLINE".equals(fields[2]) || !"0".equals(fields[3]) || !"0".equals(fields[4]);
                offline(sink, line, fields, review);
            } else if (export == Export.BEACON && fields.length == 4) {
                String encoded = fields[3];
                boolean quoted = encoded.length() >= 2 && encoded.charAt(0) == '"'
                        && encoded.charAt(encoded.length() - 1) == '"';
                fields[3] = quoted ? encoded.substring(1, encoded.length() - 1) : null;
                offline(sink, line, fields, !quoted || !fields[1].toLowerCase(Locale.ROOT).equals(fields[2]));
            } else sink.add(line, null, null, null, false, true);
        }

        private static void offline(Sink sink, int line, String[] fields, boolean review) throws IOException {
            review |= !fields[1].matches("[A-Za-z0-9_]{1,16}") || !OfflineNames.id(fields[1]).equalsIgnoreCase(fields[0]);
            sink.add(line, fields[0], fields[1], fields[fields.length - 1], false, review);
        }

        @Override public void read(Path file, Sink sink) throws IOException {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(
                    Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), StandardCharsets.UTF_8.newDecoder()))) {
                StringBuilder row = new StringBuilder();
                int line = 1;
                for (;;) {
                    int ch = in.read();
                    if (ch != '\n' && ch >= 0) {
                        // Continue counting physical lines without retaining an unbounded value.
                        if (row.length() <= LINE_LIMIT) row.append((char) ch);
                        continue;
                    }
                    int n = row.length();
                    if (ch == '\n' && n > 0 && row.charAt(n - 1) == '\r') row.setLength(n - 1);
                    if (line == 1) {
                        if (!row.toString().equals(header()))
                            throw new IOException("Invalid CSV header");
                    } else if (row.length() != 0) {
                        if (n > LINE_LIMIT) sink.add(line, null, null, null, false, true);
                        else record(sink, line, row.toString());
                    }
                    if (ch < 0) break;
                    line++;
                    row.setLength(0);
                }
            }
        }
    }

    final class AuthMe implements MigrationSource {
        private final Mapping mapping;
        AuthMe(Mapping mapping) { this.mapping = mapping; }
        @Override public Format format() { return Format.AUTHME_SQLITE; }
        @Override public Mapping identity() { return mapping; }
        @Override public String file() { return "authme.db"; }
        @Override public boolean supports(String hash) {
            return hash != null && (hash.startsWith("$SHA$") || hash.startsWith("$2"))
                    && Accounts.supportedHash(hash);
        }

        // Return a control character for invalid types, embedded NULs and oversized input.
        // Do not materialize unrelated columns, IP history, email or factor seeds in the JVM.
        private static String bounded(String column, int limit) {
            return "CASE WHEN " + column + " IS NULL THEN NULL WHEN typeof(" + column + ")='text' AND "
                    + "instr(" + column + ",char(0))=0 AND length(" + column + ")<=" + limit
                    + " THEN " + column + " ELSE char(1) END";
        }

        @Override public void read(Path copy, Sink sink) throws IOException, SQLException {
            String url = "jdbc:sqlite:" + copy.toUri().toASCIIString() + "?mode=ro&immutable=1";
            try (Connection src = DriverManager.getConnection(url); Statement st = src.createStatement()) {
                st.execute("PRAGMA query_only=ON");
                st.execute("PRAGMA trusted_schema=OFF");
                st.execute("PRAGMA temp_store=MEMORY");
                try (ResultSet rs = st.executeQuery("SELECT 1 FROM sqlite_master WHERE name='authme' "
                        + "COLLATE NOCASE AND type='table' AND sql LIKE 'CREATE TABLE %'")) {
                    if (!rs.next()) throw new IOException("Expected AuthMe table");
                }
                Set<String> columns = new HashSet<>();
                try (ResultSet info = st.executeQuery("PRAGMA table_xinfo(authme)")) {
                    while (info.next()) {
                        if (info.getInt("hidden") != 0) throw new IOException("Unsupported AuthMe column");
                        columns.add(info.getString("name").toLowerCase(Locale.ROOT));
                    }
                }
                if (!columns.contains("username") || !columns.contains("password") || columns.contains("rowid"))
                    throw new IOException("Unsupported AuthMe schema");
                StringBuilder factor = new StringBuilder("0");
                for (String field : new String[]{"totp", "totpkey", "totp_key", "totpsecret", "totp_secret",
                        "totp_secret_key", "twofactor", "two_factor", "2fa", "mfa"}) {
                    if (columns.remove(field)) factor.append(" OR coalesce(length(CAST(\"")
                            .append(field).append("\" AS BLOB)),0)>0");
                }
                StringBuilder mapped = new StringBuilder("0");
                for (String field : new String[]{"premiumuuid", "premium_uuid", "onlineuuid", "online_uuid",
                        "floodgateuuid", "floodgate_uuid", "xuid"}) {
                    if (columns.remove(field)) mapped.append(" OR coalesce(length(CAST(\"")
                            .append(field).append("\" AS BLOB)),0)>0");
                }
                for (String key : columns) {
                    if (key.matches(".*(totp|otp|factor|2fa|mfa|otpkey|authenticator).*"))
                        throw new IOException("Unrecognized second factor column");
                }
                String sql = "SELECT rowid," + bounded("username", 32) + ","
                        + (columns.contains("realname") ? bounded("realname", 32) : "NULL") + ","
                        + (columns.contains("uuid") ? bounded("uuid", 36) : "NULL") + ","
                        + bounded("password", 160) + ",(" + factor + "),(" + mapped + ") FROM authme ORDER BY rowid";
                try (ResultSet rs = st.executeQuery(sql)) {
                    while (rs.next()) {
                        String username = rs.getString(2);
                        String real = rs.getString(3);
                        String name = real == null || real.isEmpty() ? username : real;
                        boolean ambiguous = username == null || !username.equalsIgnoreCase(name) || rs.getBoolean(7);
                        sink.add(rs.getLong(1), rs.getString(4), name, rs.getString(5), rs.getBoolean(6), ambiguous);
                    }
                }
            }
        }
    }
}
