package dev.wolflink;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Uses the public SRE event API without bundling a copy of SRE or its components. */
public final class SreAccess {
    private static final String EVENTS = "io.wifi.starrailexpress.event.";
    private final Set<ServerLevel> openRounds = new HashSet<>();
    private Method componentForPlayer;
    private Method gameStatus;
    private Method roleForId;
    private boolean initialized;
    private boolean available;
    private boolean failureReported;

    public void initialize(Consumer<ServerPlayer> onDeath, Consumer<ServerLevel> onRoundStart,
                           Consumer<ServerLevel> onRoundEnd) {
        if (initialized) return;
        initialized = true;
        try {
            Class<?> component = Class.forName("io.wifi.starrailexpress.cca.SREGameWorldComponent");
            componentForPlayer = component.getMethod("getInstance", Player.class);
            gameStatus = component.getMethod("getGameStatus");
            roleForId = component.getMethod("getRole", UUID.class);
            register(EVENTS + "OnGameStarted", EVENTS + "OnGameStarted", "onGameStarted",
                    new Class<?>[]{ServerLevel.class}, args -> {
                        ServerLevel level = (ServerLevel) args[0];
                        openRounds.add(level);
                        onRoundStart.accept(level);
                    });
            register(EVENTS + "OnGameEnd", EVENTS + "OnGameEnd", "onGameEnd",
                    new Class<?>[]{ServerLevel.class, component}, args -> {
                        ServerLevel level = (ServerLevel) args[0];
                        openRounds.remove(level);
                        onRoundEnd.accept(level);
                    });
            String death = EVENTS + "OnPlayerDeathWithKiller";
            register(death, death + "$InnerOnPlayerDeathWithKiller", "onPlayerDeath",
                    new Class<?>[]{Player.class, Player.class, ResourceLocation.class}, args -> {
                        if (args[0] instanceof ServerPlayer victim) onDeath.accept(victim);
                    });
            available = true;
            WolfLink.LOGGER.info("SRE confirmed elimination and round lifecycle events registered");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            disable(error);
        }
    }

    @SuppressWarnings("unchecked")
    private void register(String ownerName, String callbackName, String callbackMethod,
                          Class<?>[] parameters, Consumer<Object[]> action) throws ReflectiveOperationException {
        Class<?> owner = Class.forName(ownerName);
        Class<?> callback = Class.forName(callbackName);
        if (!callback.isInterface() || callback.getMethod(callbackMethod, parameters).getReturnType() != void.class) {
            throw new IllegalStateException("Incompatible SRE callback: " + callbackName);
        }
        Object listener = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[]{callback},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "WolfLinkListener[" + callbackMethod + "]";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> args != null && args.length == 1 && proxy == args[0];
                            default -> null;
                        };
                    }
                    if (available) {
                        try {
                            if (!method.getName().equals(callbackMethod) || args == null
                                    || args.length != parameters.length) {
                                throw new IllegalStateException("Unexpected SRE callback: " + method);
                            }
                            action.accept(args);
                        } catch (RuntimeException | LinkageError error) {
                            // Never let addon failures interrupt SRE's death/lifecycle dispatch.
                            disable(error);
                        }
                    }
                    return null;
                });
        ((Event<Object>) owner.getField("EVENT").get(null)).register(listener);
    }

    /** Ordinary output is allowed only during an observed, active round. */
    public boolean isParticipant(Player player) {
        return participant(player, false);
    }

    /** A prior death listener may already have changed ACTIVE to STOPPING for the deciding kill. */
    public boolean isDeathParticipant(Player player) {
        return participant(player, true);
    }

    private boolean participant(Player player, boolean confirmedDeath) {
        if (!available || !(player instanceof ServerPlayer serverPlayer)
                || !openRounds.contains(serverPlayer.serverLevel())) return false;
        try {
            Object component = componentForPlayer.invoke(null, player);
            Object status = gameStatus.invoke(component);
            if (!(status instanceof Enum<?> state)) throw new IllegalStateException("Invalid SRE game status");
            boolean inPhase = state.name().equals("ACTIVE")
                    || (confirmedDeath && (state.name().equals("INITIATING") || state.name().equals("STOPPING")));
            return inPhase && roleForId.invoke(component, player.getUUID()) != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            disable(error);
            return false;
        }
    }

    public boolean isAvailable() {
        return available;
    }

    public void resetRounds() {
        openRounds.clear();
    }

    private void disable(Throwable error) {
        available = false;
        openRounds.clear();
        if (!failureReported) {
            failureReported = true;
            WolfLink.LOGGER.error("SRE API failed; Wolf Link event output is disabled", error);
        }
    }
}
