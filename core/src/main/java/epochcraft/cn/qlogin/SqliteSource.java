package epochcraft.cn.qlogin;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Fixed offline SQLite contracts. Reject unknown schemas rather than guessing which columns
 * describe credentials, secondary identities or mandatory factors. No input becomes SQL.
 */
enum SqliteSource implements MigrationSource {
    OPEN("openlogin-offline", "openlogin.db", "openlogin",
            "name realname password address lastlogin regdate", "$2a$10$"),
    SIMPLE("simpleauth-offline", "simpleauth.db", "players",
            "uuid username password_hash last_login", "$2a$12$"),
    DIRECT("directauth-offline", "directauth.db", "users",
            "username passwordHash isPremium onlineUUID registrationIp offlineUUID playerUUID", null),
    LIBRE("librelogin", "librelogin.db", "librepremium_data",
            "uuid premium_uuid hashed_password salt algo last_nickname joined last_seen secret ip " +
            "last_authentication last_server email", "$2a$10$"),
    NEXT("libreloginnext", "libreloginnext.db", "librepremium_data",
            "uuid premium_uuid hashed_password salt algo last_nickname joined last_seen secret ip " +
            "last_authentication last_server email recovery_codes discord_id discord_flags", "$2a$10$"),
    CORE("authcore", "authcore.db", "users",
            "uuid username password authSecret mode ipAddress passwordEncryption userCreatedMs registeredMs " +
            "registrationAddress recoveryCodes lockUntilMs email nickname deviceFingerprint trustedUntilMs discordId",
            "$2b$12$"),
    LOONG("loongauth", "loongauth.db", "accounts",
            "id uuid name name_key password_hash created_ms last_auth_ms reset_digest reset_expires_ms " +
            "registered_ip last_ip auth_count", null),
    EASY("easyauth", "easyauth.db", "easyauth",
            "id username username_lower uuid last_ip online_account data", "$2a$12$");

    final String label;
    private final String file, table, fields, prefix;

    SqliteSource(String label, String file, String table, String fields, String prefix) {
        this.label = label;
        this.file = file;
        this.table = table;
        this.fields = fields;
        this.prefix = prefix;
    }

    @Override public String file() { return file; }
    @Override public String companion() {
        return this == SIMPLE || this == DIRECT ? file.replace(".db", "-names.csv") : null;
    }
    @Override public Format format() { return Format.SOURCE_SQLITE; }
    @Override public Mapping identity() { return Mapping.EXPLICIT; }
    @Override public boolean supports(String verifier) {
        if (this == DIRECT) return DirectAuthPassword.valid(verifier);
        if (this == LOONG) return ArgonPassword.valid(verifier, ArgonPassword.LOONG);
        if ((this == LIBRE || this == NEXT) && ArgonPassword.valid(verifier, ArgonPassword.LIBRE)) return true;
        if (this == CORE && ArgonPassword.valid(verifier, ArgonPassword.CORE)) return true;
        return verifier != null && verifier.startsWith(prefix) && Accounts.supportedHash(verifier);
    }

    private void schema(Connection src, Statement st) throws SQLException, IOException {
        try (PreparedStatement check = src.prepareStatement("SELECT 1 FROM sqlite_master WHERE name=? "
                + "COLLATE NOCASE AND type='table' AND sql LIKE 'CREATE TABLE %'")) {
            check.setString(1, table);
            try (ResultSet result = check.executeQuery()) {
                if (!result.next()) throw new IOException("Missing source table");
            }
        }
        Set<String> expected = new HashSet<>(Arrays.asList(fields.toLowerCase(Locale.ROOT).split(" ")));
        try (ResultSet info = st.executeQuery("PRAGMA table_xinfo(" + table + ")")) {
            while (info.next()) {
                if (info.getInt("hidden") != 0 || !expected.remove(info.getString("name").toLowerCase(Locale.ROOT)))
                    throw new IOException("Unexpected source column");
            }
        }
        if (!expected.isEmpty()) throw new IOException("Incomplete source schema");
        if (this == LOONG) {
            try (ResultSet app = st.executeQuery("PRAGMA application_id")) {
                if (!app.next() || app.getInt(1) != 0x4c414431) throw new IOException("Expected LoongAuth database");
            }
        }
        if (this == DIRECT || this == LOONG) {
            try (ResultSet version = st.executeQuery("PRAGMA user_version")) {
                if (!version.next() || version.getInt(1) != 2) throw new IOException("Expected source schema 2");
            }
        }
    }

    @Override public void read(Path copy, Sink sink) throws IOException, SQLException {
        OfflineNames map = companion() == null ? null : new OfflineNames(copy.resolveSibling(companion()));
        String url = "jdbc:sqlite:" + copy.toUri().toASCIIString() + "?mode=ro&immutable=1";
        try (Connection src = DriverManager.getConnection(url); Statement st = src.createStatement()) {
            st.execute("PRAGMA query_only=ON");
            st.execute("PRAGMA trusted_schema=OFF");
            st.execute("PRAGMA temp_store=MEMORY");
            schema(src, st);
            try (ResultSet rows = st.executeQuery("SELECT rowid," + projection() + " FROM " + table + " ORDER BY rowid")) {
                while (rows.next()) row(rows, map, sink);
            }
        }
        if (map != null) map.finish();
    }

