package epochcraft.cn.qlogin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.Timer;
import java.util.TimerTask;
import java.util.logging.Logger;

/** One console-approved request per server. The active binding never survives a process restart. */
final class ResetRequest implements AutoCloseable {
    enum Result { PREPARED, WAITING, REJECTED, CHANGED }
    private static final long TTL = TimeUnit.MINUTES.toMillis(5);
    private final Path request;
    private final Path response;
    private UUID owner;
    private String token;
    private long deadline;
    private Timer expiry;
    private String prompt;

    ResetRequest(Path dir) throws IOException {
        request = dir.resolve(PasswordReset.REQUEST);
        response = dir.resolve(PasswordReset.RESPONSE);
        removeFiles();
    }

    private void removeFiles() throws IOException {
        removeRegular(request);
        removeRegular(response);
    }

    private static void removeRegular(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid reset file");
        Files.deleteIfExists(file);
    }

    synchronized Result handle(Accounts db, Settings config, UUID target, String name, long now)
            throws IOException, SQLException {
        if (owner != null && now - deadline >= 0) {
            close();
            return Result.REJECTED;
        }
        if (owner == null) {
            removeFiles();
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            prompt = name + " " + token + " " + (System.currentTimeMillis() + TTL)
                    + " " + config.password_min_length + " " + config.password_max_length;
            PasswordReset.write(request, prompt);
            owner = target;
            deadline = now + TimeUnit.MILLISECONDS.toNanos(TTL);
            expiry = new Timer("QLogin reset expiry", true);
            final Timer current = expiry;
            expiry.schedule(new TimerTask() {
                @Override public void run() {
                    synchronized (ResetRequest.this) {
                        if (expiry == current) ResetRequest.this.close();
                    }
                }
            }, TTL);
            return Result.PREPARED;
        }
        if (!owner.equals(target) || !prompt.startsWith(name + " ")) return Result.REJECTED;
        if (Files.notExists(response, LinkOption.NOFOLLOW_LINKS)) return Result.WAITING;
        try {
            String answer = PasswordReset.read(response);
            if (!prompt.equals(PasswordReset.read(request)) || !answer.startsWith(token + " ")
                    || !prompt.endsWith(" " + config.password_min_length + " " + config.password_max_length))
                return Result.REJECTED;
            String hash = answer.substring(token.length() + 1);
            if (!hash.startsWith("pbkdf2$") || !Accounts.supportedHash(hash)) return Result.REJECTED;
            removeFiles();
            db.replaceHash(target, hash);
            return Result.CHANGED;
        } finally {
            close();
        }
    }

    synchronized void revoke(UUID target) {
        if (target.equals(owner)) close();
    }

    @Override public synchronized void close() {
        if (expiry != null) expiry.cancel();
        expiry = null;
        owner = null;
        token = null;
        prompt = null;
        try { removeFiles(); }
        catch (IOException failed) {
            Logger.getLogger(ResetRequest.class.getName()).warning("Remove stale QLogin reset files before retrying.");
        }
    }
}
