package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTItems;
import net.createtraincontrol.registry.CTWires;

import java.util.List;
import java.util.Set;
import com.george_vi.electroenergetics.CEEWireTypes;
import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.foundation.QuadraticWireHelper;
import com.george_vi.electroenergetics.foundation.nodes.AttachedNode;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNodeConnection;
import com.george_vi.electroenergetics.simulation.CircuitBuilder;
import com.george_vi.electroenergetics.simulation.SimulationResults;
import com.george_vi.electroenergetics.simulation.infrastructure.ConnectionEntry;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.george_vi.electroenergetics.simulation.infrastructure.WireData;
import com.george_vi.electroenergetics.simulation.infrastructure.WireSimulationState;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSWires;
import net.createtraincontrol.train.HighCapacityCatenary;
import net.createtraincontrol.train.TractionWireLifetime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class HighCapacityWireGameTests {
    @GameTest(template = "test_empty", timeoutTicks = 100)
    public static void contactUsesSolvedVoltageOnTheSaggingWire(GameTestHelper h) {
        var level = h.getLevel();
        var source = h.absolutePos(new BlockPos(1, 3, 1));
        var bareEnd = h.absolutePos(new BlockPos(7, 3, 1));
        var insulatedEnd = h.absolutePos(new BlockPos(7, 3, 6));
        var connector = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "connector"));
        var batteryBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery"));
        level.setBlockAndUpdate(source, batteryBlock.defaultBlockState());
        level.setBlockAndUpdate(bareEnd, connector.defaultBlockState());
        level.setBlockAndUpdate(insulatedEnd, connector.defaultBlockState());
        h.runAfterDelay(15, () -> {
            var circuit = InfrastructureSavedData.load(level);
            var supply = new InWorldNode(1, source);
            var bare = new InWorldNodeConnection(supply, new InWorldNode(0, bareEnd));
            var insulated = new InWorldNodeConnection(supply, new InWorldNode(0, insulatedEnd));
            var bareData = WireData.ofLength(CTWires.HIGH_CAPACITY.get(), 6);
            var insulatedData = WireData.ofLength(CEEWireTypes.STANDARD.get(), 8);
            circuit.connect(bare.node1(), bare.node2(), bareData);
            circuit.connect(insulated.node1(), insulated.node2(), insulatedData);
            var entry = circuit.wireSimulationState.getConnection(bare);
            var insulatedEntry = circuit.wireSimulationState.getConnection(insulated);
            Vec3 mid = QuadraticWireHelper.posAt(entry.pos1, entry.pos2, .5f, bareData.getSag(entry.pos1.distanceTo(entry.pos2)));
            Vec3 insulatedMid = QuadraticWireHelper.posAt(insulatedEntry.pos1, insulatedEntry.pos2, .5f,
                insulatedData.getSag(insulatedEntry.pos1.distanceTo(insulatedEntry.pos2)));
            var touching = h.spawn(EntityType.PIG, new BlockPos(4, 2, 1));
            var offWire = h.spawn(EntityType.PIG, new BlockPos(4, 2, 1));
            var protectedByInsulation = h.spawn(EntityType.PIG, new BlockPos(4, 2, 4));
            var dielectric = h.spawn(EntityType.PIG, new BlockPos(3, 2, 1));
            var death = h.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
            for (var pig : List.of(touching, offWire, protectedByInsulation, dielectric, death)) {
                pig.setNoAi(true);
                pig.setNoGravity(true);
                pig.noPhysics = true;
                pig.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(20);
                pig.setHealth(20);
            }
            Vec3 contact = mid.add(0, -.4, 0);
            touching.setPos(contact);
            offWire.setPos(contact.add(0, 0, -1.1));
            protectedByInsulation.setPos(insulatedMid.add(0, -.4, 0));
            dielectric.setPos(contact);
            dielectric.addEffect(new net.minecraft.world.effect.MobEffectInstance(com.george_vi.electroenergetics.CEEMobEffects.DIELECTRIC, 100));
            var battery = DevicesSavedData.load(level).getDevice(source, CreativeBatteryDevice.class);
            battery.voltage = 0;
            battery.acFrequency = 0;
            h.runAfterDelay(8, () -> {
                h.assertTrue(touching.getHealth() == 20, "An unpowered bare wire does no damage");
                battery.voltage = 300;
            });
            h.runAfterDelay(16, () -> {
                h.assertTrue(touching.isAlive() && Math.abs(touching.getHealth() - 14) < .1, "300 V gives one 6-point shock without a load or grounded victim");
                h.assertTrue(offWire.getHealth() == 20 && protectedByInsulation.getHealth() == 20 && dielectric.getHealth() == 20,
                    "Nearby air, rated insulation, and dielectric protection do not cause damage");
                death.setPos(contact);
                battery.voltage = 1500;
            });
            h.runAfterDelay(25, () -> {
                h.assertFalse(death.isAlive(), "An exposed 1500 V conductor kills a full-health entity on contact");
                h.assertTrue(dielectric.getHealth() == 20, "The dielectric effect also protects against high voltage");
                circuit.removeConnectionNoDrops(bare);
                dielectric.removeAllEffects();
                touching.discard();
                battery.voltage = insulatedData.wireType().maxInsulationVoltage() + 1000;
            });
            h.runAfterDelay(35, () -> {
                h.assertTrue(dielectric.getHealth() == 20, "Removing the live wire immediately removes the hazard");
                h.assertFalse(protectedByInsulation.isAlive(), "The same insulated wire shocks above its configured insulation rating");
                circuit.removeConnectionNoDrops(insulated);
                h.succeed();
            });
        });
    }

    @GameTest(template = "test_empty", timeoutTicks = 60)
    public static void bothCatenaryRunsCanShockOnContact(GameTestHelper h) {
        var level = h.getLevel();
        var source = h.absolutePos(new BlockPos(1, 3, 1));
        var first = h.absolutePos(new BlockPos(1, 4, 6));
        var last = h.absolutePos(new BlockPos(7, 4, 6));
        var holder = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "catenary_holder"));
        var batteryBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery"));
        level.setBlockAndUpdate(source, batteryBlock.defaultBlockState());
        level.setBlockAndUpdate(first, holder.defaultBlockState());
        level.setBlockAndUpdate(last, holder.defaultBlockState());
        h.runAfterDelay(15, () -> {
            var sd = InfrastructureSavedData.load(level);
            var battery = DevicesSavedData.load(level).getDevice(source, CreativeBatteryDevice.class);
            battery.voltage = 300;
            battery.acFrequency = 0;
            var lead = new InWorldNodeConnection(new InWorldNode(1, source), new InWorldNode(0, first));
            sd.connect(lead.node1(), lead.node2(), CEEWireTypes.HEAVILY_INSULATED.get());
            sd.connectCatenary(first, last);
            Vec3 a = Vec3.atBottomCenterOf(first);
            Vec3 b = Vec3.atBottomCenterOf(last);
            Vec3 lower = a.lerp(b, .5);
            var messenger = QuadraticWireHelper.cablePoints(a.add(0, 1.5, 0), b.add(0, 1.5, 0), (float)(17.5 / a.distanceTo(b)), 4);
            Vec3 upper = messenger.getFirst().lerp(messenger.get(1), .5);
            var lowerTarget = h.spawn(EntityType.SILVERFISH, new BlockPos(4, 4, 6));
            var upperTarget = h.spawn(EntityType.SILVERFISH, new BlockPos(4, 5, 6));
            for (var target : List.of(lowerTarget, upperTarget)) {
                target.setNoAi(true);
                target.setNoGravity(true);
                target.noPhysics = true;
            }
            lowerTarget.setPos(lower.add(0, -.15, 0));
            upperTarget.setPos(upper.add(0, -.15, 0));
            h.runAfterDelay(8, () -> {
                h.assertTrue(lowerTarget.isAlive() && Math.abs(lowerTarget.getHealth() - 2) < .1,
                    "The lower contact wire delivers a 300 V shock");
                h.assertTrue(upperTarget.isAlive() && Math.abs(upperTarget.getHealth() - 2) < .1,
                    "The sagging messenger above the contact wire also delivers a 300 V shock");
                sd.removeCatenary(first, last);
                sd.removeConnectionNoDrops(lead);
                h.succeed();
            });
        });
    }

    @GameTest(template = "test_empty", timeoutTicks = 80)
    public static void nativeHolderPlacementAndEmptySpoolRecoveryPreserveTheNewMaterial(GameTestHelper h) {
        var first = h.absolutePos(new BlockPos(2, 3, 2));
        var second = h.absolutePos(new BlockPos(6, 3, 2));
        var holder = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "catenary_holder"));
        h.getLevel().setBlockAndUpdate(first, holder.defaultBlockState());
        h.getLevel().setBlockAndUpdate(second, holder.defaultBlockState());
        h.runAfterDelay(15, () -> {
            var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            var sd = InfrastructureSavedData.load(h.getLevel());
            var spool = CTItems.HIGH_CAPACITY_SPOOL.toStack();
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, spool);
            for (var pos : List.of(first, second)) {
                var hit = new net.minecraft.world.phys.BlockHitResult(sd.getNodePosition(new InWorldNode(0, pos)), net.minecraft.core.Direction.UP, pos, false);
                var result = spool.getItem().useOn(new net.minecraft.world.item.context.UseOnContext(player, net.minecraft.world.InteractionHand.MAIN_HAND, hit));
                h.assertTrue(result.consumesAction(), "The real spool item accepts a native holder terminal");
            }
            var key = new com.george_vi.electroenergetics.content.railway_electrification.catenary.CatenaryConnection(first, second);
            h.assertTrue(((HighCapacityCatenary.Access)sd).frontier$catenaryData().get(key) instanceof HighCapacityCatenary.Data
                && spool.isEmpty(), "Native terminal placement consumes one high-capacity spool and creates typed catenary");
            var empty = com.george_vi.electroenergetics.CEEItems.EMPTY_SPOOL.asStack();
            empty.set(com.george_vi.electroenergetics.CEEDataComponents.SELECTED_NODE, new InWorldNode(0, first));
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, empty);
            var hit = new net.minecraft.world.phys.BlockHitResult(sd.getNodePosition(new InWorldNode(0, second)), net.minecraft.core.Direction.UP, second, false);
            var event = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(player,
                net.minecraft.world.InteractionHand.MAIN_HAND, second, hit);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
            h.assertTrue(event.isCanceled() && !sd.getAllCatenaryConnections().contains(key)
                && player.getInventory().items.stream().anyMatch(stack -> stack.is(CTItems.HIGH_CAPACITY_SPOOL.get())),
                "CEE's empty spool recovers the matching high-capacity spool instead of downgrading it to copper");
            HighCapacityCatenary.connect(sd, first, second);
            var zone = new AABB(first.getCenter(), second.getCenter()).inflate(2);
            var before = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, zone).size();
            h.getLevel().removeBlock(first, false);
            var drops = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, zone);
            h.assertTrue(drops.size() > before && drops.stream().anyMatch(item -> item.getItem().is(CTItems.HIGH_CAPACITY_WIRE.get())),
                "Breaking a native holder drops the typed conductor rather than copper or a duplicate spool");
            h.succeed();
        });
    }

    @GameTest(template = "test_empty", timeoutTicks = 80)
    public static void nativeCatenaryRetainsTypedResistanceAndHeatAcrossSaveLoad(GameTestHelper h) {
        var first = h.absolutePos(new BlockPos(1, 3, 2));
        var second = h.absolutePos(new BlockPos(7, 3, 2));
        var standardFirst = h.absolutePos(new BlockPos(1, 3, 6));
        var standardSecond = h.absolutePos(new BlockPos(7, 3, 6));
        var holder = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "catenary_holder"));
        for (var pos : List.of(first, second, standardFirst, standardSecond)) {
            h.getLevel().setBlockAndUpdate(pos, holder.defaultBlockState());
        }
        h.runAfterDelay(15, () -> {
            var sd = InfrastructureSavedData.load(h.getLevel());
            HighCapacityCatenary.connect(sd, first, second);
            sd.connectCatenary(standardFirst, standardSecond);
            var connection = new InWorldNodeConnection(new InWorldNode(0, first), new InWorldNode(0, second));
            var live = sd.wireSimulationState.getConnection(connection);
            h.assertTrue(live.isCatenary && live.wireData instanceof HighCapacityCatenary.Data,
                "The real CEE catenary factory keeps pantograph-compatible typed connection data");
            h.assertTrue(Math.abs(live.resistance - CEEWireTypes.COPPER.get().getResistance() * .5) < 1e-12,
                "High-capacity catenary has half the actual configured copper resistance");
            live.wireData.temperature = 1234;
            var tag = sd.save(new CompoundTag(), h.getLevel().registryAccess());
            try {
                var load = InfrastructureSavedData.class.getDeclaredMethod("load", net.minecraft.server.level.ServerLevel.class, CompoundTag.class);
                load.setAccessible(true);
                var restored = (InfrastructureSavedData)load.invoke(null, h.getLevel(), tag);
                var values = ((HighCapacityCatenary.Access)restored).frontier$catenaryData().values();
                h.assertTrue(values.stream().filter(v -> v instanceof HighCapacityCatenary.Data).count() == 1
                    && values.stream().anyMatch(v -> v instanceof HighCapacityCatenary.Data && v.temperature == 1234),
                    "Native CEE persistence restores the new type and heat exactly once");
                h.assertTrue(values.stream().anyMatch(v -> !(v instanceof HighCapacityCatenary.Data)
                    && v.wireType() == CEEWireTypes.COPPER.get()), "Old catenary remains ordinary copper");
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            } finally {
                sd.removeCatenary(first, second);
                sd.removeCatenary(standardFirst, standardSecond);
            }
            h.succeed();
        });
    }

    @GameTest(template = "test_empty")
    public static void ratedCurrentIsFiniteSymmetricAndOvervoltageStillOverheats(GameTestHelper h) {
        h.assertTrue(TractionWireLifetime.temperature(4900, 1800, 3000) < 4900,
            "High-capacity wire cools below its continuous-current rating");
        float positive = TractionWireLifetime.temperature(4900, 2500, 3000);
        float negative = TractionWireLifetime.temperature(4900, -2500, -3000);
        h.assertTrue(positive > 4900 && positive == negative, "Overload heats equally in either current direction");
        h.assertTrue(TractionWireLifetime.temperature(4900, 0, CTWires.VOLTS + 1) > 4900,
            "Exceeding the operating voltage is not made safe by having no current");
        float heat = 0;
        for (int i = 0; i < 10000 && heat <= 5000; i++) {
            heat = TractionWireLifetime.temperature(heat, 100000, 3000);
        }
        h.assertTrue(heat > 5000, "Even extreme currents still cross the break threshold rather than being hidden by a clamp");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void heatIncludesTheFinalPantographToEndpointSegment(GameTestHelper h) {
        var first = new InWorldNode(0, h.absolutePos(new BlockPos(1, 2, 1)));
        var second = new InWorldNode(0, h.absolutePos(new BlockPos(7, 2, 1)));
        var connection = new InWorldNodeConnection(first, second);
        var cut = new AttachedNode(1, "cfs_thermal_tail");
        var wire = new HighCapacityCatenary.Data(0, false, 100);
        var data = new ConnectionEntry(first.sourcePos().getCenter(), second.sourcePos().getCenter(), List.of(), wire,
            new AABB(first.sourcePos().getCenter(), second.sourcePos().getCenter()), true,
            List.of(new WireSimulationState.CutWireEntry(cut, .5f, null, List.of())));
        var circuit = new CircuitBuilder(Set.of(first, second));
        circuit.addNode(cut);
        double[] voltages = new double[3];
        voltages[circuit.getNode(connection.node2()).ordinal] = 500 * data.resistance * wire.length / 2;
        var results = new SimulationResults(voltages, 1, new Object2DoubleOpenHashMap<>(), circuit, InfrastructureSavedData.load(h.getLevel()));
        h.assertTrue(Math.abs(TractionWireLifetime.current(results, connection, data) - 500) < 1e-6,
            "A current carried only by the last wire segment is included in thermal protection");
        h.succeed();
    }
}
