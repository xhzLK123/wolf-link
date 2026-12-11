package dev.wolflink.client;

import java.lang.reflect.Method;
import java.util.UUID;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.player.Player;

/** Optional SRE integration reads the already-synchronized client component only. */
public final class ClientMatchContext {
    private final boolean srePresent = FabricLoader.getInstance().isModLoaded("starrailexpress");
    private Method componentForPlayer;
    private Method gameStatus;
    private Method roleForId;
    private boolean failed;

    public boolean allows(Player player) {
        if (!srePresent) return true;
        if (failed) return false;
        try {
            if (componentForPlayer == null) {
                Class<?> component = Class.forName("io.wifi.starrailexpress.cca.SREGameWorldComponent");
                componentForPlayer = component.getMethod("getInstance", Player.class);
                gameStatus = component.getMethod("getGameStatus");
                roleForId = component.getMethod("getRole", UUID.class);
            }
            Object component = componentForPlayer.invoke(null, player);
            Object status = gameStatus.invoke(component);
            return status instanceof Enum<?> state && state.name().equals("ACTIVE")
                    && roleForId.invoke(component, player.getUUID()) != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            failed = true;
            WolfLinkClient.LOGGER.error("Client SRE state is incompatible; automatic events disabled", error);
            return false;
        }
    }
}
