package dev.wolflink.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/** Reads existing client synchronization only; never calls a server API or sends a packet. */
public final class ClientMatchContext {
    public record State(boolean activeParticipant, boolean deathAllowed, boolean compatible) { }

    private final boolean srePresent = FabricLoader.getInstance().isModLoaded("starrailexpress");
    private Method componentForPlayer;
    private Method gameStatus;
    private Method roleForId;
    private Method gameMode;
    private Field modeIdentifier;
    private boolean failed;

    public boolean compatible() { return !failed; }

    public State read(Player player) {
        if (!srePresent) return new State(true, true, true);
        if (failed) return new State(false, false, false);
        try {
            if (componentForPlayer == null) {
                Class<?> component = Class.forName("io.wifi.starrailexpress.cca.SREGameWorldComponent");
                componentForPlayer = component.getMethod("getInstance", Player.class);
                gameStatus = component.getMethod("getGameStatus");
                roleForId = component.getMethod("getRole", UUID.class);
                gameMode = component.getMethod("getGameMode");
                modeIdentifier = Class.forName("io.wifi.starrailexpress.api.GameMode").getField("identifier");
            }
            Object component = componentForPlayer.invoke(null, player);
            Object status = gameStatus.invoke(component);
            Object mode = gameMode.invoke(component);
            boolean participant = roleForId.invoke(component, player.getUUID()) != null;
            ResourceLocation id = mode == null ? null : (ResourceLocation) modeIdentifier.get(mode);
            boolean deathAllowed = id != null && !id.toString().equals("canyuesama:mob_riot");
            boolean active = status instanceof Enum<?> state && state.name().equals("ACTIVE");
            // Death eligibility comes from the detector's recent confirmed life, not a possibly cleared role map.
            return new State(active && participant, deathAllowed, true);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            failed = true;
            WolfLinkClient.LOGGER.error("Client SRE state is incompatible; automatic events disabled", error);
            return new State(false, false, false);
        }
    }
}
