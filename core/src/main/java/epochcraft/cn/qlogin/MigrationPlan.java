package epochcraft.cn.qlogin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** One read of one source. Discard the rows when the command ends. */
final class MigrationPlan implements MigrationSource.Sink {
    private static final int MAX_ROWS = 250_000;
    private static final int MAX_DETAILS = 12;
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_.-]{1,32}");
    private final List<Row> rows = new ArrayList<>();
    private final Map<UUID, Row> ids = new HashMap<>();
    private final Map<String, Row> names = new HashMap<>();
    private final MigrationSource adapter;
    private int eligible, rejected;

    private enum Reason {
        UUID_CONFLICT("uuidConflict"), NAME_CONFLICT("nameConflict"), CASE("caseDifference"),
        DUPLICATE("duplicate"), HASH("unknownHash"), TOTP("old2FA"), REVIEW("manual");
        final String label;
        Reason(String label) { this.label = label; }
    }

    private static final class Row {
        final long reference;
        final EnumSet<Reason> issues = EnumSet.noneOf(Reason.class);
        UUID id;
        String name, hash;
        boolean existing;
        Row sameId, sameName;

        Row(long reference) { this.reference = reference; }

        void duplicate(Row other) {
            if (other == null) return;
            other.issues.add(Reason.DUPLICATE);
            issues.add(Reason.DUPLICATE);
            if (name != null && other.name != null && name.equalsIgnoreCase(other.name) && !name.equals(other.name)) {
                other.issues.add(Reason.CASE);
                issues.add(Reason.CASE);
            }
        }

        void compare(String storedId, String storedName) {
            boolean sameId = id != null && id.toString().equalsIgnoreCase(storedId);
            boolean sameName = name != null && name.equalsIgnoreCase(storedName);
            if (sameId && !sameName) issues.add(Reason.UUID_CONFLICT);
            if (sameName && !sameId) issues.add(Reason.NAME_CONFLICT);
            if (sameName && !name.equals(storedName)) issues.add(Reason.CASE);
            if (sameId && sameName && name.equals(storedName)) existing = true;
        }
    }

    MigrationPlan(MigrationSource adapter) { this.adapter = adapter; }

    @Override public void add(long ref, String rawId, String name, String hash,
                              boolean protectedAccount, boolean review) throws IOException {
        if (rows.size() >= MAX_ROWS) throw new IOException("Split the import into smaller files");
        Row row = new Row(ref);
        rows.add(row);
        if (protectedAccount) row.issues.add(Reason.TOTP);
        if (!adapter.supports(hash)) row.issues.add(Reason.HASH);
        else row.hash = hash;
        if (review) row.issues.add(Reason.REVIEW);
        if (name != null && NAME.matcher(name).matches()) {
            row.name = name;
            row.sameName = names.put(name.toLowerCase(Locale.ROOT), row);
            row.duplicate(row.sameName);
        } else row.issues.add(Reason.REVIEW);
        if ((rawId == null || rawId.isEmpty()) && row.name != null
                && adapter.identity() == MigrationSource.Mapping.OFFLINE_IF_MISSING) {
            row.id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        } else if (rawId != null && rawId.length() == 36) {
            try {
                UUID id = UUID.fromString(rawId);
                if (id.toString().equalsIgnoreCase(rawId) && !id.equals(new UUID(0, 0))) row.id = id;
            } catch (IllegalArgumentException invalid) { /* Mark the record for manual review below. */ }
        }
        if (row.id == null) row.issues.add(Reason.REVIEW);
        else {
            row.sameId = ids.put(row.id, row);
            row.duplicate(row.sameId);
        }
    }

    /** Scan the destination once, even when an older installation has no name index. */
    void compare(Connection db, String column) throws SQLException {
        try (Statement st = db.createStatement();
             ResultSet rs = st.executeQuery("SELECT uuid," + column + " FROM players")) {
            while (rs.next()) {
                String stored = rs.getString(1);
                String name = rs.getString(2);
                Row byName = name == null ? null : names.get(name.toLowerCase(Locale.ROOT));
                Row byId;
                try { byId = ids.get(UUID.fromString(stored)); }
                catch (IllegalArgumentException | NullPointerException invalid) {
                    throw new SQLException("Invalid destination identity");
                }
                for (Row row = byId; row != null; row = row.sameId) row.compare(stored, name);
                for (Row row = byName; row != null; row = row.sameName) row.compare(stored, name);
            }
        }
        eligible = rejected = 0;
        for (Row row : rows) {
            if (!row.issues.isEmpty()) rejected++;
            else if (!row.existing) eligible++;
        }
    }

    boolean ready() { return rejected == 0 && eligible > 0; }

    String report() {
        int[] counts = new int[Reason.values().length];
        int shown = 0;
        StringBuilder details = new StringBuilder();
        for (Row row : rows) {
            if (row.issues.isEmpty()) continue;
            boolean show = shown < MAX_DETAILS;
            if (show) {
                details.append(adapter.format() == MigrationSource.Format.QLOGIN_CSV ? " line" : " rowid")
                        .append(row.reference).append('=');
                shown++;
            }
            for (Reason issue : row.issues) {
                counts[issue.ordinal()]++;
                if (show) details.append(issue.label).append(',');
            }
            if (show) details.setLength(details.length() - 1);
        }
        StringBuilder out = new StringBuilder("eligible=").append(eligible)
                .append(" existing=").append(rows.size() - eligible - rejected)
                .append(" rejected=").append(rejected).append(" resetRequired=").append(counts[Reason.HASH.ordinal()]);
        for (Reason issue : Reason.values())
            out.append(' ').append(issue.label).append('=').append(counts[issue.ordinal()]);
        if (rejected > shown) details.append(" omitted=").append(rejected - shown);
        return out.append(details).toString();
    }

    /** Also bind the actual decoded rows and per-row disposition, not just totals. */
    byte[] fingerprint(MessageDigest digest) {
        if (!ready()) throw new IllegalStateException();
        for (Row row : rows) {
            digest.update((row.reference + "|" + row.id + "|" + row.name + "|" + row.hash + "|"
                    + row.existing + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return digest.digest();
    }

    void insert(Accounts accounts) throws SQLException {
        if (!ready()) throw new IllegalStateException();
        for (Row row : rows) if (!row.existing) accounts.insert(row.id, row.name, row.hash, "");
    }
}
