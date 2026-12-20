package net.createtraincontrol.train.dispatch;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

final class DispatchData extends SavedData {
    private static final Factory<DispatchData> FACTORY = new Factory<>(DispatchData::new, DispatchData::load);
    final Map<UUID, Line> lines = new HashMap<>();
    final Map<UUID, Double> spacing = new java.util.concurrent.ConcurrentHashMap<>();

    /** The line whose computer runs the shared plans of the route: a powered enabled one first, then the lowest id. */
    Line controller(UUID route) {
        if (route == null) {
            return null;
        }
        Line best = null;
        for (var line : lines.values()) {
            if (route.equals(line.route) && (best == null || rank(line) > rank(best)
                    || rank(line) == rank(best) && line.computer.compareTo(best.computer) < 0)) {
                best = line;
            }
        }
        return best;
    }

    private static int rank(Line line) {
        return (line.enabled ? 2 : 0) + (line.enabled && line.powered ? 1 : 0);
    }

    /** Takes the shared targets of the route from another computer on it, when there is one. */
    void adoptTargets(Line line) {
        for (var other : lines.values()) {
            if (other != line && line.route != null && line.route.equals(other.route)) {
                copyTargets(other, line);
                return;
            }
        }
    }

    /** Copies the targets of the line to every other computer on the same route. */
    void shareTargets(Line line) {
        for (var other : lines.values()) {
            if (other != line && line.route != null && line.route.equals(other.route)) {
                copyTargets(line, other);
            }
        }
    }

    private static void copyTargets(Line from, Line to) {
        to.interval = from.interval;
        to.defaultDwell = from.defaultDwell;
        to.dwell.clear();
        to.dwell.putAll(from.dwell);
    }

