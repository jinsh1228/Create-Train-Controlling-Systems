package net.createtraincontrol.lcd.train;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.foundation.utility.AdventureUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import net.createtraincontrol.lcd.network.StationPayloads;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Kanji, hiragana and English spellings of Create station names, entered in the station block's screen. They belong to
 * the name, as Create schedules and Railways Navigator address stations by name: platforms sharing a name share them.
 */
public final class StationNames extends SavedData {
    /** Longest spelling, in code points. */
    public static final int MAX_LENGTH = 64;
    /** Same reach as Create's own station settings packet. */
    private static final int RANGE = 20;
    private final Map<String, Spellings> names = new HashMap<>();

    public record Spellings(String kanji, String kana, String en) {
        public static final Spellings NONE = new Spellings("", "", "");

        /** Trims each spelling; null when one is too long or holds a control character. */
        public static Spellings clean(String kanji, String kana, String en) {
            var result = new Spellings(kanji.strip(), kana.strip(), en.strip());
            for (String text : new String[] {result.kanji, result.kana, result.en}) {
                if (text.codePointCount(0, text.length()) > MAX_LENGTH || text.codePoints().anyMatch(Character::isISOControl)) {
                    return null;
                }
            }
            return result;
        }

        public boolean isEmpty() {
            return kanji.isEmpty() && kana.isEmpty() && en.isEmpty();
        }

        /** {@code {kanji, kana, en}} with JSON null for a spelling that was not entered. */
        public JsonObject json() {
            JsonObject result = new JsonObject();
            result.addProperty("kanji", kanji.isEmpty() ? null : kanji);
            result.addProperty("kana", kana.isEmpty() ? null : kana);
            result.addProperty("en", en.isEmpty() ? null : en);
            return result;
        }
    }

    public static StationNames get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(StationNames::new, StationNames::load), "create_frontier_science_lcd_station_names");
    }

    /** The spellings of a Create station name; {@link Spellings#NONE} for a name without any. */
    public Spellings of(String station) {
        return station == null ? Spellings.NONE : names.getOrDefault(station, Spellings.NONE);
    }

    /** Every Create station name with a spelling. */
    public Map<String, Spellings> all() {
        return java.util.Collections.unmodifiableMap(names);
    }

    public void set(String station, Spellings spellings) {
        if (spellings.isEmpty() ? names.remove(station) != null : !spellings.equals(names.put(station, spellings))) {
            setDirty();
        }
    }

    /** Forgets names no station carries any more, such as the old name of a renamed station. */
    public void prune() {
        if (names.isEmpty()) {
            return;
        }
        Set<String> stations = new HashSet<>();
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var station : graph.getPoints(EdgePointType.STATION)) {
                stations.add(station.name);
            }
        }
        // Without a single station the railway data may not be there at all; keep what was entered.
        if (!stations.isEmpty() && names.keySet().retainAll(stations)) {
            setDirty();
        }
    }

    private static GlobalStation station(ServerPlayer player, BlockPos pos) {
        var level = player.level();
        if (!level.isLoaded(pos) || !player.canInteractWithBlock(pos, RANGE)) {
            return null;
        }
        return level.getBlockEntity(pos) instanceof StationBlockEntity block ? block.getStation() : null;
    }

    public static void request(ServerPlayer player, StationPayloads.NamesRequest request) {
        var station = station(player, request.pos());
        if (station == null) {
            return;
        }
        var spellings = get(player.server).of(station.name);
        PacketDistributor.sendToPlayer(player,
                new StationPayloads.Names(request.pos(), spellings.kanji(), spellings.kana(), spellings.en()));
    }

    /** Who may rename the station in Create may also set its spellings. */
    public static void save(ServerPlayer player, StationPayloads.SetNames request) {
        if (player.isSpectator() || AdventureUtil.isAdventure(player)) {
            return;
        }
        var station = station(player, request.pos());
        var spellings = Spellings.clean(request.kanji(), request.kana(), request.en());
        if (station == null || spellings == null) {
            return;
        }
        get(player.server).accept(station.name, spellings, request.edited());
    }

    /**
     * What a closed station screen showed. A screen closed without typing still carries its spellings over to a new
     * station name, but never replaces the ones that name already has (another platform of the same station).
     */
    public void accept(String station, Spellings spellings, boolean edited) {
        if (edited || of(station).isEmpty()) {
            set(station, spellings);
        }
    }

    public static StationNames load(CompoundTag tag, HolderLookup.Provider registries) {
        StationNames data = new StationNames();
        for (Tag entry : tag.getList("Stations", Tag.TAG_COMPOUND)) {
            CompoundTag station = (CompoundTag) entry;
            var spellings = Spellings.clean(station.getString("Kanji"), station.getString("Kana"), station.getString("En"));
            if (spellings != null && !spellings.isEmpty() && !station.getString("Name").isEmpty()) {
                data.names.put(station.getString("Name"), spellings);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag stations = new ListTag();
        names.forEach((name, spellings) -> {
            CompoundTag station = new CompoundTag();
            station.putString("Name", name);
            station.putString("Kanji", spellings.kanji());
            station.putString("Kana", spellings.kana());
            station.putString("En", spellings.en());
            stations.add(station);
        });
        tag.put("Stations", stations);
        return tag;
    }
}
