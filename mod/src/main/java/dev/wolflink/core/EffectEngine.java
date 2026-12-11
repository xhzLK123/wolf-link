package dev.wolflink.core;

import java.util.function.LongSupplier;

/** All deadlines use monotonic time. Output implementations must never block the game thread. */
public final class EffectEngine {
    public interface Output {
        boolean ready();
        void apply(int strengthA, int strengthB);
        void stop();
    }

    public record Settings(int limit, int hurtStrength, int deathStrength, int hurtMillis, int deathMillis,
                           int cooldownMillis, boolean channelA, boolean channelB) {
        public Settings {
            if (limit < 0 || limit > 100 || hurtStrength < 0 || hurtStrength > limit
                    || deathStrength < 0 || deathStrength > limit || hurtMillis < 100 || hurtMillis > 5000
                    || deathMillis < 100 || deathMillis > 5000 || cooldownMillis < 100 || cooldownMillis > 10000
                    || (!channelA && !channelB)) throw new IllegalArgumentException("Invalid effect settings");
        }
    }

    private final Output output;
    private final LongSupplier clock;
    private Settings settings;
    private boolean enabled;
    private boolean armed;
    private boolean gameActive;
    private boolean outputActive;
    private long heartbeatAt = Long.MIN_VALUE;
    private long effectEnds;
    private long lastHurt = Long.MIN_VALUE;
    private long lastStep = Long.MIN_VALUE;
    private int strength;
    private String effect = "idle";
    private String reason = "尚未启用";

    public EffectEngine(Output output, Settings settings, LongSupplier clock) {
        this.output = output;
        this.settings = settings;
        this.clock = clock;
    }

    public synchronized void configure(Settings value) {
        disarm("配置已更改，请重新启用输出");
        settings = value;
    }

    public synchronized void enable(boolean value) {
        enabled = value;
        disarm(value ? "已启用联动，等待手动启用输出" : "联动已关闭");
    }

    public synchronized void heartbeat(boolean active) {
        heartbeatAt = clock.getAsLong();
        gameActive = active;
        if (!active && (armed || outputActive)) disarm("不在有效对局中，输出已停止");
    }

    public synchronized boolean arm() {
        long now = clock.getAsLong();
        if (!enabled || !gameActive || !fresh(now) || !output.ready() || settings.limit() == 0) {
            reason = "需要已连接设备、有效对局、联动开关和非零上限";
            return false;
        }
        disarm("正在启用输出");
        armed = true;
        lastStep = now;
        lastHurt = Long.MIN_VALUE;
        reason = "输出已就绪";
        return true;
    }

    public synchronized boolean trigger(String value) {
        long now = clock.getAsLong();
        if (!armed || !enabled || !gameActive || !fresh(now) || !output.ready()) return false;
        if (!value.equals("hurt") && !value.equals("death")) return false;
        if (value.equals("hurt")) {
            if (effect.equals("death") && now < effectEnds) return false;
            if (lastHurt != Long.MIN_VALUE && now - lastHurt < settings.cooldownMillis()) return false;
            lastHurt = now;
        }
        effect = value;
        strength = value.equals("death") ? settings.deathStrength() : settings.hurtStrength();
        effectEnds = now + (value.equals("death") ? settings.deathMillis() : settings.hurtMillis());
        reason = value.equals("death") ? "被击杀效果" : "受击效果";
        return true;
    }

    public synchronized void step() {
        long now = clock.getAsLong();
        if (armed && ((!fresh(now) || !output.ready())
                || (lastStep != Long.MIN_VALUE && now - lastStep > 500))) {
            disarm("连接、心跳或调度超时，请重新启用输出");
        }
        lastStep = now;
        if (!armed) return;
        if (now >= effectEnds || !gameActive || strength == 0) {
            if (outputActive) output.stop();
            outputActive = false;
            effect = "idle";
            return;
        }
        output.apply(settings.channelA() ? strength : 0, settings.channelB() ? strength : 0);
        outputActive = true;
    }

    public synchronized void disarm(String message) {
        armed = false;
        strength = 0;
        effectEnds = 0;
        effect = "idle";
        outputActive = false;
        reason = message;
        output.stop();
    }

    private boolean fresh(long now) {
        return heartbeatAt != Long.MIN_VALUE && now - heartbeatAt >= 0 && now - heartbeatAt <= 1500;
    }

    public synchronized String rejectionReason(String value) {
        if (!enabled) return "联动开关关闭";
        if (!armed) return "尚未手动启用输出";
        if (!gameActive) return "不在有效对局中";
        if (!fresh(clock.getAsLong())) return "游戏心跳超时";
        if (!output.ready()) return "App 尚未就绪或已断开";
        if (!value.equals("hurt") && !value.equals("death")) return "未知事件";
        if (value.equals("hurt") && effect.equals("death") && clock.getAsLong() < effectEnds) return "死亡效果优先";
        if (value.equals("hurt") && lastHurt != Long.MIN_VALUE
                && clock.getAsLong() - lastHurt < settings.cooldownMillis()) return "受击冷却中";
        return "输出条件不满足";
    }

    public synchronized boolean enabled() { return enabled; }
    public synchronized boolean armed() { return armed; }
    public synchronized String reason() { return reason; }
    public synchronized String effect() { return effect; }
}
