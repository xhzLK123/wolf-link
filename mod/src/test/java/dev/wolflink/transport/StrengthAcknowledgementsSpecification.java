package dev.wolflink.transport;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StrengthAcknowledgementsSpecification {
    @Test
    void acceptsOnlySentStrengthsAndDiscardsOldAllowanceAfterNewestTargetAcknowledges() {
        StrengthAcknowledgements window = new StrengthAcknowledgements();
        window.sent(10, 8, 0);
        assertTrue(window.accept(new AppProtocol.Strength(10, 8, 30, 30)));
        window.sent(5, 3, 10);
        assertTrue(window.accept(new AppProtocol.Strength(10, 8, 30, 30)));
        assertFalse(window.accept(new AppProtocol.Strength(11, 8, 30, 30)));
        assertTrue(window.accept(new AppProtocol.Strength(5, 3, 30, 30)));
        assertFalse(window.accept(new AppProtocol.Strength(10, 8, 30, 30)));
        window.sent(0, 0, 20);
        assertTrue(window.accept(new AppProtocol.Strength(5, 3, 30, 30)));
        assertTrue(window.accept(new AppProtocol.Strength(0, 0, 30, 30)));
        assertFalse(window.accept(new AppProtocol.Strength(1, 0, 30, 30)));
    }

    @Test
    void neitherRepeatedSendsNewTargetsNorStaleFeedbackCanPostponeTheFirstDeadline() {
        StrengthAcknowledgements window = new StrengthAcknowledgements();
        window.sent(10, 0, 0);
        long halfway = StrengthAcknowledgements.TIMEOUT_NANOS / 2;
        window.sent(10, 0, halfway);
        assertTrue(window.accept(new AppProtocol.Strength(0, 0, 30, 30)));
        window.sent(5, 0, halfway + 1);
        assertTrue(window.accept(new AppProtocol.Strength(10, 0, 30, 30)));
        assertFalse(window.expired(StrengthAcknowledgements.TIMEOUT_NANOS - 1));
        assertTrue(window.expired(StrengthAcknowledgements.TIMEOUT_NANOS));
        assertTrue(window.accept(new AppProtocol.Strength(5, 0, 30, 30)));
        assertFalse(window.expired(StrengthAcknowledgements.TIMEOUT_NANOS + 1));
    }

    @Test
    void oldOutstandingStrengthNeverOverridesCurrentAppOrSoftwareCaps() {
        StrengthAcknowledgements window = new StrengthAcknowledgements();
        window.sent(100, 0, 0);
        assertFalse(window.accept(new AppProtocol.Strength(101, 0, 200, 200)));
        window.sent(10, 0, 1);
        assertFalse(window.accept(new AppProtocol.Strength(50, 0, 20, 20)));
        assertTrue(window.accept(new AppProtocol.Strength(10, 0, 20, 20)));
        assertThrows(IllegalArgumentException.class, () -> window.sent(101, 0, 2));
    }
}
