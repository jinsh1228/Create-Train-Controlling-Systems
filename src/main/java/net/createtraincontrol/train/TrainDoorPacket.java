package net.createtraincontrol.train;

import net.createtraincontrol.CreateTrainControl;

import net.createfrontier.CreateFrontier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** One press of the door key by the driver at these controls. */
public record TrainDoorPacket(int entity, BlockPos controls) implements CustomPacketPayload {
    public static final Type<TrainDoorPacket> TYPE = new Type<>(CreateTrainControl.location("train_door"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TrainDoorPacket> CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.entity);
            buf.writeBlockPos(p.controls);
        }, buf -> new TrainDoorPacket(buf.readVarInt(), buf.readBlockPos()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TrainDoorPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                && player.serverLevel().getEntity(packet.entity()) instanceof com.simibubi.create.content.trains.entity.CarriageContraptionEntity entity) {
                TrainMascon.doors(player, entity, packet.controls());
            }
        });
    }
}
