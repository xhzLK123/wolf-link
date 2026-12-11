package dev.wolflink.client;

import org.junit.jupiter.api.Test;
import static dev.wolflink.client.ClientEventDetector.Event.*;
import static org.junit.jupiter.api.Assertions.*;

class ClientEventDetectorSpecification {
    private final ClientEventDetector detector = new ClientEventDetector();

    private ClientEventDetector.Observation alive(long now) {
        return detector.observe(true, false, true, true, false, 20, now);
    }

    private ClientEventDetector.Observation spectator(long now) {
        return detector.observe(true, false, true, true, true, 20, now);
    }

    @Test
    void stateChangesWithoutPacketsNeverCreateHurtOrDeath() {
        assertTrue(alive(0).newLife());
        assertEquals(NONE, detector.observe(true, false, true, true, false, 10, 50).event());
        assertEquals(NONE, spectator(100).event());
        assertEquals(NONE, detector.observe(true, false, true, false, true, 0, 150).event());
    }

    @Test
    void damageWaitsForOneTickAndHealthFeedbackIsMerged() {
        alive(0);
        long session = detector.generation();
        detector.damage(session, 10);
        detector.health(session, 18, 20);
        assertEquals(NONE, alive(40).event());
        assertEquals(HURT, alive(60).event());
        assertEquals(NONE, alive(70).event());
    }

    @Test
    void healthPacketAloneCanReportAcceptedDamageButHealingCannot() {
        alive(0);
        long session = detector.generation();
        detector.health(session, 18, 10);
        assertEquals(HURT, alive(60).event());
        detector.health(session, 20, 300);
        assertEquals(NONE, alive(400).event());
    }

    @Test
    void independentDamageAfterMergeWindowProducesAnotherEvent() {
        alive(0);
        long session = detector.generation();
        detector.damage(session, 10);
        assertEquals(HURT, alive(60).event());
        detector.damage(session, 209);
        assertEquals(NONE, alive(260).event());
        detector.damage(session, 310);
        assertEquals(HURT, alive(360).event());
    }

    @Test
    void deathSuppressesHurtRegardlessOfPacketOrdering() {
        for (boolean deathFirst : new boolean[]{false, true}) {
            detector.reset("next scenario");
            alive(0);
            long session = detector.generation();
            if (!deathFirst) detector.damage(session, 10);
            detector.death(session, 20, "列车确认淘汰通知", true);
            if (deathFirst) detector.damage(session, 30);
            assertEquals(DEATH, spectator(50).event());
            assertEquals(NONE, spectator(100).event());
        }
    }

    @Test
    void spectatorChangeBeforeTheExplicitDeathPacketDoesNotLoseEligibility() {
        alive(0);
        long session = detector.generation();
        assertEquals(NONE, spectator(50).event());
        detector.death(session, 60, "列车确认淘汰通知", true);
        assertEquals(DEATH, spectator(100).event());
    }

    @Test
    void stoppingPhaseBeforeExplicitFinishStillAllowsRecentlyEligibleDeath() {
        alive(0);
        long session = detector.generation();
        detector.observe(true, false, false, true, true, 20, 50);
        detector.death(session, 60, "列车确认淘汰通知", true);
        assertEquals(DEATH, detector.observe(true, false, false, true, true, 20, 100).event());
    }

    @Test
    void duplicateDeathIsSuppressedForTheSameLife() {
        alive(0);
        long session = detector.generation();
        detector.death(session, 10, "列车确认淘汰通知", true);
        assertEquals(DEATH, spectator(50).event());
        detector.death(session, 60, "原版死亡通知", true);
        assertEquals(NONE, spectator(100).event());
        assertTrue(detector.diagnostic().contains("重复"));
    }

    @Test
    void mobRiotEscapeNotificationDoesNotCreateDeath() {
        alive(0);
        detector.death(detector.generation(), 10, "列车确认淘汰通知", false);
        assertEquals(NONE, spectator(50).event());
        assertTrue(detector.diagnostic().contains("逃脱"));
    }

    @Test
    void mobRiotZeroHealthAlsoHonorsTheDeathFilter() {
        alive(0);
        detector.health(detector.generation(), 0, 10, false);
        assertEquals(NONE, spectator(50).event());
    }

