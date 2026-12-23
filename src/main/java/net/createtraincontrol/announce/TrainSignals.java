package net.createtraincontrol.announce;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint.IEdgePointListener;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.observer.TrackObserver;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The train detectors: Create track observers that CRT's broadcasts treat as a point between stations (an approach
 * is announced once the last one before the stop is passed). Like a Create signal, a one-way detector only counts for
 * trains heading the way it was placed facing; a two-way one (every detector from before 0.1.106) for both.
 * Saved in world data by observer, so the look ahead along a train's way works with the detector's chunk unloaded.
 * Moved from Create: Media Systems. CMS keeps its own train detectors under its old name, so CRT saves under its own.
 */
public class TrainSignals extends SavedData {
    public static final int MAX_CHANNEL_LENGTH = 32;
    private static final String NAME = net.createtraincontrol.registry.LegacyIds.PREVIOUS + "_train_detectors";
    /** Where CRT 0.1.36-0.1.41 kept them (Create: Media Systems' name); read once, never written, as CMS owns it again. */
    private static final String LEGACY = "create_media_systems_train_detectors";
    private static final Factory<TrainSignals> FACTORY = new Factory<>(TrainSignals::new, TrainSignals::load);

    /** Each detector's observer, and whether it only counts for trains heading the way it faces. */
    private final Map<UUID, Boolean> oneWay = new HashMap<>();
    /** The server tick each train's front last went over a detector the way it counts; not saved. */
    private static final Map<UUID, Long> PASSED = new HashMap<>();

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
                com.mojang.logging.LogUtils.getLogger().warn("Could not read the train detectors from {}", file, e);
            }
        }
        return new TrainSignals();
    }

    /** Trims and checks a typed channel or platform name: empty if it is too long or has control characters. */
    public static String normalize(String channel) {
        String trimmed = channel.strip();
        return trimmed.length() <= MAX_CHANNEL_LENGTH && trimmed.codePoints().noneMatch(Character::isISOControl)
            ? trimmed : "";
    }

    /** Whether {@code observer} is a train detector's track observer. */
    public boolean isDetector(UUID observer) {
        return oneWay.containsKey(observer);
    }

    /**
     * Whether a train going over {@code observer} towards {@code heading} (the node it travels to) passes a train
     * detector that counts for it: a two-way detector always, a one-way one when the train heads the way it faces,
     * as Create's {@code SignalBoundary} reads its sides.
     */
    public boolean detects(TrackEdgePoint observer, TrackNode heading) {
        Boolean single = oneWay.get(observer.getId());
        return single != null && counts(single, observer.isPrimary(heading));
    }

    /** Whether a detector counts for a train passing it the way it faces ({@code facing}) or the other way. */
    static boolean counts(boolean oneWay, boolean facing) {
        return !oneWay || facing;
    }

    void set(UUID observer, boolean single) {
        Boolean old = oneWay.put(observer, single);
        if (old == null || old != single) {
            setDirty();
        }
    }

    void remove(UUID observer) {
        if (oneWay.remove(observer) != null) {
            setDirty();
        }
    }

    /**
     * {@code listener} (the leading end of a moving train's, see TrainTractionMixin) that also notes the detectors it
     * goes over the way they count: Create's own observers do not tell the direction.
     */
    public static IEdgePointListener noting(Train train, IEdgePointListener listener) {
        return (distance, point) -> {
            frontPassed(train, point.getFirst(), point.getSecond().getSecond());
            return listener.test(distance, point);
        };
    }

    private static void frontPassed(Train train, TrackEdgePoint point, TrackNode heading) {
        MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null && point instanceof TrackObserver && get(server).detects(point, heading)) {
            PASSED.put(train.id, (long) server.getTickCount());
        }
    }

    /** The server tick {@code train} last went over a detector that counts for it ({@link Long#MIN_VALUE}: not since loaded). */
    public static long lastPassed(UUID train) {
        return PASSED.getOrDefault(train, Long.MIN_VALUE);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        // trains gone (or never looked at by the broadcasts) do not keep their mark
        PASSED.keySet().retainAll(Create.RAILWAYS.trains.keySet());
    }

    private static TrainSignals load(CompoundTag tag, HolderLookup.Provider registries) {
        TrainSignals signals = new TrainSignals();
        for (Tag entry : tag.getList("Detectors", Tag.TAG_COMPOUND)) {
            CompoundTag detector = (CompoundTag) entry;
            if (detector.hasUUID("Observer")) {
                // before 0.1.106 a detector had a channel and no direction: it stays two-way
                signals.oneWay.put(detector.getUUID("Observer"), detector.getBoolean("OneWay"));
            }
        }
        return signals;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag detectors = new ListTag();
        oneWay.forEach((observer, single) -> {
            CompoundTag detector = new CompoundTag();
            detector.putUUID("Observer", observer);
            detector.putBoolean("OneWay", single);
            detectors.add(detector);
        });
        tag.put("Detectors", detectors);
        return tag;
    }
}
