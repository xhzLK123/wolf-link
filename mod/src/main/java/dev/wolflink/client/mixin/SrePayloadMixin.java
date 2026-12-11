package dev.wolflink.client.mixin;

import dev.wolflink.client.WolfLinkClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe both standalone and bundled payloads before Fabric dispatch, without cancelling either. */
@Mixin(ClientboundCustomPayloadPacket.class)
public abstract class SrePayloadMixin {
    @Inject(method = "handle(Lnet/minecraft/network/protocol/common/ClientCommonPacketListener;)V", at = @At("HEAD"))
    private void wolfLink$payload(ClientCommonPacketListener listener, CallbackInfo ci) {
        if (!(listener instanceof ClientPacketListener play)) return;
        ClientboundCustomPayloadPacket packet = (ClientboundCustomPayloadPacket) (Object) this;
        ResourceLocation id = packet.payload().type().id();
        if (!id.getNamespace().equals("starrailexpress")) return;
        String path = id.getPath();
        if (!path.equals("player_death") && !path.equals("on_game_started") && !path.equals("on_game_finished")) return;
        WolfLinkClient link = WolfLinkClient.instance;
        if (link != null) link.onSrePayload(play.getConnection(), path);
    }
}
