package net.createtraincontrol.train;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.george_vi.electroenergetics.events.AddToElectricGraphEvent;
import com.george_vi.electroenergetics.simulation.CircuitBuilder;
import com.george_vi.electroenergetics.simulation.SimulationResults;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class MonorailContacts {
    private static final double TOUCH_MARGIN = .015;
    private static final Map<ServerLevel, MonorailContacts> LEVELS = new HashMap<>();

    record Rail(TrackGraph graph, List<MonorailPower.VoltageTap> taps) {
        double voltage(SimulationResults results, double fraction) {
            var previous = taps.getFirst();
            for (int i = 1; i < taps.size(); i++) {
                var next = taps.get(i);
                if (fraction <= next.fraction()) {
                    double first = results.getVoltageAt(previous.supply(), previous.returnPath());
                    double last = results.getVoltageAt(next.supply(), next.returnPath());
                    double span = next.fraction() - previous.fraction();
                    double voltage = Math.abs(span > 0 ? Mth.lerp((fraction - previous.fraction()) / span, first, last) : last);
                    return Double.isFinite(voltage) ? voltage : 0;
                }
                previous = next;
            }
            return 0;
        }
    }

    private record Beam(TrackEdge edge, Vec3 start, Vec3 axis, Vec3 side, Vec3 up, double length,
                        double from, double to, boolean curve) {
        double contact(AABB hitbox) {
            Vec3 relative = hitbox.getCenter().subtract(start);
            double along = relative.dot(axis);
            double reach = radius(hitbox, axis);
            if (along + reach < -TOUCH_MARGIN || along - reach > length + TOUCH_MARGIN) {
                return -1;
            }
            double across = Math.abs(relative.dot(side)) - radius(hitbox, side);
            double height = relative.dot(up);
            double vertical = radius(hitbox, up);
            double width = curve ? .25 : .5;
            double bottom = curve ? .125 : 0;
            double top = curve ? .875 : 1;
            if (across > width + TOUCH_MARGIN || height + vertical < bottom - TOUCH_MARGIN || height - vertical > top + TOUCH_MARGIN) {
                return -1;
            }
            // The web is narrower than the running surfaces of the beam.
            double web = curve ? .125 : .375;
            double flange = curve ? .125 : 3d / 16;
            if (across > web + TOUCH_MARGIN && height - vertical > bottom + flange + TOUCH_MARGIN
                    && height + vertical < top - flange - TOUCH_MARGIN) {
                return -1;
            }
            return Mth.lerp(Math.clamp(along / length, 0, 1), from, to);
        }

        private static double radius(AABB box, Vec3 axis) {
            return (Math.abs(axis.x) * box.getXsize() + Math.abs(axis.y) * box.getYsize()
                + Math.abs(axis.z) * box.getZsize()) * .5;
        }
    }

    private CircuitBuilder circuit;
    private Map<TrackEdge, Rail> rails = Map.of();
    private final Map<Long, List<Beam>> beamsBySection = new HashMap<>();

    static void update(AddToElectricGraphEvent event, Map<TrackEdge, Rail> rails) {
        if (rails.isEmpty()) {
            clear(event.level);
            return;
        }
        var contacts = LEVELS.computeIfAbsent(event.level, ignored -> new MonorailContacts());
        if (!contacts.rails.keySet().equals(rails.keySet())) {
            contacts.beamsBySection.clear();
            rails.forEach(contacts::index);
        }
        contacts.circuit = event.builder;
        contacts.rails = rails;
    }

    static MonorailContacts forResult(ServerLevel level, SimulationResults results) {
        var contacts = LEVELS.get(level);
        return contacts != null && contacts.circuit == results.circuitBuilder ? contacts : null;
    }

    static void clear(ServerLevel level) {
        LEVELS.remove(level);
    }

    static void clear() {
        LEVELS.clear();
    }

    private void index(TrackEdge edge, Rail rail) {
        // Short pieces keep the section index local for both long straight lines and curves.
        int pieces = Math.max(1, Mth.ceil(edge.getLength() / (edge.isTurn() ? .5 : 8)));
        Vec3 start = edge.getPosition(rail.graph(), 0);
        for (int i = 0; i < pieces; i++) {
            double to = (i + 1d) / pieces;
            Vec3 end = edge.getPosition(rail.graph(), to);
            Vec3 delta = end.subtract(start);
            if (delta.horizontalDistanceSqr() > 1e-8) {
                Vec3 axis = delta.normalize();
                Vec3 side = new Vec3(-axis.z, 0, axis.x).normalize();
                var beam = new Beam(edge, start, axis, side, side.cross(axis), delta.length(), (double)i / pieces, to, edge.isTurn());
                ElectricalContact.forSections(new AABB(start, end).inflate(1.05),
                    section -> beamsBySection.computeIfAbsent(section, ignored -> new ArrayList<>()).add(beam));
            }
            start = end;
        }
    }

    double voltageAt(long section, AABB bounds, SimulationResults results) {
        double voltage = 0;
        for (var beam : beamsBySection.getOrDefault(section, List.of())) {
            double at = beam.contact(bounds);
            if (at >= 0) {
                voltage = Math.max(voltage, rails.get(beam.edge()).voltage(results, at));
            }
        }
        return voltage;
    }
}
