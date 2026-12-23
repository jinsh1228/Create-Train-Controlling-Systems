package net.createtraincontrol.train;

import net.createtraincontrol.CreateTrainControl;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record TrainDrivePacket(UUID train, TrainTraction.View view) implements CustomPacketPayload {
    public static final Type<TrainDrivePacket> TYPE = new Type<>(CreateTrainControl.location("train_drive"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TrainDrivePacket> CODEC = StreamCodec.of(
        (buffer, packet) -> {
            buffer.writeUUID(packet.train);
            buffer.writeDouble(packet.view.maxSpeed());
            buffer.writeDouble(packet.view.mechanicalWatts());
            buffer.writeDouble(packet.view.dieselWatts());
            buffer.writeDouble(packet.view.electricWatts());
            buffer.writeDouble(packet.view.voltage());
            buffer.writeBoolean(packet.view.enabled());
            buffer.writeDouble(packet.view.kilograms());
            buffer.writeDouble(packet.view.nominalSpeed());
            buffer.writeDouble(packet.view.secondsTo95());
            buffer.writeDouble(packet.view.currentSpeed());
            buffer.writeDouble(packet.view.batteryCharge());
            buffer.writeVarInt(packet.view.batteries());
            buffer.writeBoolean(packet.view.usingBattery());
            buffer.writeBoolean(packet.view.automatic());
            buffer.writeVarInt(packet.view.coaches());
            buffer.writeBoolean(packet.view.braking());
            buffer.writeBoolean(packet.view.gridAvailable());
            buffer.writeDouble(packet.view.regenerationWatts());
            buffer.writeDouble(packet.view.mainReservoirKpa());
            buffer.writeDouble(packet.view.brakeCylinderKpa());
            buffer.writeBoolean(packet.view.compressorRunning());
            buffer.writeBoolean(packet.view.dieselAvailable());
            buffer.writeBoolean(packet.view.managed());
        }, buffer -> new TrainDrivePacket(buffer.readUUID(), new TrainTraction.View(
            buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readBoolean(),
            buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
            buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean(), buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean(), buffer.readDouble(),
            buffer.readDouble(), buffer.readDouble(), buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean())));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TrainDrivePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> TrainTraction.clientView(packet.train, packet.view));
    }
}
