package dev.wolflink.client.mixin;

import dev.wolflink.client.WolfLinkClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "handleDamageEvent", at = @At("TAIL"))
    private void wolfLink$damage(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        WolfLinkClient link = WolfLinkClient.instance;
        if (link != null) link.onDamagePacket((ClientPacketListener) (Object) this, packet.entityId());
    }

    @Inject(method = "handleSetHealth", at = @At("TAIL"))
    private void wolfLink$health(ClientboundSetHealthPacket packet, CallbackInfo ci) {
        WolfLinkClient link = WolfLinkClient.instance;
        if (link != null) link.onHealthPacket((ClientPacketListener) (Object) this, packet.getHealth());
    }

    @Inject(method = "handlePlayerCombatKill", at = @At("TAIL"))
    private void wolfLink$death(ClientboundPlayerCombatKillPacket packet, CallbackInfo ci) {
        WolfLinkClient link = WolfLinkClient.instance;
        if (link != null) link.onVanillaDeathPacket((ClientPacketListener) (Object) this, packet.playerId());
    }
}
