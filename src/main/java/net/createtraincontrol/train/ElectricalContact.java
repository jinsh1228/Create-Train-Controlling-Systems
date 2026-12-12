package net.createtraincontrol.train;

import net.createtraincontrol.CreateTrainControl;

import java.util.HashSet;
import java.util.function.LongConsumer;

import com.george_vi.electroenergetics.CEEMobEffects;
import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.events.FinishElectricSimulationEvent;
import com.george_vi.electroenergetics.foundation.QuadraticWireHelper;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNodeConnection;
import com.george_vi.electroenergetics.foundation.nodes.Node;
import com.george_vi.electroenergetics.simulation.SimulationResults;
import com.george_vi.electroenergetics.simulation.infrastructure.CatenaryConnectionData;
import com.george_vi.electroenergetics.simulation.infrastructure.ConnectionEntry;
import net.createfrontier.CreateFrontier;
import net.createfrontier.mixin.WireSimulationStateAccessor;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ElectricalContact {
    private static final ResourceKey<DamageType> SHOCK = ResourceKey.create(Registries.DAMAGE_TYPE, CreateTrainControl.location("electrical_contact"));
    private static final double VOLTS_PER_DAMAGE = 50;

    private ElectricalContact() { }

    public static void finishSimulation(FinishElectricSimulationEvent event) {
        if (!CEEConfigs.server().enableElectrocution.get()) {
            return;
        }
        var rails = MonorailContacts.forResult(event.level, event.results);
        var wires = event.sd.wireSimulationState;
        // The completed solve predates any wiring changes that occurred during the world tick.
        if (((WireSimulationStateAccessor)wires).frontier$hasPendingWireChanges()) {
            return;
        }
        if (rails == null && wires.getAllConnectionEntries().isEmpty()) {
            return;
        }
        DamageSource source = null;
        for (var entity : event.level.getAllEntities()) {
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.hasEffect(CEEMobEffects.DIELECTRIC)
                    || living instanceof Player player && (player.isCreative() || player.isSpectator())) {
                continue;
            }
            AABB bounds = living.getBoundingBox();
            var nearby = new HashSet<InWorldNodeConnection>();
            double[] voltage = {0};
            // CEE indexes sampled wire points. Include the adjacent section when a span grazes a section boundary.
            forSections(bounds.inflate(.5), section -> {
                if (rails != null) {
                    voltage[0] = Math.max(voltage[0], rails.voltageAt(section, bounds, event.results));
                }
                for (var connection : wires.getConnectionsInSection(section).entrySet()) {
                    if (nearby.add(connection.getKey())) {
                        voltage[0] = Math.max(voltage[0], wireVoltage(event.results, connection.getKey(), connection.getValue(), bounds));
                    }
                }
            });
            if (voltage[0] >= VOLTS_PER_DAMAGE && Double.isFinite(voltage[0])) {
                if (source == null) {
                    source = new DamageSource(event.level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(SHOCK));
                }
                living.hurt(source, (float)Math.min(200, voltage[0] / VOLTS_PER_DAMAGE));
            }
        }
    }

    private static double wireVoltage(SimulationResults results, InWorldNodeConnection connection, ConnectionEntry wire, AABB bounds) {
        var type = wire.wireData.wireType();
        if (type.isDecorative() || !bounds.intersects(wire.bb)) {
            return 0;
        }
        Vec3 hit = wireContact(wire, bounds.inflate(type.getThickness() * .5 + .01));
        if (hit == null) {
            return 0;
        }
        double at = progress(wire.pos1, wire.pos2, hit);
        Node before = connection.node1();
        Node after = connection.node2();
        double start = 0, end = 1;
        for (var cut : wire.cuts) {
            if (!cut.handle().valid()) {
                continue;
            }
            if (cut.point() <= at && cut.point() >= start) {
                start = cut.point();
                before = cut.node();
            } else if (cut.point() > at && cut.point() < end) {
                end = cut.point();
                after = cut.node();
            }
        }
        double fraction = end > start ? (at - start) / (end - start) : 0;
        double voltage = Math.abs(Mth.lerp(fraction, results.getVoltageAt(before), results.getVoltageAt(after)));
        return Double.isFinite(voltage) && voltage > type.maxInsulationVoltage() ? voltage : 0;
    }

    private static Vec3 wireContact(ConnectionEntry wire, AABB bounds) {
        if (wire.wireData instanceof CatenaryConnectionData catenary) {
            Vec3 lower = contact(bounds, wire.pos1, wire.pos2);
            if (lower != null || catenary.isLow) {
                return lower;
            }
            // Match the two catenary runs and their hangers without treating interleaved samples as one zigzag cable.
            Vec3 topStart = wire.pos1.add(0, 1.5, 0);
            Vec3 topEnd = wire.pos2.add(0, 1.5, 0);
            float sag = (float)(17.5 / topStart.distanceTo(topEnd));
            var points = QuadraticWireHelper.cablePoints(topStart, topEnd, sag, 4);
            for (int i = 0; i < points.size(); i++) {
                Vec3 point = points.get(i);
                boolean last = i == points.size() - 1;
                Vec3 hit = contact(bounds, point, last ? topEnd : points.get(i + 1));
                if (hit != null) {
                    return hit;
                }
                if (i > 0 && (!last || point.distanceToSqr(topEnd) >= 1.3)) {
                    Vec3 bottom = wire.pos1.lerp(wire.pos2, progress(wire.pos1, wire.pos2, point));
                    hit = contact(bounds, point, bottom);
                    if (hit != null) {
                        return hit;
                    }
                }
            }
            return null;
        }
        Vec3 previous = wire.pos1;
        for (var point : wire.points) {
            Vec3 hit = contact(bounds, previous, point);
            if (hit != null) {
                return hit;
            }
            previous = point;
        }
        return contact(bounds, previous, wire.pos2);
    }

    private static Vec3 contact(AABB bounds, Vec3 from, Vec3 to) {
        return bounds.contains(from) ? from : bounds.clip(from, to).orElse(null);
    }

    private static double progress(Vec3 from, Vec3 to, Vec3 position) {
        Vec3 delta = to.subtract(from);
        double horizontal = delta.horizontalDistanceSqr();
        if (horizontal > 1e-8) {
            return Math.clamp(((position.x - from.x) * delta.x + (position.z - from.z) * delta.z) / horizontal, 0, 1);
        }
        return delta.y == 0 ? 0 : Math.clamp((position.y - from.y) / delta.y, 0, 1);
    }

    static void forSections(AABB bounds, LongConsumer action) {
        for (int x = SectionPos.posToSectionCoord(bounds.minX); x <= SectionPos.posToSectionCoord(bounds.maxX); x++) {
            for (int y = SectionPos.posToSectionCoord(bounds.minY); y <= SectionPos.posToSectionCoord(bounds.maxY); y++) {
                for (int z = SectionPos.posToSectionCoord(bounds.minZ); z <= SectionPos.posToSectionCoord(bounds.maxZ); z++) {
                    action.accept(SectionPos.asLong(x, y, z));
                }
            }
        }
    }
}
