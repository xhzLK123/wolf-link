package dev.wolflink.client;

/** Observes only the local player's visible state, never private server events. */
public final class ClientEventDetector {
    public enum Event { NONE, HURT, DEATH }

    public record Observation(boolean inRound, boolean outputScope, Event event, boolean newLife) { }

    private static final long DEATH_GRACE_MILLIS = 5000;
    private static final long HURT_MERGE_MILLIS = 200;
    private static final long SAMPLE_TIMEOUT_MILLIS = 1500;
    private boolean observed;
    private boolean wasPlaying;
    private boolean deathLatched;
    private boolean sampled;
    private boolean hurtObserved;
    private float previousHealth;
    private int previousHurtTime;
    private long previousSampleAt;
    private long lastHurtAt;
    private long deathAt;

    public Observation observe(boolean connected, boolean paused, boolean alive, boolean spectator,
                               float health, int hurtTime, long nowMillis) {
        if (!connected || paused || !Float.isFinite(health) || health < 0 || hurtTime < 0) {
            reset();
            return inactive();
        }
        if (sampled && (nowMillis < previousSampleAt || nowMillis - previousSampleAt > SAMPLE_TIMEOUT_MILLIS)) {
            reset();
            return inactive();
        }
        sampled = true;
        previousSampleAt = nowMillis;
        boolean playing = alive && health > 0 && !spectator;
        if (playing && (!observed || !wasPlaying)) {
            observed = true;
            wasPlaying = true;
            deathLatched = false;
            hurtObserved = false;
            remember(health, hurtTime);
            return new Observation(true, true, Event.NONE, true);
        }
        if (!playing) {
            remember(health, hurtTime);
            if (observed && wasPlaying) {
                wasPlaying = false;
                deathLatched = true;
                deathAt = nowMillis;
                return new Observation(false, true, Event.DEATH, false);
            }
            boolean grace = deathLatched && nowMillis - deathAt < DEATH_GRACE_MILLIS;
            return new Observation(false, grace, Event.NONE, false);
        }

        boolean hurtAnimation = hurtTime > previousHurtTime;
        boolean healthDrop = health + 0.01f < previousHealth;
        remember(health, hurtTime);
        // Health and animation updates can arrive in different ticks for the same hit.
        boolean merged = hurtObserved && nowMillis - lastHurtAt < HURT_MERGE_MILLIS;
        if ((hurtAnimation || healthDrop) && !merged) {
            hurtObserved = true;
            lastHurtAt = nowMillis;
            return new Observation(true, true, Event.HURT, false);
        }
        return new Observation(true, true, Event.NONE, false);
    }

    public void reset() {
        observed = false;
        wasPlaying = false;
        deathLatched = false;
        sampled = false;
        hurtObserved = false;
        previousHealth = 0;
        previousHurtTime = 0;
        previousSampleAt = 0;
        lastHurtAt = 0;
        deathAt = 0;
    }

    private Observation inactive() { return new Observation(false, false, Event.NONE, false); }

    private void remember(float health, int hurtTime) {
        previousHealth = health;
        previousHurtTime = hurtTime;
    }
}
