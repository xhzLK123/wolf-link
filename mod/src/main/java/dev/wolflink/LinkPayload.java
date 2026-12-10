package dev.wolflink;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record LinkPayload(String event, long sequence, boolean active) implements CustomPacketPayload {
    public static final Type<LinkPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("wolf_link", "event"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LinkPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeUtf(payload.event(), 16);
                buffer.writeVarLong(payload.sequence());
                buffer.writeBoolean(payload.active());
            }, buffer -> new LinkPayload(buffer.readUtf(16), buffer.readVarLong(), buffer.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
