package dev.wolflink;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class WolfLink implements ModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("wolf_link");
    private static final long DEATH_GRACE_NANOS = TimeUnit.SECONDS.toNanos(5);
    private static final long EVENT_MAX_AGE_NANOS = TimeUnit.SECONDS.toNanos(1);
    private final SreAccess sre = new SreAccess();
    private final Map<UUID, PlayerState> players = new HashMap<>();
    private long ticks;
    private long sequence;

    private static final class PlayerState {
        private ServerLevel roundWorld;
        private boolean eliminated;
        private boolean pendingHurt;
        private boolean pendingDeath;
        private long capturedAt;
        private long deathUntil;
        private Boolean scope;

        private boolean hasDeathGrace(long now) {
            return deathUntil != 0 && deathUntil - now > 0;
        }

        private void clearEffects() {
            eliminated = false;
            pendingHurt = false;
            pendingDeath = false;
            capturedAt = 0;
            deathUntil = 0;
        }
    }

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(LinkPayload.TYPE, LinkPayload.CODEC);
        sre.initialize(this::onDeath, this::onRoundStart, this::onRoundEnd);
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
            if (entity instanceof ServerPlayer player && !blocked && damageTaken > 0
                    && player.isAlive() && !player.isSpectator() && sre.isParticipant(player)) {
                PlayerState state = state(player);
                if (!state.eliminated) {
                    state.roundWorld = player.serverLevel();
                    state.pendingHurt = true;
                    state.capturedAt = System.nanoTime();
                }
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer player) onDeath(player);
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> players.remove(handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            players.clear();
            ticks = 0;
            sre.resetRounds();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            deactivateAll(server, true);
            players.clear();
            sre.resetRounds();
        });
    }

    private PlayerState state(ServerPlayer player) {
        return players.computeIfAbsent(player.getUUID(), id -> new PlayerState());
    }

    private void onDeath(ServerPlayer victim) {
        // This event is already confirmed; do not require the victim to remain alive or non-spectating.
        if (!sre.isDeathParticipant(victim)) return;
        PlayerState state = state(victim);
        if (state.eliminated) return;
        state.roundWorld = victim.serverLevel();
        state.eliminated = true;
        state.pendingDeath = true;
        state.pendingHurt = false;
        state.capturedAt = System.nanoTime();
    }

    private void onRoundStart(ServerLevel level) {
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            PlayerState old = players.get(player.getUUID());
            if (player.serverLevel() != level && (old == null || old.roundWorld != level)) continue;
            PlayerState fresh = new PlayerState();
            fresh.roundWorld = level;
            players.put(player.getUUID(), fresh);
            // A new round always cancels the previous round's effects and requires client re-arming.
            scope(player, fresh, false, true);
        }
    }

    private void onRoundEnd(ServerLevel level) {
        long now = System.nanoTime();
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            PlayerState state = players.get(player.getUUID());
            if (player.serverLevel() != level && (state == null || state.roundWorld != level)) continue;
            if (state == null) state = state(player);
            state.pendingHurt = false;
            // Preserve only a confirmed death already captured in this round, for at most five seconds.
            if (!state.pendingDeath && !state.hasDeathGrace(now)) scope(player, state, false, true);
        }
    }

    private void tick(MinecraftServer server) {
        ticks++;
        if (!sre.isAvailable()) {
            deactivateAll(server, false);
            return;
        }
        long now = System.nanoTime();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerState state = state(player);
            boolean active = sre.isParticipant(player) && player.isAlive() && !player.isSpectator();
            if (!sre.isAvailable()) {
                deactivateAll(server, false);
                return;
            }
            if (active) {
                state.roundWorld = player.serverLevel();
                if (!state.pendingDeath) {
                    // A genuine revival starts another life; spectators cannot clear the death latch.
                    state.eliminated = false;
                }
            }
            if ((state.pendingDeath || state.pendingHurt) && now - state.capturedAt > EVENT_MAX_AGE_NANOS) {
                state.pendingDeath = false;
                state.pendingHurt = false;
            }
            if (state.pendingDeath) {
                state.pendingDeath = false;
                state.pendingHurt = false;
                // Keep the eligibility captured in the callback even if the decisive kill ended the round.
                if (send(player, "death", true)) {
                    state.deathUntil = System.nanoTime() + DEATH_GRACE_NANOS;
                    state.scope = true;
                }
            } else if (state.pendingHurt) {
                state.pendingHurt = false;
                if (active && !state.eliminated) {
                    send(player, "hurt", true);
                    state.scope = true;
                }
            }
            boolean grace = state.hasDeathGrace(now);
            if (!grace) state.deathUntil = 0;
            scope(player, state, active || grace, false);
        }
    }

    private void deactivateAll(MinecraftServer server, boolean force) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerState state = state(player);
            state.clearEffects();
            scope(player, state, false, force);
        }
    }

    private void scope(ServerPlayer player, PlayerState state, boolean active, boolean force) {
        if (force || state.scope == null || state.scope != active || ticks % 20 == 0) {
            send(player, "scope", active);
        }
        state.scope = active;
    }

    private boolean send(ServerPlayer player, String event, boolean active) {
        try {
            if (ServerPlayNetworking.canSend(player, LinkPayload.TYPE)) {
                ServerPlayNetworking.send(player, new LinkPayload(event, ++sequence, active));
                return true;
            }
        } catch (RuntimeException | LinkageError error) {
            LOGGER.warn("Could not send Wolf Link state to {}", player.getUUID(), error);
        }
        return false;
    }
}