    @Test
    void revivalCreatesANewGenerationAndAllowsANewConfirmedDeath() {
        alive(0);
        long oldSession = detector.generation();
        detector.death(oldSession, 10, "列车确认淘汰通知", true);
        spectator(50);
        assertTrue(alive(100).newLife());
        assertNotEquals(oldSession, detector.generation());
        detector.death(detector.generation(), 110, "列车确认淘汰通知", true);
        assertEquals(DEATH, spectator(150).event());
    }

    @Test
    void previousConnectionEventsAreIgnoredAfterReset() {
        alive(0);
        long oldSession = detector.generation();
        detector.reset("断线");
        alive(50);
        detector.damage(oldSession, 60);
        detector.death(oldSession, 60, "旧连接死亡", true);
        detector.health(oldSession, 0, 60);
        assertEquals(NONE, alive(150).event());
    }

    @Test
    void explicitFinishCancelsPendingDeathAndGraceImmediately() {
        alive(0);
        detector.death(detector.generation(), 10, "列车确认淘汰通知", true);
        detector.roundFinished();
        var afterEnd = spectator(50);
        assertEquals(NONE, afterEnd.event());
        assertFalse(afterEnd.outputScope());
        assertFalse(alive(100).outputScope());
    }

    @Test
    void explicitStartClearsOldLifeAndRequiresFreshBaseline() {
        alive(0);
        detector.damage(detector.generation(), 10);
        detector.roundStarted();
        var baseline = alive(100);
        assertTrue(baseline.newLife());
        assertEquals(NONE, baseline.event());
        assertTrue(baseline.outputScope());
    }

    @Test
    void finishedRoundRejectsLateDeathWithoutReopening() {
        alive(0);
        detector.roundFinished();
        detector.death(detector.generation(), 10, "晚到死亡通知", true);
        assertFalse(spectator(50).outputScope());
        assertTrue(detector.diagnostic().contains("对局已结束"));
    }

    @Test
    void pauseAndLostWorldDropPendingEvents() {
        for (boolean paused : new boolean[]{false, true}) {
            detector.reset("new scenario");
            alive(0);
            detector.damage(detector.generation(), 10);
            var suspended = detector.observe(paused, paused, true, true, false, 20, 50);
            assertFalse(suspended.outputScope());
            assertEquals(NONE, suspended.event());
            assertTrue(alive(100).newLife());
            assertEquals(NONE, alive(150).event());
        }
    }

    @Test
    void staleEventAndStaleEligibilityDoNotCreateOutput() {
        alive(0);
        detector.damage(detector.generation(), 10);
        assertEquals(NONE, alive(1011).event());
        assertTrue(detector.diagnostic().contains("过期"));
        detector.reset("new scenario");
        alive(0);
        spectator(50);
        detector.death(detector.generation(), 1001, "晚到死亡", true);
        assertEquals(NONE, spectator(1050).event());
    }

    @Test
    void deathGraceLastsAtMostFiveSecondsWithoutRepeating() {
        alive(0);
        detector.death(detector.generation(), 10, "列车确认淘汰通知", true);
        assertEquals(DEATH, spectator(50).event());
        assertTrue(spectator(5009).outputScope());
        assertFalse(spectator(5010).outputScope());
        assertEquals(NONE, spectator(5050).event());
    }

    @Test
    void joiningAsSpectatorNeverCreatesEligibilityOrDeath() {
        spectator(0);
        detector.death(detector.generation(), 10, "列车确认淘汰通知", true);
        assertEquals(NONE, spectator(50).event());
        assertFalse(spectator(100).outputScope());
    }

    @Test
    void zeroHealthPacketIsADeathSignalInsteadOfHurt() {
        alive(0);
        detector.health(detector.generation(), 0, 10);
        assertEquals(DEATH, spectator(50).event());
    }

    @Test
    void invalidHealthPacketsCannotGenerateEffects() {
        alive(0);
        for (float value : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -1}) {
            detector.health(detector.generation(), value, 10);
            assertEquals(NONE, alive(100).event());
        }
    }

    @Test
    void eventOutcomeReportsExecutionAndRejectionSeparately() {
        detector.outcome("列车确认淘汰通知", false, "App 未就绪");
        assertTrue(detector.diagnostic().contains("App 未就绪"));
        detector.outcome("原版伤害通知", true, "");
        assertTrue(detector.diagnostic().contains("已执行"));
    }
}
