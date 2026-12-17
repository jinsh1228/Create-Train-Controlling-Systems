package net.createtraincontrol.announce;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.simibubi.create.Create;

import io.netty.buffer.ByteBuf;
import net.createtraincontrol.CreateTrainControl;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Channels of train detectors, and which are on right now. A detector is a Create track observer, and Create keeps
 * each train's occupied observers up to date in its rail-network simulation even where chunks are unloaded, so
 * a channel is on while any train is over any of its detectors, whatever the distance. The channel names live
 * in world data (not in the detector blocks), so this keeps working while a detector's chunk is unloaded;
 * receivers read it when they tick, so an unloaded receiver catches up as soon as it loads.
 * Moved from Create: Media Systems. CMS keeps its own train detectors under its old name, so CTCS saves under its own.
 */
public class TrainSignals extends SavedData {
    public static final int MAX_CHANNEL_LENGTH = 32;
    private static final String NAME = "create_train_controlling_systems_train_detectors";
    /** Where CTCS 0.1.36-0.1.41 kept them (Create: Media Systems' name); read once, never written, as CMS owns it again. */
    private static final String LEGACY = "create_media_systems_train_detectors";
    private static final Factory<TrainSignals> FACTORY = new Factory<>(TrainSignals::new, TrainSignals::load);

    private final Map<UUID, String> channels = new HashMap<>();
    /** Recomputed every server tick; not saved. */
    private Set<String> active = Set.of();

    public static TrainSignals get(MinecraftServer server) {
        var storage = server.overworld().getDataStorage();
        TrainSignals signals = storage.get(FACTORY, NAME);
        if (signals == null) {
            signals = legacy(server);
            storage.set(NAME, signals);
            signals.setDirty();
        }
        return signals;
    }

    /** Read from the file itself: through the storage, CMS would later be handed this class for its own name. */
    private static TrainSignals legacy(MinecraftServer server) {
        var file = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data").resolve(LEGACY + ".dat");
        if (java.nio.file.Files.isRegularFile(file)) {
            try {
                CompoundTag tag = net.minecraft.nbt.NbtIo.readCompressed(file, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
                return load(tag.getCompound("data"), server.registryAccess());
            } catch (java.io.IOException | RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not read the train detector channels from {}", file, e);
            }
        }
        return new TrainSignals();
    }

    /** Trims and checks a typed channel name: empty (no channel) if it is too long or has control characters. */
    public static String normalize(String channel) {
        String trimmed = channel.strip();
        return trimmed.length() <= MAX_CHANNEL_LENGTH && trimmed.codePoints().noneMatch(Character::isISOControl)
            ? trimmed : "";
    }

    /** Whether {@code observer} is a train detector's track observer. */
    public boolean isDetector(UUID observer) {
        return channels.containsKey(observer);
    }

    public boolean isActive(String channel) {
        return !channel.isEmpty() && active.contains(channel);
    }

    void setChannel(UUID observer, String channel) {
        if (!channel.equals(channels.put(observer, channel))) {
            setDirty();
        }
    }

    void remove(UUID observer) {
        if (channels.remove(observer) != null) {
            setDirty();
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        TrainSignals signals = get(event.getServer());
        signals.active = activeChannels(signals.channels,
            Create.RAILWAYS.trains.values().stream().map(train -> train.occupiedObservers).toList());
    }

    /** Channels with a train over at least one of their detectors, given each train's occupied observers. */
    static Set<String> activeChannels(Map<UUID, String> channels, Iterable<? extends Set<UUID>> occupiedByTrain) {
        Set<String> on = new HashSet<>();
        for (Set<UUID> occupied : occupiedByTrain) {
            for (UUID observer : occupied) {
                String channel = channels.get(observer);
                if (channel != null && !channel.isEmpty()) {
                    on.add(channel);
                }
            }
        }
        return on;
    }

    private static TrainSignals load(CompoundTag tag, HolderLookup.Provider registries) {
        TrainSignals signals = new TrainSignals();
        for (Tag entry : tag.getList("Detectors", Tag.TAG_COMPOUND)) {
            CompoundTag detector = (CompoundTag) entry;
            if (detector.hasUUID("Observer")) {
                signals.channels.put(detector.getUUID("Observer"), normalize(detector.getString("Channel")));
            }
        }
        return signals;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag detectors = new ListTag();
        channels.forEach((observer, channel) -> {
            CompoundTag detector = new CompoundTag();
            detector.putUUID("Observer", observer);
            detector.putString("Channel", channel);
            detectors.add(detector);
        });
        tag.put("Detectors", detectors);
        return tag;
    }

    /** Client → server: set the channel of the train detector or receiver at {@code pos}. */
    public record SetChannel(BlockPos pos, String channel) implements CustomPacketPayload {
        public static final Type<SetChannel> TYPE = new Type<>(CreateTrainControl.location("set_channel"));
        public static final StreamCodec<ByteBuf, SetChannel> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SetChannel::pos,
            ByteBufCodecs.stringUtf8(TrainSignals.MAX_CHANNEL_LENGTH * 4), SetChannel::channel,
            SetChannel::new);

        @Override
        public Type<SetChannel> type() {
            return TYPE;
        }
    }

    /** How far a player's hand reaches a detector or receiver to set it. */
    private static final double HAND = 8;

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(SetChannel.TYPE, SetChannel.CODEC, (payload, context) -> {
            Player player = context.player();
            if (player.level().isLoaded(payload.pos()) && player.position().distanceToSqr(payload.pos().getCenter()) <= HAND * HAND
                && player.level().getBlockEntity(payload.pos()) instanceof ChannelHolder holder) {
                holder.setChannel(payload.channel());
            }
        });
    }
}
