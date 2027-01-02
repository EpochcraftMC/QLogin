package epochcraft.cn.qlogin.paper.listener;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TimeoutTest {
    enum Reason { TIMED_OUT, DISCONNECTED, KICKED, ERRONEOUS_STATE }
    static class Event {
        private final Object value;
        Event(Object value) { this.value = value; }
        public Object getReason() { return value; }
    }

    @Test void onlyTheServerEnumQualifies() {
        for (Reason reason : Reason.values()) {
            assertEquals(reason == Reason.TIMED_OUT, PlayerListener.timedOut(new Event(reason)));
        }
        assertFalse(PlayerListener.timedOut(new Event(null)));
        assertFalse(PlayerListener.timedOut(new Event("TIMED_OUT")));
        assertFalse(PlayerListener.timedOut(new Object()));
    }
}
