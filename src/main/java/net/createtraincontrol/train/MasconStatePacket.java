package net.createtraincontrol.train;

import net.createtraincontrol.CreateTrainControl;

import java.util.UUID;
import net.createfrontier.CreateFrontier;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * What the cab shows. The pattern is the speed the track allows where the train is, blocks per tick, infinite without a
 * restriction; ats is 0 without a working unit, 1 with one standing by, 2 while it brakes and 3 while the driver has cut it out.
 * The rest is TrainProtection.View with the limit of the section the train is in, blocks per tick, and the grade it is on,
 * per mille and positive uphill the way it last moved.
 */
public record MasconStatePacket(UUID train, int notch, int reverser, boolean active, boolean failsafe, long sequence, double speedLimit, double speed,
        double pattern, int ats, double limit, double nextLimit, float nextLimitWarning, String station, double stationDistance, float grade, int signal,
        double signalDistance) implements CustomPacketPayload {
    public static final Type<MasconStatePacket> TYPE = new Type<>(CreateTrainControl.location("mascon_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasconStatePacket> CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeUUID(p.train);
            buf.writeByte(p.notch);
            buf.writeByte(p.reverser);
            buf.writeBoolean(p.active);
            buf.writeBoolean(p.failsafe);
            buf.writeVarLong(p.sequence);
            buf.writeDouble(p.speedLimit);
            buf.writeDouble(p.speed);
            buf.writeDouble(p.pattern);
            buf.writeByte(p.ats);
            buf.writeDouble(p.limit);
            buf.writeDouble(p.nextLimit);
            buf.writeFloat(p.nextLimitWarning);
            buf.writeUtf(p.station);
            buf.writeDouble(p.stationDistance);
            buf.writeFloat(p.grade);
            buf.writeByte(p.signal);
            buf.writeDouble(p.signalDistance);
        }, buf -> new MasconStatePacket(buf.readUUID(), buf.readByte(), buf.readByte(), buf.readBoolean(), buf.readBoolean(), buf.readVarLong(), buf.readDouble(), buf.readDouble(),
            buf.readDouble(), buf.readByte(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readUtf(), buf.readDouble(), buf.readFloat(), buf.readByte(), buf.readDouble()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MasconStatePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> net.createtraincontrol.client.mascon.MasconClient.receive(packet));
    }
}
