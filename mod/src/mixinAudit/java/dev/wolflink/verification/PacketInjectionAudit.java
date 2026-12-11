package dev.wolflink.verification;

import java.util.Arrays;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Development-only loader audit. Never included in the released mod JAR. */
public final class PacketInjectionAudit implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        try {
            ClassLoader loader = getClass().getClassLoader();
            verify(loader, "net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket", "wolfLink$payload");
            verify(loader, "net.minecraft.client.multiplayer.ClientPacketListener",
                    "wolfLink$damage", "wolfLink$health", "wolfLink$death");
            System.out.println("WOLF_LINK_PACKET_MIXINS_VERIFIED");
            // Stop before Minecraft starts graphics, authentication, networking, or world loading.
            System.exit(0);
        } catch (ReflectiveOperationException | LinkageError error) {
            throw new IllegalStateException("Packet Mixin loading audit failed", error);
        }
    }

    private static void verify(ClassLoader loader, String className, String... callbacks)
            throws ClassNotFoundException {
        Class<?> target = Class.forName(className, false, loader);
        for (String callback : callbacks) {
            boolean present = Arrays.stream(target.getDeclaredMethods()).anyMatch(method -> method.getName().contains(callback));
            if (!present) throw new IllegalStateException("Missing injected callback " + className + ": " + callback);
        }
    }
}
