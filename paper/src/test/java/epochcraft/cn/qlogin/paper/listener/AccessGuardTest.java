package epochcraft.cn.qlogin.paper.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class AccessGuardTest {
    private final Player player = new VehicleGuardTest.Rider().player;
    private final AtomicInteger calls = new AtomicInteger();
    private final AccessGuard guard = new AccessGuard(null, p -> true, (p, raw) -> {
        calls.incrementAndGet();
        return raw.startsWith("/account") || raw.startsWith("/l ");
    });

    @Test void consumedCommandIsRedactedAndNotRedispatchedIfLockChanges() {
        for (String raw : Arrays.asList("/l example", "/account email private", "/other:login example")) {
            PlayerCommandPreprocessEvent event = new PlayerCommandPreprocessEvent(player, raw, Collections.emptySet());
            guard.check(event, !raw.startsWith("/account"), true);
            assertTrue(event.isCancelled());
            assertEquals("/qlogin:blocked", event.getMessage());
            event.setCancelled(false);
            event.setMessage("/help");
            guard.check(event, false, false);
            assertTrue(event.isCancelled());
            assertEquals("/qlogin:blocked", event.getMessage());
        }
        assertEquals(3, calls.get());
    }

    @Test void preCancelledCommandsNeverExecuteAndNormalCommandsPassThrough() {
        PlayerCommandPreprocessEvent denied = new PlayerCommandPreprocessEvent(player, "/LOGIN example", Collections.emptySet());
        denied.setCancelled(true);
        guard.check(denied, false, true);
        guard.check(denied, false, false);
        assertTrue(denied.isCancelled());
        assertEquals("/qlogin:blocked", denied.getMessage());
        assertEquals(0, calls.get());
        PlayerCommandPreprocessEvent normal = new PlayerCommandPreprocessEvent(player, "/help", Collections.emptySet());
        guard.check(normal, false, true);
        guard.check(normal, false, false);
        assertFalse(normal.isCancelled());
        assertEquals("/help", normal.getMessage());
        assertEquals(1, calls.get());
    }

    @Test void laterAuditListenersSeeNoPrivateArgumentsForCancelledOrRewrittenCommands() {
        for (String raw : Arrays.asList("/qlogin:loginmod reset Alex dummy-value", "/QLoGiN:account password dummy-value",
                "/qlogin resetpassword Alex dummy-value", "/account email bind dummy-value", "/l dummy-value")) {
            PlayerCommandPreprocessEvent event = new PlayerCommandPreprocessEvent(player, raw, Collections.emptySet());
            event.setCancelled(true);
            guard.check(event, false, true);
            assertEquals("/qlogin:blocked", event.getMessage());
            event.setCancelled(false);
            event.setMessage(raw);
            guard.check(event, false, false);
            assertTrue(event.isCancelled());
            assertEquals("/qlogin:blocked", event.getMessage());
        }
        assertEquals(0, calls.get());
        PlayerCommandPreprocessEvent changed = new PlayerCommandPreprocessEvent(player, "/help", Collections.emptySet());
        guard.check(changed, false, true);
        changed.setMessage("/qlogin:account password dummy-value");
        guard.check(changed, false, false);
        assertTrue(changed.isCancelled());
        assertEquals("/qlogin:blocked", changed.getMessage());
        assertEquals(1, calls.get());
    }

    @Test void finalCompletionFilterRemovesNamesAndSecretsAddedByOtherListeners() {
        AccessGuard active = new AccessGuard(null, p -> false, (p, raw) -> false,
                (p, raw) -> Collections.singletonList("status"));
        TabCompleteEvent tab = new TabCompleteEvent(player, "/account ", new ArrayList<>(Arrays.asList("status")));
        active.check(tab, false, true);
        tab.setCompletions(Arrays.asList("status", "Alex", "fixture@example.org", "private-marker"));
        active.check(tab, false, false);
        assertFalse(tab.isCancelled());
        assertEquals(Collections.singletonList("status"), tab.getCompletions());
    }

    @Test void lockedCompletionsAreEmptyEvenAfterAnInterveningProvider() {
        TabCompleteEvent tab = new TabCompleteEvent(player, "/account ", new ArrayList<>(Arrays.asList("private")));
        guard.check(tab, true, true);
        tab.setCancelled(false);
        tab.setCompletions(Arrays.asList("changed"));
        guard.check(tab, true, false);
        assertTrue(tab.isCancelled());
        assertTrue(tab.getCompletions().isEmpty());
    }
}