    // Return only row references, identity, a bounded verifier and flags. Never copy session data.
    private String projection() {
        switch (this) {
            case OPEN:
                return text("name") + "," + text("realname") + "," + text("password");
            case SIMPLE:
                return text("uuid") + "," + text("username") + "," + text("password_hash");
            case DIRECT:
                return text("playerUUID") + "," + text("username") + "," + text("passwordHash")
                        + ",(isPremium IS NOT 0 OR onlineUUID IS NOT NULL)," + text("offlineUUID");
            case LIBRE: case NEXT:
                return text("uuid") + "," + text("last_nickname") + "," + text("hashed_password")
                        + "," + text("salt") + "," + text("algo") + ",(secret IS NOT NULL"
                        + (this == NEXT ? " OR recovery_codes IS NOT NULL" : "") + "),"
                        + "(premium_uuid IS NOT NULL OR email IS NOT NULL"
                        + (this == NEXT ? " OR discord_id IS NOT NULL OR discord_flags IS NOT 0" : "") + ")";
            case LOONG:
                return text("uuid") + "," + text("name") + "," + text("password_hash")
                        + ",(reset_digest IS NOT NULL OR reset_expires_ms IS NOT NULL)," + text("name_key");
            case CORE:
                return text("uuid") + "," + text("username") + "," + text("password")
                        + ",(authSecret IS NOT NULL OR recoveryCodes IS NOT NULL),"
                        + "(mode COLLATE BINARY IS NOT 'offline-mode'"
                        + " OR coalesce(lockUntilMs,0)<>0 OR email IS NOT NULL OR nickname IS NOT NULL"
                        + " OR discordId IS NOT NULL OR deviceFingerprint IS NOT NULL OR coalesce(trustedUntilMs,0)<>0),"
                        + text("passwordEncryption");
            case EASY:
                return EasyAuthRow.projection();
            default: throw new AssertionError();
        }
    }

    private void row(ResultSet row, OfflineNames map, Sink sink) throws SQLException, IOException {
        long ref = row.getLong(1);
        String uuid = row.getString(2), name = row.getString(3), hash = row.getString(4);
        boolean factor = false;
        boolean review = name == null || !name.matches("[a-zA-Z0-9_]{1,16}");
        switch (this) {
            case OPEN:
                review |= name == null || !name.toLowerCase(Locale.ROOT).equals(uuid);
                uuid = review ? null : OfflineNames.id(name);
                break;
            case SIMPLE: case DIRECT:
                String key = name == null ? "" : name.toLowerCase(Locale.ROOT);
                String original = map.take(key);
                String id = original == null ? null : OfflineNames.id(original);
                review |= original == null;
                if (this == SIMPLE) {
                    review |= !key.equals(uuid) && (id == null || !id.equalsIgnoreCase(uuid));
                    review |= name == null || !key.equals(name) && !name.equals(original);
                } else {
                    String offline = row.getString(6);
                    review |= row.getBoolean(5) || !key.equals(name)
                            || uuid != null && !uuid.equalsIgnoreCase(id)
                            || offline != null && !offline.equalsIgnoreCase(id);
                    hash = hash == null ? null : DirectAuthPassword.PREFIX + hash;
                }
                uuid = id;
                name = original;
                break;
            case LIBRE: case NEXT:
                String salt = row.getString(5);
                String algorithm = row.getString(6);
                if ("Argon-2ID".equals(algorithm)) {
                    if (this == LIBRE) hash = ArgonPassword.libre(hash, salt);
                    else if (salt != null || !ArgonPassword.valid(hash, ArgonPassword.LIBRE)) hash = null;
                } else if ("BCrypt-2A".equals(algorithm)) {
                    if (this == LIBRE) {
                        hash = hash != null && hash.matches("10[$][./A-Za-z0-9]{31}")
                                && salt != null && salt.matches("[./A-Za-z0-9]{22}")
                                ? "$2a$10$" + salt + hash.substring(3) : null;
                    } else if (salt != null || hash == null || !hash.startsWith(prefix)) hash = null;
                } else hash = null;
                factor = row.getBoolean(7);
                review |= row.getBoolean(8);
                break;
            case LOONG:
                review |= row.getBoolean(5) || name == null || !name.toLowerCase(Locale.ROOT).equals(row.getString(6));
                break;
            case CORE:
                if (hash == null || !(hash.startsWith(prefix) ? "bcrypt" : "argon2").equals(row.getString(7)))
                    hash = null;
                factor = row.getBoolean(5);
                review |= row.getBoolean(6);
                break;
            case EASY:
                factor = row.getBoolean(5);
                review |= row.getBoolean(6) || name == null || !name.toLowerCase(Locale.ROOT).equals(row.getString(7));
                break;
            default: throw new AssertionError();
        }
        sink.add(ref, uuid, name, hash, factor, review);
    }

    static String text(String field) {
        return "CASE WHEN " + field + " IS NULL THEN NULL WHEN typeof(" + field + ")='text' AND instr("
                + field + ",char(0))=0 AND length(CAST(" + field + " AS BLOB))<=160 THEN "
                + field + " ELSE char(1) END";
    }
}
