package dev.wolflink.client;

import org.junit.jupiter.api.Test;

import static dev.wolflink.client.ClientEventDetector.Event.DEATH;
import static dev.wolflink.client.ClientEventDetector.Event.HURT;
import static dev.wolflink.client.ClientEventDetector.Event.NONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientEventDetectorSpecification {
    private final ClientEventDetector detector = new ClientEventDetector();

    private ClientEventDetector.Observation playing(float health, int hurtTime, long now) {
        return detector.observe(true, false, true, false, health, hurtTime, now);
    }

    private ClientEventDetector.Observation spectator(long now) {
        return detector.observe(true, false, true, true, 20, 0, now);
    }

    @Test
    void firstPlayableObservationOnlyEstablishesALifeBaseline() {
        var baseline = playing(19, 8, 0);
        assertEquals(NONE, baseline.event());
        assertTrue(baseline.inRound());
        assertTrue(baseline.outputScope());
        assertTrue(baseline.newLife());
        assertFalse(playing(19, 7, 50).newLife());
    }

    @Test
    void healthDropAndDelayedAnimationAreMergedWithoutTriggeringOnDecay() {
        playing(20, 0, 0);
        assertEquals(HURT, playing(19, 0, 50).event());
        assertEquals(NONE, playing(19, 10, 100).event());
        assertEquals(NONE, playing(19, 8, 150).event());
        assertEquals(NONE, playing(19, 0, 200).event());
        assertEquals(HURT, playing(18, 10, 300).event());
    }

    @Test
    void delayedHealthUpdateIsAlsoMergedWithTheOriginalAnimation() {
        playing(20, 0, 0);
        assertEquals(HURT, playing(20, 10, 50).event());
        assertEquals(NONE, playing(18, 9, 100).event());
        assertEquals(NONE, playing(18, 8, 150).event());
    }

    @Test
    void separateAnimationAfterMergeWindowIsANewHit() {
        playing(20, 0, 0);
        assertEquals(HURT, playing(20, 10, 50).event());
        assertEquals(NONE, playing(20, 0, 200).event());
        assertEquals(HURT, playing(20, 10, 250).event());
    }

    @Test
    void healingAndRepeatedStableStateCannotProduceHurt() {
        playing(18, 0, 0);
        assertEquals(NONE, playing(20, 0, 50).event());
        assertEquals(NONE, playing(20, 0, 100).event());
        assertEquals(NONE, playing(19.999f, 0, 150).event());
    }

    @Test
    void spectatorTransitionProducesOneDeathEvenWhenHealthIsRestored() {
        playing(20, 0, 0);
        var death = spectator(50);
        assertEquals(DEATH, death.event());
        assertTrue(death.outputScope());
        assertFalse(death.inRound());
        assertEquals(NONE, spectator(100).event());
        assertEquals(NONE, spectator(150).event());
    }

    @Test
    void fatalHealthDropHasPriorityOverHurtInTheSameSample() {
        playing(20, 0, 0);
        assertEquals(DEATH, detector.observe(true, false, false, false, 0, 10, 50).event());
        assertEquals(NONE, detector.observe(true, false, false, false, 0, 9, 100).event());
    }

    @Test
    void zeroHealthIsTreatedAsDeathEvenBeforeTheAliveFlagChanges() {
        playing(20, 0, 0);
        assertEquals(DEATH, playing(0, 10, 50).event());
    }

    @Test
    void joiningAsSpectatorNeverCreatesADeath() {
        assertEquals(NONE, spectator(0).event());
        assertFalse(spectator(50).outputScope());
        assertTrue(playing(20, 0, 100).newLife());
    }

    @Test
    void deathScopeExpiresAfterFiveSecondsWithoutRepeatingTheDeath() {
        playing(20, 0, 0);
        spectator(50);
        for (long now = 150; now < 5050; now += 100) {
            var sample = spectator(now);
            assertEquals(NONE, sample.event());
            assertTrue(sample.outputScope());
        }
        assertFalse(spectator(5050).outputScope());
        assertEquals(NONE, spectator(5100).event());
    }

    @Test
    void revivalStartsANewLifeWithoutSyntheticHurtAndAllowsAnotherDeath() {
        playing(20, 0, 0);
        spectator(10);
        var revived = playing(19, 10, 20);
        assertTrue(revived.newLife());
        assertEquals(NONE, revived.event());
        assertEquals(DEATH, spectator(30).event());
    }

    @Test
    void disconnectDropsEveryPreviousLifeAndPendingDeathScope() {
        playing(20, 0, 0);
        spectator(10);
        var disconnected = detector.observe(false, false, false, false, 0, 0, 20);
        assertEquals(NONE, disconnected.event());
        assertFalse(disconnected.outputScope());
        assertEquals(NONE, spectator(30).event());
        assertFalse(spectator(40).outputScope());
        assertTrue(playing(20, 0, 50).newLife());
    }

    @Test
    void pauseResetsTheBaselineAndCannotReplayADeathAfterResume() {
        playing(20, 0, 0);
        var paused = detector.observe(true, true, false, true, 0, 10, 50);
        assertEquals(NONE, paused.event());
        assertFalse(paused.outputScope());
        assertEquals(NONE, spectator(100).event());
        assertTrue(playing(20, 0, 150).newLife());
    }

    @Test
    void invalidHealthAndAnimationInputsFailClosed() {
        for (float health : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -1}) {
            playing(20, 0, 0);
            var invalid = playing(health, 0, 50);
            assertEquals(NONE, invalid.event());
            assertFalse(invalid.outputScope());
            assertTrue(playing(20, 0, 100).newLife());
            detector.reset();
        }
        assertFalse(playing(20, -1, 150).outputScope());
    }

    @Test
    void staleSamplesCannotReplayDamageAccumulatedDuringAStall() {
        playing(20, 0, 0);
        var stale = playing(15, 10, 1501);
        assertEquals(NONE, stale.event());
        assertFalse(stale.outputScope());
        assertTrue(playing(15, 9, 1550).newLife());
    }

    @Test
    void backwardsClockResetsWithoutGeneratingDamage() {
        playing(20, 0, 500);
        var backwards = playing(10, 10, 400);
        assertEquals(NONE, backwards.event());
        assertFalse(backwards.outputScope());
        assertTrue(playing(10, 9, 450).newLife());
    }
}
