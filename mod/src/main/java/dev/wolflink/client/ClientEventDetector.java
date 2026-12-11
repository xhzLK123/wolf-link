package dev.wolflink.client;

/** Collects received packet signals; player-state changes alone never create an effect. */
public final class ClientEventDetector {
    public enum Event { NONE, HURT, DEATH }
    public record Observation(boolean outputScope, boolean newLife, Event event, String source) { }

    private static final long EVENT_MAX_AGE = 1000;
    private static final long HURT_SETTLE_MILLIS = 50;
    private static final long HURT_MERGE_MILLIS = 200;
    private static final long DEATH_GRACE_MILLIS = 5000;
    private boolean initialized;
    private boolean playable;
    private boolean hadLife;
    private boolean deathLatched;
    private boolean roundEnded;
    private boolean lastHurtKnown;
    private boolean healthKnown;
    private float packetHealth;
    private long lastEligibleAt;
    private long lastHurtAt;
    private long deathAt;
    private Event pending = Event.NONE;
    private String pendingSource = "";
    private long pendingAt;
    private long generation;
    private String diagnostic = "等待游戏网络事件";

    public long generation() { return generation; }
    public String diagnostic() { return diagnostic; }

    public void reset(String reason) {
        generation++;
        initialized = playable = hadLife = deathLatched = roundEnded = false;
        lastHurtKnown = healthKnown = false;
        pending = Event.NONE;
        pendingSource = "";
        diagnostic = reason;
    }

    public void roundStarted() { reset("收到列车开局通知，请重新启用输出"); }

    public void roundFinished() {
        reset("收到列车结束通知，输出已停止");
        roundEnded = true;
    }

    public void damage(long session, long now) {
        hurt(session, now, "原版伤害通知");
    }

    public void health(long session, float value, long now) {
        health(session, value, now, true);
    }

    public void health(long session, float value, long now, boolean deathAllowed) {
        if (session != generation) return;
        if (!Float.isFinite(value) || value < 0) {
            diagnostic = "忽略非法生命值同步";
            return;
        }
        boolean decreased = healthKnown && value + 0.01f < packetHealth;
        packetHealth = value;
        healthKnown = true;
        if (decreased) {
            if (value == 0) death(session, now, "原版零生命值同步", deathAllowed);
            else hurt(session, now, "原版生命值下降同步");
        }
    }

    private void hurt(long session, long now, String source) {
        if (session != generation) return;
        if (!recentEligibility(now) || !playable || deathLatched || roundEnded) {
            diagnostic = source + "：忽略（未处于有效参战状态）";
            return;
        }
        if (lastHurtKnown && now - lastHurtAt >= 0 && now - lastHurtAt < HURT_MERGE_MILLIS) {
            diagnostic = source + "：已合并同一次受击";
            return;
        }
        if (pending == Event.DEATH) return;
        lastHurtKnown = true;
        lastHurtAt = now;
        pending = Event.HURT;
        pendingSource = source;
        pendingAt = now;
        diagnostic = source + "：等待同批死亡信号";
    }

    public void death(long session, long now, String source, boolean unambiguous) {
        if (session != generation) return;
        if (!unambiguous) {
            diagnostic = source + "：该模式复用死亡通知表示逃脱，已忽略";
            return;
        }
        if (deathLatched) {
            diagnostic = source + "：已忽略重复淘汰通知";
            return;
        }
        // A spectator update can precede the explicit death notification on the same connection.
        if (!recentEligibility(now) || roundEnded) {
            diagnostic = source + "：忽略（无本局资格或对局已结束）";
            return;
        }
        deathLatched = true;
        deathAt = now;
        pending = Event.DEATH;
        pendingSource = source;
        pendingAt = now;
        diagnostic = source + "：已确认，等待派发";
    }

    public Observation observe(boolean connected, boolean paused, boolean activeParticipant,
                               boolean alive, boolean spectator, float health, long now) {
        if (!connected || paused || !Float.isFinite(health) || health < 0) {
            if (initialized || pending != Event.NONE) reset(paused ? "游戏暂停，已停止输出" : "游戏状态已重置");
            return inactive();
        }
        boolean playing = activeParticipant && alive && health > 0 && !spectator && !roundEnded;
        boolean newLife = playing && (!initialized || (!playable && deathLatched));
        if (newLife) {
            generation++;
            deathLatched = false;
            lastHurtKnown = false;
            pending = Event.NONE;
            packetHealth = health;
            healthKnown = true;
            diagnostic = "参战基线已建立，等待游戏网络事件";
        }
        initialized = true;
        playable = playing;
        if (playing) {
            hadLife = true;
            lastEligibleAt = now;
        }
        if (pending != Event.NONE && (now < pendingAt || now - pendingAt > EVENT_MAX_AGE)) {
            pending = Event.NONE;
            diagnostic = "网络事件过期，已丢弃";
        }
        Event event = Event.NONE;
        String source = "";
        if (pending == Event.DEATH || (pending == Event.HURT && now - pendingAt >= HURT_SETTLE_MILLIS)) {
            if (pending == Event.DEATH || playing) {
                event = pending;
                source = pendingSource;
            }
            pending = Event.NONE;
        }
        boolean grace = deathLatched && now >= deathAt && now - deathAt < DEATH_GRACE_MILLIS;
        boolean waitingForConfirmation = !deathLatched && recentEligibility(now);
        return new Observation(!roundEnded && (playing || grace || waitingForConfirmation), newLife, event, source);
    }

    public void outcome(String source, boolean executed, String reason) {
        diagnostic = source + (executed ? "：已执行" : "：未执行（" + reason + "）");
    }

    private boolean recentEligibility(long now) {
        return initialized && hadLife && now >= lastEligibleAt && now - lastEligibleAt <= EVENT_MAX_AGE;
    }

    private Observation inactive() { return new Observation(false, false, Event.NONE, ""); }
}
