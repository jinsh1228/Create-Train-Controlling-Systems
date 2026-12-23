package net.createtraincontrol.displayboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDisplaySources;
import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.api.registry.CreateBuiltInRegistries;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlock;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;

import net.createtraincontrol.registry.CTDisplays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * The information display of the microcomputer: reads the blocks registered with the info link tool through their Create
 * display sources, as a Display Link would, without a link in the world. One input with a known measurement is drawn as a dashboard.
 */
public final class MicroBoard {
    public static final int MAX_ROWS = 16;
    private static final int MAX_LINE_JSON = 384;

    private final Map<BlockPos, MicroMeasurements.History> histories = new HashMap<>();

    /** Sources a microcomputer shows; the dispatch panel fills a whole display board and is not one of them. */
    public static boolean accepts(DisplaySource source) {
        return source != null && source != CTDisplays.RAIL_DISPATCH.get();
    }

    /** The source a registered block would offer a Display Link, or null when it offers none the microcomputer shows. */
    public static DisplaySource sourceOf(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) {
            return null;
        }
        for (var source : DisplaySource.getAll(level, pos)) {
            if (accepts(source)) {
                return source;
            }
        }
        return null;
    }

    /** Whether the info link tool can register this block as an input of a microcomputer: any block a Display Link could read. */
    public static boolean readable(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && !DisplaySource.getAll(level, pos).isEmpty();
    }

    /** A Display Link that is never placed, attached to the top of the source, so display sources can read the source block. */
    static DisplayLinkContext context(ServerLevel level, BlockPos source, DisplaySource active) {
        var state = AllBlocks.DISPLAY_LINK.getDefaultState().setValue(DisplayLinkBlock.FACING, Direction.UP);
        var link = new DisplayLinkBlockEntity(AllBlockEntityTypes.DISPLAY_LINK.get(), source.above(), state);
        link.setLevel(level);
        link.activeSource = active;
        return new DisplayLinkContext(level, link);
    }

    /** Reads every input now. Server thread. */
    public View read(ServerLevel level, List<BlockPos> inputs) {
        histories.keySet().retainAll(inputs);
        var lines = new ArrayList<Component>();
        CompoundTag canvas = null;
        int shown = 0;
        for (var pos : inputs) {
            var source = sourceOf(level, pos);
            if (source == null) {
                continue;
            }
            shown++;
            var context = context(level, pos, source);
            List<Component> text;
            try {
                text = source == AllDisplaySources.TIME_OF_DAY.get() && !level.dimensionType().natural()
                    ? List.of(Component.literal("--:--"))
                    : source.provideText(context, new DisplayTargetStats(MAX_ROWS, 32, null)).stream()
                        .limit(MAX_ROWS).map(line -> safeLine(line, level.registryAccess())).toList();
            } catch (RuntimeException exception) {
                if (MicroMeasurements.FAILED_ADAPTERS.add(CreateBuiltInRegistries.DISPLAY_SOURCE.getKey(source))) {
                    LogUtils.getLogger().error("Microcomputer display source {} failed", CreateBuiltInRegistries.DISPLAY_SOURCE.getKey(source), exception);
                }
                continue;
            }
            for (var line : text) {
                if (lines.size() < MAX_ROWS) {
                    lines.add(line);
                }
            }
            canvas = shown == 1 ? sample(context, source, text, histories.computeIfAbsent(pos.immutable(), k -> new MicroMeasurements.History())) : null;
        }
        return new View(List.copyOf(lines), shown == 1 ? canvas : null);
    }

    private static Component safeLine(Component line, HolderLookup.Provider lookup) {
        String json = Component.Serializer.toJson(line, lookup);
        return json.length() <= MAX_LINE_JSON ? line.copy() : Component.literal(line.getString(96));
    }

    private static CompoundTag sample(DisplayLinkContext link, DisplaySource input, List<Component> lines,
                                                   MicroMeasurements.History history) {
        var source = CreateBuiltInRegistries.DISPLAY_SOURCE.getKey(input);
        if (source == null) {
            return null;
        }
        try {
            return MicroMeasurements.sample(link, lines, history);
        } catch (RuntimeException exception) {
            if (MicroMeasurements.FAILED_ADAPTERS.add(source)) {
                LogUtils.getLogger().error("Microcomputer display source {} failed", source, exception);
            }
            return null;
        }
    }

    /** What the information app shows: the text of the inputs, or a dashboard of the only input. */
    public record View(List<Component> lines, CompoundTag canvas) {
        public CompoundTag save(HolderLookup.Provider lookup) {
            var tag = new CompoundTag();
            if (canvas != null) {
                tag.put("Canvas", canvas);
            }
            var entries = new ListTag();
            for (var line : lines) {
                entries.add(StringTag.valueOf(Component.Serializer.toJson(line, lookup)));
            }
            tag.put("Lines", entries);
            return tag;
        }

        public static View load(CompoundTag tag, HolderLookup.Provider lookup) {
            var lines = new ArrayList<Component>();
            var entries = tag.getList("Lines", Tag.TAG_STRING);
            for (int i = 0; i < Math.min(MAX_ROWS, entries.size()); i++) {
                String json = entries.getString(i);
                Component line = json.length() <= MAX_LINE_JSON ? Component.Serializer.fromJson(json, lookup) : null;
                lines.add(line == null ? Component.empty() : line);
            }
            var canvas = tag.contains("Canvas", Tag.TAG_COMPOUND) ? tag.getCompound("Canvas") : null;
            return new View(List.copyOf(lines), canvas);
        }
    }
}
