package net.createtraincontrol.train.sound;

import net.createtraincontrol.CreateTrainControl;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.createfrontier.CreateFrontier;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record TrainSoundPacket(UUID train, long sequence, DriveSoundState state, String profile, double speedMps) implements CustomPacketPayload {
    public TrainSoundPacket(UUID train, long sequence, DriveSoundState state) {
        this(train, sequence, state, "", 0);
    }

    public TrainSoundPacket(UUID train, long sequence, DriveSoundState state, String profile) {
        this(train, sequence, state, profile, 0);
    }

    public TrainSoundPacket {
        if (profile == null || !profile.isEmpty() && !VvvfVariants.ALL.contains(profile)) {
            throw new IllegalArgumentException("Unknown train sound profile");
        }
        speedMps = Double.isFinite(speedMps) ? Math.clamp(Math.abs(speedMps), 0, 150) : 0;
    }
    public static final Type<TrainSoundPacket> TYPE = new Type<>(CreateTrainControl.location("train_sound"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TrainSoundPacket> CODEC = StreamCodec.of((buffer, packet) -> {
        buffer.writeUUID(packet.train);
        buffer.writeLong(packet.sequence);
        buffer.writeByte(packet.state.mode());
        buffer.writeByte(packet.state.load());
        buffer.writeByte(packet.state.supply());
        buffer.writeUtf(packet.profile, 96);
        buffer.writeDouble(packet.speedMps);
    }, buffer -> new TrainSoundPacket(buffer.readUUID(), buffer.readLong(),
        new DriveSoundState(buffer.readUnsignedByte(), buffer.readUnsignedByte(), buffer.readUnsignedByte()), buffer.readUtf(96), buffer.readDouble()));
    private static final Map<UUID, Receipt> CLIENT = new ConcurrentHashMap<>();
    public record Receipt(long sequence, DriveSoundState state, long receivedAt, String profile, double fromMps, double targetMps) {
        public double speedMps(long now) {
            double fraction = Math.clamp((now - receivedAt) / 100_000_000d, 0, 1);
            return fromMps + (targetMps - fromMps) * fraction;
        }
    }

    public static void accept(TrainSoundPacket packet) {
        long now = System.nanoTime();
        CLIENT.compute(packet.train, (id, previous) -> previous != null && previous.sequence() >= packet.sequence ? previous
            : new Receipt(packet.sequence, packet.state, now, packet.profile,
                previous == null || now - previous.receivedAt() > 1_500_000_000L ? packet.speedMps : previous.speedMps(now), packet.speedMps));
    }

    public static double speedMps(UUID id) {
        var receipt = CLIENT.get(id);
        long now = System.nanoTime();
        return receipt == null || now - receipt.receivedAt() > 1_500_000_000L ? 0 : receipt.speedMps(now);
    }

    public static DriveSoundState client(UUID id) {
        var receipt = CLIENT.get(id);
        return receipt == null || System.nanoTime() - receipt.receivedAt() > 1_500_000_000L ? DriveSoundState.SILENT : receipt.state();
    }

    public static String profile(UUID id, String fallback) {
        var receipt = CLIENT.get(id);
        return receipt != null && System.nanoTime() - receipt.receivedAt() <= 1_500_000_000L
            && VvvfVariants.ALL.contains(receipt.profile()) ? receipt.profile() : fallback;
    }

    public static java.util.Set<UUID> trackedTrains() {
        return CLIENT.keySet();
    }

    public static boolean fresh(UUID id) {
        var receipt = CLIENT.get(id);
        return receipt != null && System.nanoTime() - receipt.receivedAt() <= 1_500_000_000L;
    }

    public static void prune() {
        long now = System.nanoTime();
        CLIENT.values().removeIf(receipt -> now - receipt.receivedAt() > 2_000_000_000L);
    }

    public static void clear() {
        CLIENT.clear();
    }

    public static void handle(TrainSoundPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> accept(packet));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
