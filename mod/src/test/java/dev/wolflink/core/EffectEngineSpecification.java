package dev.wolflink.core;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EffectEngineSpecification {
    private static final EffectEngine.Settings DEFAULTS =
            new EffectEngine.Settings(10, 5, 8, 400, 1000, 600, true, false);
    private static final Frame ZERO = new Frame(0, 0);

    private FakeClock clock;
    private FakeOutput output;
    private EffectEngine engine;

    @BeforeEach
    void setUp() {
        clock = new FakeClock();
        output = new FakeOutput();
        engine = new EffectEngine(output, DEFAULTS, clock);
    }

    @Test
    void startsDisabledAndDisarmedEvenWithAConnectionAndActiveHeartbeat() {
        output.connected = true;
        engine.heartbeat(true);

        assertFalse(engine.enabled());
        assertFalse(engine.armed());
        assertEquals("idle", engine.effect());
        assertFalse(engine.trigger("hurt"));
        assertFalse(engine.trigger("death"));
        engine.step();
        assertTrue(output.frames.isEmpty(), "A new engine must not emit an output command");
    }

    @Test
    void armingRequiresEnableActiveHeartbeatAndConnectedOutput() {
        output.connected = true;
        engine.heartbeat(true);
        assertFalse(engine.arm(), "Connection and heartbeat cannot replace explicit enable");

        engine.enable(true);
        engine.heartbeat(false);
        assertFalse(engine.arm(), "An inactive game cannot be armed");

        engine.heartbeat(true);
        output.connected = false;
        assertFalse(engine.arm(), "An active game cannot replace a connection");

        output.connected = true;
        assertTrue(engine.arm());
        assertEquals(ZERO, output.last(), "Arming must first send zero");
        assertEquals(0L, output.nonzeroFrames());
    }

    @Test
    void enableAndConnectionWithoutHeartbeatCannotArm() {
        output.connected = true;
        engine.enable(true);

        assertFalse(engine.arm());
        assertFalse(engine.armed());
        assertEquals(0L, output.nonzeroFrames());
    }

    @Test
    void staleHeartbeatCannotArm() {
        output.connected = true;
        engine.enable(true);
        engine.heartbeat(true);
        clock.advance(1501);

        assertFalse(engine.arm());
        assertFalse(engine.armed());
        assertEquals(0L, output.nonzeroFrames());
    }

    @Test
    void zeroLimitIsValidButPreventsArming() {
        engine.configure(new EffectEngine.Settings(0, 0, 0, 100, 100, 100, true, false));
        output.connected = true;
        engine.enable(true);
        engine.heartbeat(true);

        assertFalse(engine.arm());
        assertEquals(0L, output.nonzeroFrames());
    }

    @Test
    void armedEngineRemainsSilentUntilAnEvent() {
        armEngine();

        runFor(1000, true);

        assertTrue(engine.armed());
        assertEquals("idle", engine.effect());
        assertEquals(ZERO, output.last());
        assertEquals(0L, output.nonzeroFrames());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "jump", "HURT", "death "})
    void unknownEventsCannotStartAnEffect(String event) {
        armEngine();

        assertFalse(engine.trigger(event));
        engine.step();

        assertEquals("idle", engine.effect());
        assertEquals(0L, output.nonzeroFrames());
    }

    @Test
    void deathOverridesHurtAndIgnoredHurtDoesNotExtendCooldownOrDeath() {
        startEffect("hurt");
        assertEquals(new Frame(5, 0), output.last());
        runFor(100, true);

        assertTrue(engine.trigger("death"), "Death must bypass the hurt cooldown");
        engine.step();
        assertEquals("death", engine.effect());
        assertEquals(new Frame(8, 0), output.last());

        runFor(500, true);
        assertFalse(engine.trigger("hurt"), "Death has priority even when hurt cooldown has elapsed");
        assertEquals("death", engine.effect());
        assertEquals(new Frame(8, 0), output.last());

        runFor(500, true);
        assertEquals("idle", engine.effect(), "Ignored hurt must not extend the death deadline");
        assertEquals(ZERO, output.last());
        assertTrue(engine.trigger("hurt"), "Ignored hurt must not consume a new cooldown");
        engine.step();
        assertEquals(new Frame(5, 0), output.last());
    }

    @Test
    void hurtCooldownRejectsBeforeBoundaryAndAcceptsAtBoundary() {
        startEffect("hurt");
        runFor(599, true);

        assertFalse(engine.trigger("hurt"));
        assertEquals(ZERO, output.last(), "The first hurt effect has already ended");
        runFor(1, true);

        assertTrue(engine.trigger("hurt"), "A rejected event must not restart the cooldown");
        engine.step();
        assertEquals(new Frame(5, 0), output.last());
    }

    @ParameterizedTest
    @CsvSource({"hurt, 400, 5", "death, 1000, 8"})
    void effectEndsAtItsDeadlineAndDoesNotResume(String event, int duration, int strength) {
        startEffect(event);
        runFor(duration - 1L, true);
        assertEquals(new Frame(strength, 0), output.last());

        runFor(1, true);
        assertEquals(ZERO, output.last());
        assertEquals("idle", engine.effect());
        assertTrue(engine.armed(), "Normal effect completion must not require another arm");

        long nonzero = output.nonzeroFrames();
        runFor(300, true);
        assertEquals(nonzero, output.nonzeroFrames());
        assertEquals(ZERO, output.last());
    }

    @ParameterizedTest
    @CsvSource({"true, false, 5, 0", "false, true, 0, 5", "true, true, 5, 5"})
    void effectsOnlyUseEnabledChannels(boolean channelA, boolean channelB, int expectedA, int expectedB) {
        engine.configure(new EffectEngine.Settings(10, 5, 8, 400, 1000, 600, channelA, channelB));
        startEffect("hurt");

        assertEquals(new Frame(expectedA, expectedB), output.last());
    }

    @Test
    void zeroStrengthEffectNeverEmitsNonzeroOutput() {
        engine.configure(new EffectEngine.Settings(10, 0, 0, 400, 1000, 600, true, true));
        startEffect("death");
        runFor(1200, true);

        assertTrue(engine.armed());
        assertEquals("idle", engine.effect());
        assertEquals(ZERO, output.last());
        assertEquals(0L, output.nonzeroFrames());
    }

    @Test
    void heartbeatExpiresAfter1500MillisWithSchedulerStillRunning() {
        engine.configure(new EffectEngine.Settings(10, 5, 8, 400, 5000, 600, true, false));
        startEffect("death");

        runFor(1500, false);
        assertTrue(engine.armed(), "A heartbeat exactly 1500ms old is still valid");
        assertEquals(new Frame(8, 0), output.last());

        runFor(1, false);
        assertFalse(engine.armed());
        assertEquals("idle", engine.effect());
        assertEquals(ZERO, output.last());

        long nonzero = output.nonzeroFrames();
        engine.heartbeat(true);
        assertFalse(engine.trigger("death"));
        runFor(300, true);
        assertFalse(engine.armed(), "A new heartbeat must not automatically re-arm output");
        assertEquals(nonzero, output.nonzeroFrames());
    }

    @Test
    void inactiveHeartbeatStopsImmediatelyAndActiveHeartbeatDoesNotRearm() {
        startEffect("death");

        engine.heartbeat(false);
        assertFalse(engine.armed(), "Leaving the active game must stop without waiting for a step");
        assertEquals("idle", engine.effect());
        assertEquals(ZERO, output.last());

        long nonzero = output.nonzeroFrames();
        engine.heartbeat(true);
        runFor(300, true);
        assertFalse(engine.trigger("hurt"));
        assertEquals(nonzero, output.nonzeroFrames());
    }

    @ParameterizedTest
    @ValueSource(longs = {501, 2000})
    void schedulerPauseDisarmsEvenWithAFreshHeartbeat(long pauseMillis) {
        startEffect("death");

        // Deliberately skip scheduler steps; normal runFor() advances at most 100ms.
        clock.advance(pauseMillis);
        engine.heartbeat(true);
        engine.step();

        assertFalse(engine.armed());
        assertEquals("idle", engine.effect());
        assertEquals(ZERO, output.last());
        long nonzero = output.nonzeroFrames();
        runFor(300, true);
        assertFalse(engine.trigger("death"));
        assertEquals(nonzero, output.nonzeroFrames());
    }

    @Test
    void schedulerGapExactly500MillisDoesNotDisarm() {
        startEffect("death");
        clock.advance(500);
        engine.heartbeat(true);
        engine.step();

        assertTrue(engine.armed());
        assertEquals(new Frame(8, 0), output.last());
    }

    @Test
    void manualArmAfterSchedulerTimeoutStartsANewSchedulingBaseline() {
        startEffect("death");
        clock.advance(501);
        engine.heartbeat(true);
        engine.step();
        assertFalse(engine.armed());
        assertEquals(ZERO, output.last());

        clock.advance(1000);
        engine.heartbeat(true);
        assertTrue(engine.arm());
        assertEquals(ZERO, output.last());
        assertTrue(engine.trigger("hurt"));
        engine.step();

        assertTrue(engine.armed(), "Manual arm must replace the old scheduler timestamp");
        assertEquals(new Frame(5, 0), output.last());
    }

    @Test
    void connectionLossStopsAndReconnectRequiresManualArmAndNewEvent() {
        startEffect("death");
        output.connected = false;
        engine.step();
        assertFalse(engine.armed());
        assertEquals(ZERO, output.last());

        long nonzero = output.nonzeroFrames();
        output.connected = true;
        engine.heartbeat(true);
        runFor(200, true);
        assertFalse(engine.trigger("death"));
        assertEquals(nonzero, output.nonzeroFrames());
        assertEquals(ZERO, output.last());

        assertTrue(engine.arm());
        engine.step();
        assertEquals(nonzero, output.nonzeroFrames(), "Re-arming cannot resume the old effect");
        assertTrue(engine.trigger("hurt"));
        engine.step();
        assertEquals(new Frame(5, 0), output.last());
    }

    @Test
    void configuringStopsAndNewSettingsOnlyTakeEffectAfterManualArm() {
        startEffect("death");
        engine.configure(new EffectEngine.Settings(6, 2, 3, 200, 500, 300, false, true));

        assertTrue(engine.enabled());
        assertFalse(engine.armed());
        assertEquals("idle", engine.effect());
        assertEquals(ZERO, output.last());
        long nonzero = output.nonzeroFrames();
        assertFalse(engine.trigger("death"));
        runFor(300, true);
        assertEquals(nonzero, output.nonzeroFrames());

        assertTrue(engine.arm());
        assertTrue(engine.trigger("hurt"));
        engine.step();
        assertEquals(new Frame(0, 2), output.last());
    }

    @Test
    void disablingStopsAndReenablingDoesNotAutomaticallyArm() {
        startEffect("death");
        engine.enable(false);

        assertFalse(engine.enabled());
        assertFalse(engine.armed());
        assertEquals(ZERO, output.last());
        assertFalse(engine.arm());

        long nonzero = output.nonzeroFrames();
        engine.enable(true);
        runFor(300, true);
        assertTrue(engine.enabled());
        assertFalse(engine.armed());
        assertFalse(engine.trigger("hurt"));
        assertEquals(nonzero, output.nonzeroFrames());
    }

    @Test
    void explicitStopCannotBeUndoneByEventsHeartbeatsOrSchedulerSteps() {
        startEffect("death");
        engine.disarm("manual stop");

        assertFalse(engine.armed());
        assertEquals("idle", engine.effect());
        assertEquals("manual stop", engine.reason());
        assertEquals(ZERO, output.last());
        long nonzero = output.nonzeroFrames();

        for (int attempt = 0; attempt < 20; attempt++) {
            assertFalse(engine.trigger("hurt"));
            assertFalse(engine.trigger("death"));
            runFor(100, true);
        }
        assertFalse(engine.armed());
        assertEquals(nonzero, output.nonzeroFrames());
        assertEquals(ZERO, output.last());
    }

    @Test
    void armingAgainClearsTheCurrentEffectUntilANewEventArrives() {
        startEffect("death");
        runFor(100, true);

        assertTrue(engine.arm());
        assertEquals("idle", engine.effect());
        assertEquals(ZERO, output.last());
        long nonzero = output.nonzeroFrames();
        runFor(300, true);
        assertTrue(engine.armed());
        assertEquals(nonzero, output.nonzeroFrames(), "An old death effect must not resume after arm");

        assertTrue(engine.trigger("hurt"));
        engine.step();
        assertEquals(new Frame(5, 0), output.last());
    }

    @ParameterizedTest(name = "rejects {0}")
    @MethodSource("invalidSettings")
    void rejectsInvalidSettings(String description, int limit, int hurt, int death, int hurtMillis,
                               int deathMillis, int cooldownMillis, boolean channelA, boolean channelB) {
        assertThrows(IllegalArgumentException.class,
                () -> new EffectEngine.Settings(limit, hurt, death, hurtMillis, deathMillis,
                        cooldownMillis, channelA, channelB), description);
    }

    static Stream<Arguments> invalidSettings() {
        return Stream.of(
                Arguments.of("negative limit", -1, 0, 0, 400, 1000, 600, true, false),
                Arguments.of("limit above 100", 101, 5, 8, 400, 1000, 600, true, false),
                Arguments.of("negative hurt strength", 10, -1, 8, 400, 1000, 600, true, false),
                Arguments.of("hurt above limit", 10, 11, 8, 400, 1000, 600, true, false),
                Arguments.of("negative death strength", 10, 5, -1, 400, 1000, 600, true, false),
                Arguments.of("death above limit", 10, 5, 11, 400, 1000, 600, true, false),
                Arguments.of("hurt shorter than 100ms", 10, 5, 8, 99, 1000, 600, true, false),
                Arguments.of("hurt longer than 5000ms", 10, 5, 8, 5001, 1000, 600, true, false),
                Arguments.of("death shorter than 100ms", 10, 5, 8, 400, 99, 600, true, false),
                Arguments.of("death longer than 5000ms", 10, 5, 8, 400, 5001, 600, true, false),
                Arguments.of("cooldown shorter than 100ms", 10, 5, 8, 400, 1000, 99, true, false),
                Arguments.of("cooldown longer than 10000ms", 10, 5, 8, 400, 1000, 10001, true, false),
                Arguments.of("no enabled channel", 10, 5, 8, 400, 1000, 600, false, false));
    }

    @ParameterizedTest
    @CsvSource({"0, 0, 0, 100, 100, 100, true, false",
            "100, 100, 100, 5000, 5000, 10000, true, true",
            "10, 0, 10, 100, 5000, 10000, false, true"})
    void acceptsInclusiveSettingsBoundaries(int limit, int hurt, int death, int hurtMillis,
                                           int deathMillis, int cooldownMillis,
                                           boolean channelA, boolean channelB) {
        assertDoesNotThrow(() -> new EffectEngine.Settings(limit, hurt, death, hurtMillis,
                deathMillis, cooldownMillis, channelA, channelB));
    }

    private void armEngine() {
        output.connected = true;
        engine.enable(true);
        engine.heartbeat(true);
        assertTrue(engine.arm());
        engine.step();
        assertEquals(ZERO, output.last());
    }

    private void startEffect(String event) {
        armEngine();
        assertTrue(engine.trigger(event));
        engine.step();
    }

    private void runFor(long millis, boolean refreshHeartbeat) {
        for (long remaining = millis; remaining > 0;) {
            long increment = Math.min(100, remaining);
            clock.advance(increment);
            if (refreshHeartbeat) engine.heartbeat(true);
            engine.step();
            remaining -= increment;
        }
    }

    private record Frame(int a, int b) {
        boolean nonzero() { return a != 0 || b != 0; }
    }

    private static final class FakeClock implements LongSupplier {
        private long now;
        public long getAsLong() { return now; }
        void advance(long millis) { now += millis; }
    }

    private static final class FakeOutput implements EffectEngine.Output {
        private boolean connected;
        private final List<Frame> frames = new ArrayList<>();
        public boolean ready() { return connected; }
        public void apply(int strengthA, int strengthB) { frames.add(new Frame(strengthA, strengthB)); }
        public void stop() { frames.add(ZERO); }
        Frame last() { return frames.get(frames.size() - 1); }
        long nonzeroFrames() { return frames.stream().filter(Frame::nonzero).count(); }
    }
}
