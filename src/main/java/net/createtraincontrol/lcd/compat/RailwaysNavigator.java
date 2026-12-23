package net.createtraincontrol.lcd.compat;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import de.mrjulsen.crn.api.core.RailwayBackendApi;
import de.mrjulsen.mcdragonlib.util.time.DLTime;
import de.mrjulsen.mcdragonlib.util.time.DLTimeOfDay;
import de.mrjulsen.mcdragonlib.util.time.VanillaTimeSystem;
import net.createtraincontrol.compat.Mods;
import net.createtraincontrol.screen.ClockSnapshot;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** What the train LCD reads from Create Railways Navigator. An incompatible Navigator API is reported once. */
public final class RailwaysNavigator {
    private static boolean incompatible;
    private static boolean incompatibleClock;
    private static boolean incompatibleSections;

    private RailwaysNavigator() {}

    public static ClockSnapshot clock() {
        if (!Mods.NAVIGATOR || incompatibleClock) {
            return null;
        }
        try {
            return Access.clock();
        } catch (LinkageError error) {
            incompatibleClock = true;
            LogUtils.getLogger().warn("CTCS LCD cannot read the Navigator clock; using PC time", error);
            return null;
        }
    }

    /**
     * The train as Navigator tracks it: {@code service} (category), {@code line} and {@code destination}, the
     * terminus of the running section. A destination text set in the schedule is not read here: Navigator ties it
     * to a stop, and {@code ScheduleSigns} decides which stop counts for a running train.
     * Each member is JSON null while Navigator has no value, for example on a train without a schedule.
     */
    public static JsonObject train(UUID trainId) {
        if (Mods.NAVIGATOR && !incompatible) {
            try {
                return Access.train(trainId);
            } catch (LinkageError error) {
                incompatible = true;
                LogUtils.getLogger().warn("CTCS LCD needs the Create Railways Navigator 0.10 API for train lines and categories", error);
            }
        }
        return unknown();
    }

    /** For through schedules authored in Navigator, keyed by Create schedule entry, not station name. */
    public static Map<Integer, Integer> sectionColors(UUID trainId) {
        if (Mods.NAVIGATOR && !incompatibleSections) {
            try {
                return Access.sectionColors(trainId);
            } catch (LinkageError error) {
                LogUtils.getLogger().warn("Navigator journey sections unavailable", error);
                incompatibleSections = true;
            }
        }
        return Map.of();
    }

    public static JsonObject service(UUID trainId) {
        return train(trainId).get("service") instanceof JsonObject service ? service : null;
    }

    /** Opaque ARGB as {@code #rrggbbaa}; a fully transparent colour means "not set". */
    static String color(int argb) {
        return argb >>> 24 == 0 ? null : String.format(Locale.ROOT, "#%08x", (argb << 8) | (argb >>> 24));
    }

    private static JsonObject unknown() {
        JsonObject result = new JsonObject();
        result.add("service", JsonNull.INSTANCE);
        result.add("line", JsonNull.INSTANCE);
        result.add("destination", JsonNull.INSTANCE);
        return result;
    }

    private static final class Access {
        private static ClockSnapshot clock() {
            long ticks = RailwayBackendApi.getCurrentTime();
            var system = DLTime.defaultTimeSystem();
            var time = new DLTimeOfDay(DLTime.fromGameTicks(ticks, VanillaTimeSystem.INSTANCE), system);
            return new ClockSnapshot("createrailwaysnavigator", (int) time.getHourOfDay(system),
                    (int) time.getMinuteOfHour(system), (int) time.getSecondOfMinute(system), ticks, null);
        }

        private static Map<Integer, Integer> sectionColors(UUID trainId) {
            if (!RailwayBackendApi.isActive()) {
                return Map.of();
            }
            var journey = RailwayBackendApi.getJourney(trainId).orElse(null);
            if (journey == null || journey.sections().size() < 2) {
                return Map.of();
            }
            var colors = new HashMap<Integer, Integer>();
            for (var section : journey.sections()) {
                var line = section.line();
                if (!line.isKnown() || line.color() == null) {
                    continue;
                }
                // The shared stop belongs to the next section for departures, even on a loop.
                int count = section.stops().size() - (section.includesNextSectionStart() ? 1 : 0);
                for (int i = 0; i < count; i++) {
                    colors.put(section.stops().get(i).entryIndex(), line.color().getAsARGB());
                }
            }
            return colors;
        }

        private static JsonObject train(UUID trainId) {
            JsonObject result = unknown();
            if (!RailwayBackendApi.isActive()) return result;
            var train = RailwayBackendApi.getTrain(trainId).orElse(null);
            if (train == null) return result;
            var configured = net.createtraincontrol.train.dispatch.RailServices.sign(trainId);
            if (configured == null) {
                configured = net.createtraincontrol.train.dispatch.RailServices.upcoming(trainId, -1, train.category().id(), train.line().id());
            }
            var category = train.category();
            if (configured != null && configured.id() != null) {
                JsonObject service = new JsonObject();
                service.addProperty("source", "create_frontier_science");
                service.addProperty("id", configured.id().toString());
                service.addProperty("name", configured.name());
                service.addProperty("color", color(0xff000000 | configured.color()));
                result.add("service", service);
            } else if (category.isKnown()) {
                JsonObject service = new JsonObject();
                service.addProperty("source", "createrailwaysnavigator");
                service.addProperty("id", category.id().toString());
                service.addProperty("name", category.name());
                service.addProperty("color", color(category.toNbt().getInt("Color")));
                result.add("service", service);
            }
            var line = train.line();
            if (line.isKnown()) {
                JsonObject value = new JsonObject();
                value.addProperty("id", line.id().toString());
                value.addProperty("name", line.name());
                value.addProperty("color", line.color() == null ? null : color(line.color().getAsARGB()));
                result.add("line", value);
            }
            var destination = train.destination();
            if (configured != null && !configured.destination().isEmpty()) {
                JsonObject value = new JsonObject();
                value.addProperty("name", configured.destination());
                value.addProperty("label", configured.destination());
                value.add("platform", JsonNull.INSTANCE);
                value.addProperty("custom", false);
                result.add("destination", value);
            } else if (destination.isKnown()) {
                JsonObject value = new JsonObject();
                value.addProperty("name", destination.name());
                value.addProperty("label", destination.displayName());
                value.addProperty("platform", destination.hasPlatform() ? destination.platform() : null);
                value.addProperty("custom", false);
                result.add("destination", value);
            }
            return result;
        }
    }
}
