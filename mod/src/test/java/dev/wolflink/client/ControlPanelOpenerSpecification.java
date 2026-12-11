package dev.wolflink.client;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ControlPanelOpenerSpecification {
    @Test
    void commandRequestNeverOpensThePanelInline() {
        AtomicInteger openings = new AtomicInteger();
        ControlPanelOpener opener = new ControlPanelOpener(openings::incrementAndGet);
        opener.request();
        assertEquals(0, openings.get());
        opener.tick(true, true);
        assertEquals(1, openings.get());
    }

    @Test
    void panelOpensAfterChatClosesAndIsNotOverwrittenByChatCleanup() {
        List<String> screens = new ArrayList<>();
        ControlPanelOpener opener = new ControlPanelOpener(() -> screens.add("control-panel"));
        screens.add("chat");
        opener.request();
        opener.tick(true, false);
        assertEquals(List.of("chat"), screens);
        screens.add("chat-closed");
        opener.tick(true, true);
        assertEquals(List.of("chat", "chat-closed", "control-panel"), screens);
    }

    @Test
    void repeatedRequestsCoalesceAndDoNotReopenOnFollowingTicks() {
        AtomicInteger openings = new AtomicInteger();
        ControlPanelOpener opener = new ControlPanelOpener(openings::incrementAndGet);
        opener.request();
        opener.request();
        opener.tick(true, true);
        opener.tick(true, true);
        opener.tick(true, true);
        assertEquals(1, openings.get());
    }

    @Test
    void anotherOpenScreenIsNotReplacedByThePendingPanel() {
        AtomicInteger openings = new AtomicInteger();
        ControlPanelOpener opener = new ControlPanelOpener(openings::incrementAndGet);
        opener.request();
        for (int tick = 0; tick < 10; tick++) opener.tick(true, false);
        assertEquals(0, openings.get());
        opener.tick(true, true);
        assertEquals(1, openings.get());
    }

    @Test
    void leavingTheWorldCancelsTheRequestInsteadOfOpeningAfterReconnect() {
        AtomicInteger openings = new AtomicInteger();
        ControlPanelOpener opener = new ControlPanelOpener(openings::incrementAndGet);
        opener.request();
        opener.tick(false, true);
        opener.tick(true, true);
        assertEquals(0, openings.get());
    }

    @Test
    void explicitCancellationPreventsOpeningAndAllowsAFreshRequest() {
        AtomicInteger openings = new AtomicInteger();
        ControlPanelOpener opener = new ControlPanelOpener(openings::incrementAndGet);
        opener.request();
        opener.cancel();
        opener.tick(true, true);
        assertEquals(0, openings.get());
        opener.request();
        opener.tick(true, true);
        assertEquals(1, openings.get());
    }

    @Test
    void aScreenCreationFailureDoesNotRetryEveryTick() {
        AtomicInteger attempts = new AtomicInteger();
        ControlPanelOpener opener = new ControlPanelOpener(() -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("screen initialization failed");
        });
        opener.request();
        assertThrows(IllegalStateException.class, () -> opener.tick(true, true));
        opener.tick(true, true);
        assertEquals(1, attempts.get());
    }
}
