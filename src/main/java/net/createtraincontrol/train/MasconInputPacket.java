package net.createtraincontrol.train;

import net.createtraincontrol.CreateTrainControl;

import net.createfrontier.CreateFrontier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** What the driver holds: the handle, the reverser and whether the ATS unit is cut out. */
public record MasconInputPacket(int entity, BlockPos controls, int notch, int reverser, boolean release, long sequence, boolean cutOut) implements CustomPacketPayload {
    public static final Type<MasconInputPacket> TYPE = new Type<>(CreateTrainControl.location("mascon_input"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasconInputPacket> CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.entity);
            buf.writeBlockPos(p.controls);
            buf.writeByte(p.notch);
            buf.writeByte(p.reverser);
            buf.writeBoolean(p.release);
            buf.writeVarLong(p.sequence);
            buf.writeBoolean(p.cutOut);
        }, buf -> new MasconInputPacket(buf.readVarInt(), buf.readBlockPos(), buf.readByte(), buf.readByte(), buf.readBoolean(), buf.readVarLong(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MasconInputPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                TrainMascon.receive(player, packet);
            }
        });
    }
}
