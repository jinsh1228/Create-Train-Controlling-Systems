package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import com.simibubi.create.Create;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainAssemblyData;
import net.createtraincontrol.train.TractionConfig;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainMassGameTests {
    @GameTest(template = "test_empty")
    public static void materialWeightAndPerformancePersistWithoutRecalculation(GameTestHelper h) {
        var wood = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var iron = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        TrainTractionGameTests.body(wood, 0, Blocks.OAK_PLANKS.defaultBlockState(), 200);
        TrainTractionGameTests.body(iron, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        TrainTraction.update(h.getLevel(), wood.train());
        TrainTraction.update(h.getLevel(), iron.train());
        var light = TrainTraction.state(wood.train()).assembly;
        var heavy = TrainTraction.state(iron.train()).assembly;
        h.assertTrue(heavy.performance().kilograms() > light.performance().kilograms(), "Actual assembled iron blocks weigh more than oak with equal carriage and block counts");
        h.assertTrue(heavy.performance().nominalSpeed() == light.performance().nominalSpeed()
            && heavy.performance().secondsTo95() > light.performance().secondsTo95(), "Heavier blocks retain the equipment-based top speed and increase saved acceleration time");
        var testFuel = TrainTractionGameTests.mountTank(h, iron, 16_000);
        int accelerationTicks = 0;
        double target = heavy.performance().nominalSpeed() * .95;
        iron.train().targetSpeed = heavy.performance().nominalSpeed();
        int maximumTicks = (int)Math.ceil(heavy.performance().secondsTo95() * 20 * 1.1) + 20;
        while (iron.train().speed < target && accelerationTicks < maximumTicks) {
            // Hold fuel supply constant while comparing the nominal acceleration model.
            if (testFuel.available() < 1000) {
                testFuel.fill(new net.neoforged.neoforge.fluids.FluidStack(BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel")), 1000),
                    net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
            }
            iron.train().approachTargetSpeed(1);
            TrainTraction.update(h.getLevel(), iron.train());
            accelerationTicks++;
        }
        h.assertTrue(iron.train().speed >= target && Math.abs(accelerationTicks / 20d - heavy.performance().secondsTo95()) < heavy.performance().secondsTo95() * .05 + .1,
            "Native Train acceleration uses the saved table: predicted=" + heavy.performance().secondsTo95() + ", observed=" + accelerationTicks / 20d + ", speed=" + iron.train().speed + ", target=" + target);
        org.slf4j.LoggerFactory.getLogger(TrainMassGameTests.class).info("TRAIN ACCELERATION: {} kg, design {} km/h, predicted {} s, native {} s",
            heavy.performance().kilograms(), heavy.performance().nominalSpeed() * 72, heavy.performance().secondsTo95(), accelerationTicks / 20d);
        iron.entities().getFirst().getContraption().getBlocks().clear();
        TrainTraction.invalidate(iron.train());
        TrainTraction.update(h.getLevel(), iron.train());
        h.assertTrue(TrainTraction.state(iron.train()).assembly == heavy, "Runtime cache eviction does not rescan an edited train; reassembly is required");
        var registries = h.getLevel().registryAccess();
        var serverData = TrainAssemblyData.get(h.getLevel());
        var file = h.getLevel().getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("cfs-train-assembly-gametest.dat");
        serverData.setDirty();
        serverData.save(file.toFile(), registries);
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        TrainAssemblyData restored;
        try {
            var saved = net.minecraft.nbt.NbtIo.readCompressed(file, net.minecraft.nbt.NbtAccounter.unlimitedHeap()).getCompound("data");
            restored = TrainAssemblyData.load(saved, registries);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Cannot reload the actual train assembly SavedData file", failure);
        }
        iron.train().carriages.getFirst().getDimensional(h.getLevel()).entity = new WeakReference<>(null);
        var after = restored.getOrCapture(h.getLevel(), iron.train());
        h.assertTrue(after.performance().kilograms() == heavy.performance().kilograms()
            && after.performance().nominalSpeed() == heavy.performance().nominalSpeed()
            && after.performance().secondsTo95() == heavy.performance().secondsTo95(), "Server SavedData reload restores mass, speed and acceleration time without a live contraption");
        for (int i = 0; i <= 32; i++) {
            double power = after.performance().ratedWatts() * i / 32;
            h.assertTrue(after.performance().maximumSpeed(power) == heavy.performance().maximumSpeed(power)
                && after.performance().accelerationAt(power, .2) == heavy.performance().accelerationAt(power, .2), "Saved interpolation tables survive the world data round trip");
        }
        var rebuilt = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        TrainTraction.update(h.getLevel(), rebuilt.train());
        h.assertTrue(TrainTraction.state(rebuilt.train()).assembly.performance().kilograms() < heavy.performance().kilograms(), "A new assembly captures the changed structure");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sameBlocksAcrossDifferentCarriageCountsKeepTheSamePerformance(GameTestHelper h) {
        var solo = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var four = TrainTractionGameTests.rig(h, 4, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        TrainTractionGameTests.body(solo, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        for (int i = 0; i < 4; i++) {
            TrainTractionGameTests.body(four, i, Blocks.IRON_BLOCK.defaultBlockState(), 50);
        }
        TrainTraction.update(h.getLevel(), solo.train());
        TrainTraction.update(h.getLevel(), four.train());
        var a = TrainTraction.state(solo.train()).assembly.performance();
        var b = TrainTraction.state(four.train()).assembly.performance();
        h.assertTrue(Math.abs(a.kilograms() / b.kilograms() - 1) < 1e-12 && a.nominalSpeed() == b.nominalSpeed()
            && Math.abs(a.secondsTo95() / b.secondsTo95() - 1) < 1e-9,
            "Carriage count alone adds no fictional mass or resistance when the actual blocks and installed power match");
        h.succeed();
    }

    @GameTest(template = "test_empty", timeoutTicks = 260)
    public static void simultaneousTrainsSagOnlyTheirSharedCeeSupply(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var shared = new ArrayList<TrainTractionGameTests.Rig>();
        for (int i = 0; i < 8; i++) {
            var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor, motor);
            TrainTractionGameTests.body(rig, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
            TrainTraction.update(h.getLevel(), rig.train());
            Create.RAILWAYS.trains.put(rig.train().id, rig.train());
            shared.add(rig);
        }
        var isolated = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor, motor);
        TrainTractionGameTests.body(isolated, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        TrainTraction.update(h.getLevel(), isolated.train());
        Create.RAILWAYS.trains.put(isolated.train().id, isolated.train());
        var sourceBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery"));
        var first = new BlockPos(2, 2, 6);
        var second = new BlockPos(6, 2, 6);
        h.setBlock(first, sourceBlock);
        h.setBlock(second, sourceBlock);
        var probe = new TrainTractionGameTests.NetworkProbe(h, first, shared);
        probe.sharedFeedOhms = .8;
        probe.activeCount = 1;
        var independent = new TrainTractionGameTests.NetworkProbe(h, second, List.of(isolated));
        independent.sharedFeedOhms = .8;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(probe);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(independent);
        double[] baseline = new double[5];
        Runnable close = () -> { probe.close(); independent.close(); };
        h.runAfterDelay(15, () -> {
            for (var pos : List.of(first, second)) {
                var source = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(h.getLevel()).getDevice(h.absolutePos(pos),
                    com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
                source.voltage = 3000;
                source.acFrequency = 0;
            }
        });
        h.runAfterDelay(60, () -> {
            try {
                baseline[0] = TrainTraction.state(shared.getFirst().train()).voltage;
                baseline[1] = shared.getFirst().train().maxSpeed();
                baseline[2] = TrainTraction.state(isolated.train()).voltage;
                baseline[3] = isolated.train().maxSpeed();
                h.assertTrue(baseline[0] > 1900 && baseline[1] > 0, "A single train starts on the real common CEE feeder");
                probe.activeCount = 4;
            } catch (RuntimeException | Error failure) {
                close.run();
                throw failure;
            }
        });
        h.runAfterDelay(115, () -> {
            try {
                double voltage = TrainTraction.state(shared.getFirst().train()).voltage;
                h.assertTrue(voltage < baseline[0] && shared.getFirst().train().maxSpeed() < baseline[1], "Four simultaneous train loads lower measured feeder voltage and native train speed");
                h.assertTrue(Math.abs(TrainTraction.state(isolated.train()).voltage - baseline[2]) < 1
                    && Math.abs(isolated.train().maxSpeed() - baseline[3]) < .001, "An independent CEE feeder keeps its voltage and speed");
                org.slf4j.LoggerFactory.getLogger(TrainMassGameTests.class).info("TRAINS SHARED: 1 train {} V -> 4 trains {} V; separate feeder {} V", baseline[0], voltage, TrainTraction.state(isolated.train()).voltage);
                baseline[4] = voltage;
                probe.activeCount = 8;
            } catch (RuntimeException | Error failure) {
                close.run();
                throw failure;
            }
        });
        h.runAfterDelay(170, () -> {
            try {
                var state = TrainTraction.state(shared.getFirst().train());
                org.slf4j.LoggerFactory.getLogger(TrainMassGameTests.class).info("TRAINS SHARED: 8 trains {} V, catenary share {}", state.voltage, state.supplyFactor);
                h.assertTrue(state.voltage > 1900 && state.voltage < baseline[4] && state.supplyFactor < 1 && shared.getFirst().train().maxSpeed() > 0,
                    "Eight real simultaneous loads cut their current back above CEE's low-voltage stop rather than borrowing power from the independent supply");
                h.assertTrue(isolated.train().maxSpeed() > 0, "The separate feeder still powers its train");
                probe.activeCount = 1;
            } catch (RuntimeException | Error failure) {
                close.run();
                throw failure;
            }
        });
        h.runAfterDelay(220, () -> {
            try {
                h.assertTrue(shared.getFirst().train().maxSpeed() > 0 && Math.abs(TrainTraction.state(shared.getFirst().train()).voltage - baseline[0]) < 1,
                    "Removing the other train loads recovers real CEE voltage and available speed");
                h.succeed();
            } finally {
                close.run();
            }
        });
    }

    @GameTest(template = "test_empty")
    public static void changedMassSettingsMeasureRunningTrainsAgain(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var train = rig.train();
        TrainTraction.update(h.getLevel(), train);
        double before = TrainTraction.state(train).assembly.performance().kilograms();
        double plate = TractionConfig.HULL_PLATE_METERS.get();
        double fallback = TractionConfig.FALLBACK_BLOCK_KG.get();
        com.simibubi.create.Create.RAILWAYS.trains.put(train.id, train);
        try {
            TractionConfig.HULL_PLATE_METERS.set(Math.min(1, plate * 10));
            TractionConfig.FALLBACK_BLOCK_KG.set(Math.min(100_000, fallback * 10));
            h.assertTrue(TrainTraction.remeasure(h.getLevel()) >= 1, "A reloaded server config measures the running trains again");
            double after = TrainTraction.state(train).assembly.performance().kilograms();
            h.assertTrue(after > before && TrainAssemblyData.get(h.getLevel()).getOrCapture(h.getLevel(), train) == TrainTraction.state(train).assembly,
                "Heavier mass settings weigh the running train more without reassembly, and the world data keeps it");
        } finally {
            TractionConfig.HULL_PLATE_METERS.set(plate);
            TractionConfig.FALLBACK_BLOCK_KG.set(fallback);
            com.simibubi.create.Create.RAILWAYS.trains.remove(train.id);
        }
        h.succeed();
    }
}
