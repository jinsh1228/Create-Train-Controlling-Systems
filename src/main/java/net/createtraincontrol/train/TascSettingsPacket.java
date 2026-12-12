package net.createtraincontrol.train;

import net.createtraincontrol.CreateTrainControl;

import net.createfrontier.CreateFrontier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record TascSettingsPacket(int entity, BlockPos controls, boolean enabled) implements CustomPacketPayload {
    public static final Type<TascSettingsPacket> TYPE = new Type<>(CreateTrainControl.location("tasc_settings"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TascSettingsPacket> CODEC = StreamCodec.of(
        (buf, p) -> { buf.writeVarInt(p.entity); buf.writeBlockPos(p.controls); buf.writeBoolean(p.enabled); },
        buf -> new TascSettingsPacket(buf.readVarInt(), buf.readBlockPos(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TascSettingsPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                && player.serverLevel().getEntity(packet.entity) instanceof com.simibubi.create.content.trains.entity.CarriageContraptionEntity entity
                && TrainMascon.authorized(player, entity, packet.controls)) {
                TrainMascon.tasc(player, entity, packet.controls, packet.enabled);
            }
        });
    }
}
