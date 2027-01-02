package epochcraft.cn.qlogin;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.*;

import static org.junit.jupiter.api.Assertions.*;

class PasswordResetTest {
    @TempDir Path dir;
    private final UUID id = UUID.randomUUID();
    private final AtomicLong clock = new AtomicLong();
    private final char[] replacement = "Private-Example-Value".toCharArray();
    private final StringBuilder output = new StringBuilder();
    private final Logger logger = Logger.getLogger(Gate.class.getName());
    private final Handler capture = new Handler() {
        @Override public void publish(LogRecord record) {
            output.append(record.getMessage());
            assertNull(record.getThrown());
        }
        @Override public void flush() {}
        @Override public void close() {}
    };
    private Gate gate;
    private Gate.Session session;

    @BeforeEach void start() throws Exception {
        try (Accounts accounts = new Accounts(dir)) {
            accounts.register(id, "Alex", "old-example", "192.0.2.55");
            accounts.register(UUID.randomUUID(), "Other", "other-example", "");
        }
        logger.addHandler(capture);
        gate = new Gate(dir, clock::get);
        session = gate.connect(id, "Alex", "192.0.2.55");
        execute("/login old-example");
        assertFalse(session.locked());
    }

    @AfterEach void stop() throws Exception {
        logger.removeHandler(capture);
        gate.close();
        String log = output.toString();
        for (String privateValue : Arrays.asList(new String(replacement), "old-example", "192.0.2.55",
                "pbkdf2$", "sensitive-dummy", "qlogin.key"))
            assertFalse(log.contains(privateValue), "Sensitive output");
    }

    private String console(String cmd) throws Exception {
        String reply = gate.console(cmd).get(30, TimeUnit.SECONDS);
        output.append(reply);
        return reply;
    }

    private void execute(String cmd) throws Exception {
        assertTrue(session.command(cmd, true));
        console("status");
        session.tick(output::append, output::append);
    }

    private String begin() throws Exception {
        assertTrue(console("reset Alex").startsWith("Pending"));
        String request = PasswordReset.read(dir.resolve(PasswordReset.REQUEST));
        PasswordReset.prepare(dir, "Alex", request, replacement, replacement);
        String staged = PasswordReset.read(dir.resolve(PasswordReset.RESPONSE));
        assertFalse(staged.contains(new String(replacement)));
        assertFalse(output.toString().contains(request.split(" ")[1]));
        return staged;
    }

    @Test void aliasesRejectPasswordsAndInGameRequestsIncludingOperators() throws Exception {
        for (String alias : Arrays.asList("reset", "resetpassword")) {
            assertTrue(console(alias + " Alex sensitive-dummy").contains("without a password"));
            execute("/loginmod " + alias + " Alex sensitive-dummy");
            execute("/qlogin " + alias + " Alex");
            assertFalse(Files.exists(dir.resolve(PasswordReset.REQUEST)));
            assertFalse(session.locked());
        }
        execute("logout");
        execute("l old-example");
        assertFalse(session.locked());
    }

    @Test void deniedAndMalformedAdminRequestsDoNotDiscloseUnexpectedArguments() throws Exception {
        for (String command : new String[]{"unknown sensitive-dummy", "clear2fa sensitive-dummy extra",
                "info sensitive-dummy extra", "resetpassword Alex sensitive-dummy", "reset Alex sensitive-dummy"}) {
            assertFalse(console(command).contains("sensitive-dummy"));
            execute("/qlogin:loginmod " + command);
            assertFalse(output.toString().contains("sensitive-dummy"));
        }
        assertFalse(Files.exists(dir.resolve(PasswordReset.REQUEST)));
        assertFalse(session.locked());
    }

    @Test void onlyTheMatchingAccountCanConsumeOnce() throws Exception {
        String old = begin();
        assertTrue(console("reset Other").startsWith("Reset refused"));
        assertTrue(console("resetpassword Alex").startsWith("Reset password"));
        assertTrue(session.locked());
        assertTrue(Files.notExists(dir.resolve(PasswordReset.RESPONSE)));
        assertTrue(console("reset Alex").startsWith("Pending"));
        PasswordReset.write(dir.resolve(PasswordReset.RESPONSE), old);
        assertTrue(console("reset Alex").startsWith("Reset refused"));
        session = gate.connect(id, "Alex", "192.0.2.55");
        execute("l old-example");
        assertTrue(session.locked());
        execute("l " + new String(replacement));
        assertFalse(session.locked());
    }

    @Test void timeoutRestartAndAccountChangesRevokeRequests() throws Exception {
        begin();
        clock.addAndGet(TimeUnit.MINUTES.toNanos(5));
        assertTrue(console("reset Alex").startsWith("Reset refused"));
        assertFalse(session.locked());
        String response = begin();
        gate.close();
        PasswordReset.write(dir.resolve(PasswordReset.RESPONSE), response);
        gate = new Gate(dir, clock::get);
        assertFalse(Files.exists(dir.resolve(PasswordReset.RESPONSE)));
        session = gate.connect(id, "Alex", "192.0.2.55");
        execute("/login old-example");
        assertFalse(session.locked());
        begin();
        execute("/cpw old-example user-changed");
        assertFalse(Files.exists(dir.resolve(PasswordReset.RESPONSE)));
        assertTrue(console("reset Alex").startsWith("Pending"));
        assertTrue(console("lock Alex").contains("Alex"));
        assertFalse(Files.exists(dir.resolve(PasswordReset.REQUEST)));
    }

    @Test void resetRetainsExistingFactorsAndReloadDiscardsPendingRequests() throws Exception {
        begin();
        console("reload");
        assertFalse(Files.exists(dir.resolve(PasswordReset.RESPONSE)));
        gate.close();
        String secret = Totp.generate();
        try (Accounts accounts = new Accounts(dir)) {
            accounts.setFactor(id, "totp", secret, -1);
        }
        gate = new Gate(dir, clock::get);
        begin();
        assertTrue(console("reset Alex").startsWith("Reset password"));
        session = gate.connect(id, "Alex", "192.0.2.55");
        execute("login " + new String(replacement));
        assertTrue(session.locked());
        assertFalse(output.toString().contains(secret));
        gate.close();
        try (Accounts accounts = new Accounts(dir)) {
            assertEquals(secret, accounts.factor(id, "totp"));
        }
    }

    @Test void leavesUnexpectedDirectoriesAlone() throws Exception {
        gate.close();
        Path unexpected = Files.createDirectory(dir.resolve(PasswordReset.RESPONSE));
        assertThrows(IOException.class, () -> new ResetRequest(dir));
        assertTrue(Files.isDirectory(unexpected));
    }

    @Test void malformedOrMismatchedInputLeavesAccountUntouched() throws Exception {
        console("reset Alex");
        String request = PasswordReset.read(dir.resolve(PasswordReset.REQUEST));
        assertThrows(IOException.class, () -> PasswordReset.prepare(dir, "Other", request, replacement, replacement));
        assertThrows(IOException.class, () -> PasswordReset.prepare(dir, "Alex", request, replacement, new char[0]));
        char[] shortInput = "tiny".toCharArray();
        assertThrows(IOException.class, () -> PasswordReset.prepare(dir, "Alex", request, shortInput, shortInput));
        Files.write(dir.resolve(PasswordReset.RESPONSE), new byte[1024]);
        assertTrue(console("reset Alex").startsWith("Reset refused"));
        assertFalse(session.locked());
        assertFalse(Files.exists(dir.resolve(PasswordReset.RESPONSE)));
    }
}