    static DispatchData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "cfs_rail_dispatch");
    }

    record Display(BlockPos board, DispatchLayout.View view) {}

    static final class Line {
        // A rack has one stable dispatch identity per route. Its original line keeps the rack UUID.
        UUID rack;
        final Map<Display, UUID> selections = new HashMap<>();
        final UUID computer, owner;
        final String dimension;
        final BlockPos pos;
        UUID route;
        boolean admin, enabled, stopped;
        volatile boolean powered;
        int interval = 120;
        /** Target stop time in seconds at every station without its own setting. */
        int defaultDwell;
        /** Station overrides of the target stop time in seconds, by call key. */
        final Map<String, Integer> dwell = new HashMap<>();
        final Set<UUID> held = new HashSet<>();
        final Set<UUID> suspended = new HashSet<>();
        /** Trains released one by one while the whole line is held (D24); cleared when the whole line is released. */
        final Set<UUID> released = new HashSet<>();
        final Set<UUID> closedBlocks = new HashSet<>();

        Line(UUID computer, UUID owner, String dimension, BlockPos pos) {
            this.computer = computer;
            this.rack = computer;
            this.owner = owner;
            this.dimension = dimension;
            this.pos = pos.immutable();
        }

        /** Whether the train is held, by the whole line (less the trains released one by one) or on its own. */
        boolean holds(UUID train) {
            return stopped && !released.contains(train) || held.contains(train);
        }

        int dwellOverride(LineDispatch.Call call) {
            return dwell.getOrDefault(call.key(), dwell.getOrDefault(call.legacyScheduled(), dwell.getOrDefault(call.legacyLive(), -1)));
        }

        int dwellFor(LineDispatch.Call call) {
            int override = dwellOverride(call);
            return override < 0 ? defaultDwell : override;
        }

        boolean migrateDwell(LineDispatch.Call call) {
            if (dwell.containsKey(call.key())) {
                return false;
            }
            int override = dwellOverride(call);
            if (override < 0) {
                return false;
            }
            clearDwell(call);
            dwell.put(call.key(), override);
            return true;
        }

        void clearDwell(LineDispatch.Call call) {
            dwell.remove(call.key());
            dwell.remove(call.legacyScheduled());
            dwell.remove(call.legacyLive());
        }
    }

    static DispatchData load(CompoundTag root, HolderLookup.Provider lookup) {
        var data = new DispatchData();
        for (Tag value : root.getList("Spacing", Tag.TAG_COMPOUND)) {
            var delay = (CompoundTag) value;
            double ticks = delay.getDouble("Ticks");
            if (delay.hasUUID("Train") && Double.isFinite(ticks) && ticks > 0) {
                data.spacing.put(delay.getUUID("Train"), ticks);
            }
        }
        for (Tag value : root.getList("Lines", Tag.TAG_COMPOUND)) {
            if (!(value instanceof CompoundTag tag) || !tag.hasUUID("Computer") || !tag.hasUUID("Owner")) {
                continue;
            }
            var line = new Line(tag.getUUID("Computer"), tag.getUUID("Owner"), tag.getString("Dimension"), BlockPos.of(tag.getLong("Pos")));
            if (tag.hasUUID("Rack")) {
                line.rack = tag.getUUID("Rack");
            }
            for (Tag item : tag.getList("Displays", Tag.TAG_COMPOUND)) {
                var display = (CompoundTag) item;
                if (display.hasUUID("Route") && display.contains("Board", Tag.TAG_LONG)) {
                    line.selections.put(new Display(BlockPos.of(display.getLong("Board")),
                        DispatchLayout.View.of(display.getInt("View"))), display.getUUID("Route"));
                }
            }
            line.route = tag.hasUUID("Route") ? tag.getUUID("Route") : null;
            line.admin = tag.getBoolean("Admin");
            line.enabled = tag.getBoolean("Enabled");
            line.stopped = tag.getBoolean("Stopped");
            line.interval = Math.clamp(tag.getInt("Interval"), 15, 900);
            line.defaultDwell = Math.clamp(tag.getInt("DefaultDwell"), 0, 300);
            CompoundTag dwell = tag.getCompound("Dwell");
            for (String key : dwell.getAllKeys()) {
                line.dwell.put(key, Math.clamp(dwell.getInt(key), 0, 300));
            }
            for (Tag element : tag.getList("Held", Tag.TAG_COMPOUND)) {
                if (element instanceof CompoundTag train && train.hasUUID("Id")) {
                    line.held.add(train.getUUID("Id"));
                }
            }
            for (Tag element : tag.getList("Suspended", Tag.TAG_COMPOUND)) {
                if (element instanceof CompoundTag train && train.hasUUID("Id")) {
                    line.suspended.add(train.getUUID("Id"));
                }
            }
            for (Tag element : tag.getList("Released", Tag.TAG_COMPOUND)) {
                if (line.stopped && element instanceof CompoundTag train && train.hasUUID("Id")) {
                    line.released.add(train.getUUID("Id"));
                }
            }
            for (Tag element : tag.getList("ClosedBlocks", Tag.TAG_COMPOUND)) {
                if (element instanceof CompoundTag block && block.hasUUID("Id") && line.closedBlocks.size() < 256) {
                    line.closedBlocks.add(block.getUUID("Id"));
                }
            }
            data.lines.put(line.computer, line);
        }
        // Older saves kept the targets per computer; every computer on a route now shows those of its controller.
        data.lines.values().stream().map(line -> line.route).filter(java.util.Objects::nonNull).distinct().toList()
            .forEach(route -> data.shareTargets(data.controller(route)));
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        ListTag entries = new ListTag();
        for (Line line : lines.values()) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Computer", line.computer);
            tag.putUUID("Owner", line.owner);
            if (!line.rack.equals(line.computer)) {
                tag.putUUID("Rack", line.rack);
            }
            if (!line.selections.isEmpty()) {
                var displays = new ListTag();
                line.selections.forEach((key, route) -> {
                    var display = new CompoundTag();
                    display.putLong("Board", key.board().asLong());
                    display.putInt("View", key.view().ordinal());
                    display.putUUID("Route", route);
                    displays.add(display);
                });
                tag.put("Displays", displays);
            }
            tag.putString("Dimension", line.dimension);
            tag.putLong("Pos", line.pos.asLong());
            if (line.route != null) {
                tag.putUUID("Route", line.route);
            }
            tag.putBoolean("Admin", line.admin);
            tag.putBoolean("Enabled", line.enabled);
            tag.putBoolean("Stopped", line.stopped);
            tag.putInt("Interval", line.interval);
            tag.putInt("DefaultDwell", line.defaultDwell);
            CompoundTag dwell = new CompoundTag();
            line.dwell.forEach(dwell::putInt);
            tag.put("Dwell", dwell);
            ListTag held = new ListTag();
            for (UUID id : line.held) {
                CompoundTag train = new CompoundTag();
                train.putUUID("Id", id);
                held.add(train);
            }
            tag.put("Held", held);
            ListTag suspended = new ListTag();
            for (UUID id : line.suspended) {
                CompoundTag train = new CompoundTag();
                train.putUUID("Id", id);
                suspended.add(train);
            }
            tag.put("Suspended", suspended);
            ListTag released = new ListTag();
            for (UUID id : line.released) {
                CompoundTag train = new CompoundTag();
                train.putUUID("Id", id);
                released.add(train);
            }
            tag.put("Released", released);
            ListTag closed = new ListTag();
            for (UUID id : line.closedBlocks) {
                var block = new CompoundTag();
                block.putUUID("Id", id);
                closed.add(block);
            }
            tag.put("ClosedBlocks", closed);
            entries.add(tag);
        }
        root.put("Lines", entries);
        ListTag delays = new ListTag();
        spacing.forEach((train, ticks) -> {
            var delay = new CompoundTag();
            delay.putUUID("Train", train);
            delay.putDouble("Ticks", ticks);
            delays.add(delay);
        });
        root.put("Spacing", delays);
        return root;
    }
}
