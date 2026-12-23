package net.createtraincontrol.announce;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.station.GlobalStation;
import de.mrjulsen.crn.api.core.RailwayBackendApi;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.createtraincontrol.compat.Mods;

/**
 * The station and platform a Create station block stands for: with Navigator, its station group and that block's
 * platform; without, the block's own name and no platform.
 */
final class StationNames {
    record Name(String station, String platform) { }

    private StationNames() { }

    /** Navigator's names, by the Create station name they cover. */
    static Map<String, Name> navigator() {
        Map<String, Name> out = new HashMap<>();
        if (Mods.NAVIGATOR && RailwayBackendApi.isActive()) {
            RailwayBackendApi.getAllStationTags().stream().sorted(Comparator.comparing(tag -> tag.getId())).forEach(tag ->
                tag.getAllStations().forEach((raw, info) -> out.putIfAbsent(raw,
                    new Name(tag.getTagName().get(), info == null || info.platform() == null ? "" : info.platform().strip()))));
        }
        return out;
    }

    /** Whether a speaker set to {@code station} and {@code platform} ("" for all) plays for a station block named {@code name}. */
    static boolean plays(String station, String platform, Name name) {
        return !station.isEmpty() && name.station().equals(station) && (platform.isEmpty() || platform.equals(name.platform()));
    }

    static Name of(GlobalStation station, Map<String, Name> navigator) {
        return navigator.getOrDefault(station.name, new Name(station.name, ""));
    }

    static List<GlobalStation> stations() {
        List<GlobalStation> out = new ArrayList<>();
        Create.RAILWAYS.trackNetworks.values().forEach(graph -> out.addAll(graph.getPoints(EdgePointType.STATION)));
        return out;
    }

    /** Every station and platform, sorted, each once: what a platform speaker can be set to. */
    static List<Name> all() {
        Map<String, Name> navigator = navigator();
        Set<Name> out = new LinkedHashSet<>();
        stations().stream().map(station -> of(station, navigator))
            .sorted(Comparator.comparing(Name::station).thenComparing(Name::platform)).forEach(out::add);
        return List.copyOf(out);
    }
}
