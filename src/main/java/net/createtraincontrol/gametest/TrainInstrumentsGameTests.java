package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.List;
import java.util.UUID;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.george_vi.electroenergetics.mixin_interfaces.IPantographList;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import net.minecraft.nbt.NbtOps;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createtraincontrol.block.entity.TrainMonitorBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainBatteryStorage;
import net.createtraincontrol.train.TrainDrivePacket;
import net.createtraincontrol.train.TrainMonitorData;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainInstrumentsGameTests {
    private static TrainTraction.View example(boolean grid, double charge, double speed, boolean battery) {
        return new TrainTraction.View(120d / 72, 300000, 0, grid ? 377000 : 0, grid ? 3000 : 0, true,
            18562.5, 120d / 72, 25, speed / 72, charge, 1, battery, true, 1, false, grid, 0);
    }

    /** The monitor is crafted from the LCD module that Create: Frontier Science manufactures, not from glass. */
    @GameTest(template = "test_empty")
    public static void monitorRecipeUsesTheManufacturedLcdModule(GameTestHelper h) {
        var monitor = h.getLevel().getRecipeManager().byKey(CreateTrainControl.location("train_monitor")).orElseThrow().value();
        h.assertTrue(monitor.getIngredients().stream().anyMatch(ingredient -> ingredient.test(net.createfrontier.registry.FSItems.LCD_MODULE.get().getDefaultInstance()))
            && monitor.getIngredients().stream().noneMatch(ingredient -> ingredient.test(net.minecraft.world.item.Items.GLASS_PANE.getDefaultInstance())),
            "The monitor requires a manufactured LCD module");
        h.succeed();
    }

    private static Block motor() {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor"));
    }

    private static TrainBatteryStorage mount(GameTestHelper h, TrainTractionGameTests.Rig rig, double charge) {
        var pos = new BlockPos(7, 2, 7);
        h.setBlock(pos, CTBlocks.UNDERFLOOR_BATTERY.get());
        var battery = (UnderfloorBlockEntity)h.getBlockEntity(pos);
        battery.restoreBattery(charge);
        var storage = new com.simibubi.create.content.contraptions.minecart.TrainCargoManager();
        storage.addBlock(h.getLevel(), battery.getBlockState(), h.absolutePos(pos), pos, battery);
        storage.initialize();
        rig.train().carriages.getFirst().storage = storage;
        return (TrainBatteryStorage)storage.getAllItemStorages().get(pos);
    }

    @GameTest(template = "test_empty")
    public static void batteryImportsOnceAndSurvivesMountedCodec(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor().defaultBlockState());
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        data.accumulators = 1;
        var mounted = mount(h, rig, .625);
        h.assertTrue(mounted != null && mounted.getSlots() == 0, "The public Create storage hook mounts battery data without exposing an item menu");
        TrainBatteryStorage.bind(rig.train());
        TrainBatteryStorage.bind(rig.train());
        h.assertTrue(data.accumulatorCharge == .625, "Rebinding the same train never imports the stored charge twice");
        var encoded = TrainBatteryStorage.CODEC.codec().encodeStart(NbtOps.INSTANCE, mounted).getOrThrow();
        var decoded = TrainBatteryStorage.CODEC.codec().parse(NbtOps.INSTANCE, encoded).getOrThrow();
        h.assertTrue(decoded.charge() == .625, "Mounted charge survives Create's codec persistence");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void storedPowerCapsSicAndStopsWhenExhausted(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), motor().defaultBlockState(), motor().defaultBlockState());
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        data.accumulators = 1;
        TrainTractionGameTests.body(rig, 0, Blocks.IRON_BLOCK.defaultBlockState(), 2000);
        mount(h, rig, .8);
        TrainTraction.invalidate(rig.train());
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        rig.train().speed = .5;
        rig.train().targetSpeed = state.assembly.performance().nominalSpeed();
        state.demandUntil = TrainTraction.currentTick() + 10;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.usingBattery && Math.abs(state.mechanicalWatts - 500000) < 1, "One charged cell caps the real 1 MW SiC drive at 500 kW without catenary");
        data.accumulators = 2;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(Math.abs(state.mechanicalWatts - 1000000) < 1, "Two cells supply the requested SiC work without exceeding the installed rating");
        double before = data.accumulatorCharge;
        TrainTraction.accountBattery(rig.train());
        h.assertTrue(data.accumulatorCharge < before, "Battery traction consumes real CEE timed charge even without a circuit solver callback");
        data.accumulatorCharge = 0;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.mechanicalWatts == 0 && rig.train().maxSpeed() == 0, "An exhausted battery cannot accelerate or provide a positive available speed");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void batteryUnmountUsesTheLiveSharedFraction(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor().defaultBlockState());
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        data.accumulators = 2;
        var mounted = mount(h, rig, 0);
        TrainTraction.invalidate(rig.train());
        TrainTraction.update(h.getLevel(), rig.train());
        data.accumulatorCharge = .5;
        com.simibubi.create.Create.RAILWAYS.trains.put(rig.train().id, rig.train());
        try {
            var pos = new BlockPos(7, 2, 7);
            var battery = (UnderfloorBlockEntity)h.getBlockEntity(pos);
            mounted.unmount(h.getLevel(), battery.getBlockState(), h.absolutePos(pos), battery);
            h.assertTrue(battery.batteryCharge() == .25, "Unmount takes the current CEE share, not a stale previous tick or the whole train pool");
            TrainBatteryStorage.sync(rig.train());
            h.assertTrue(mounted.charge() == .25, "The mounted codec snapshot receives the same normalized share");
        } finally {
            com.simibubi.create.Create.RAILWAYS.trains.remove(rig.train().id);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void breakingAndPlacingRetainsChargeWithoutFreeEnergy(GameTestHelper h) {
        var pos = new BlockPos(4, 2, 4);
        h.setBlock(pos, CTBlocks.UNDERFLOOR_BATTERY.get());
        var battery = (UnderfloorBlockEntity)h.getBlockEntity(pos);
        battery.restoreBattery(.375);
        var drops = Block.getDrops(battery.getBlockState(), h.getLevel(), h.absolutePos(pos), battery);
        var stack = drops.stream().filter(item -> item.is(CTBlocks.UNDERFLOOR_BATTERY.get().asItem())).findFirst().orElseThrow();
        h.assertTrue(stack.get(DataComponents.CUSTOM_DATA).copyTag().getDouble("BatteryCharge") == .375,
            "The actual block loot carries the charge in custom data");
        battery.restoreBattery(0);
        CTBlocks.UNDERFLOOR_BATTERY.get().setPlacedBy(h.getLevel(), h.absolutePos(pos), battery.getBlockState(), null, stack);
        h.assertTrue(battery.batteryCharge() == .375, "Normal placement restores precisely the stored item charge");
        battery.restoreBattery(Double.NaN);
        h.assertTrue(battery.batteryCharge() == 0, "Malformed non-finite charge does not turn into power");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void nativeAssemblyCapturesBatteryFloorAndStorage(GameTestHelper h) throws com.simibubi.create.content.contraptions.AssemblyException {
        var anchor = new BlockPos(2, 2, 2);
        h.setBlock(anchor, AllBlocks.SMALL_BOGEY.getDefaultState());
        h.setBlock(new BlockPos(3, 2, 2), CTBlocks.UNDERFLOOR_BATTERY.get());
        h.setBlock(new BlockPos(4, 2, 2), motor());
        h.setBlock(new BlockPos(5, 2, 2), CTBlocks.UNDERFLOOR_GTO.get());
        var battery = (UnderfloorBlockEntity)h.getBlockEntity(new BlockPos(3, 2, 2));
        battery.setMaterial(Blocks.GLASS.defaultBlockState());
        battery.setConsumedItem(Blocks.GLASS.asItem().getDefaultInstance());
        battery.restoreBattery(.75);
        var glue = new com.simibubi.create.content.contraptions.glue.SuperGlueEntity(h.getLevel(),
            com.simibubi.create.content.contraptions.glue.SuperGlueEntity.span(h.absolutePos(anchor), h.absolutePos(new BlockPos(5, 2, 2))));
        h.getLevel().addFreshEntity(glue);
        try {
            var contraption = new CarriageContraption(Direction.EAST);
            h.assertTrue(contraption.assemble(h.getLevel(), h.absolutePos(anchor)), "The real glued Copycat battery assembles with native Create");
            h.assertTrue(((IPantographList)contraption).electroEnergetics$getAccumulators() == 1, "CEE's own capture hook recognizes the new battery tag");
            var captured = contraption.getBlocks().get(new BlockPos(1, 0, 0));
            h.assertTrue(captured.nbt() != null && captured.nbt().getCompound("Material").getString("Name").equals("minecraft:glass"),
                "Copycat floor material is captured with the battery enclosure");
            var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState());
            contraption.removeBlocksFromWorld(h.getLevel(), BlockPos.ZERO);
            rig.train().carriages.getFirst().setContraption(h.getLevel(), contraption);
            h.assertTrue(((ICEETrainExtension)rig.train()).getElectricTrainData().accumulators == 1, "Native carriage installation adds exactly one accumulator to the train");
            TrainTraction.invalidate(rig.train());
            TrainTraction.update(h.getLevel(), rig.train());
            h.assertTrue(TrainTraction.state(rig.train()).batteries.size() == 1
                && ((ICEETrainExtension)rig.train()).getElectricTrainData().accumulatorCharge == .75,
                "Native mounted storage lifecycle imports the saved charge, without counting the battery as a motor");
        } finally {
            glue.discard();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void monitorTelemetryPreservesUnitsAndAvailability(GameTestHelper h) {
        var view = example(true, .7, 72, false);
        var buffer = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            var packet = new TrainDrivePacket(UUID.randomUUID(), view);
            TrainDrivePacket.CODEC.encode(buffer, packet);
            h.assertTrue(TrainDrivePacket.CODEC.decode(buffer).equals(packet), "All monitor fields survive the actual network codec");
            h.assertTrue(TrainMonitorData.load(TrainMonitorData.save(view)).equals(view), "Station display sync preserves the same measured values");
        } finally {
            buffer.release();
        }
        h.setBlock(new BlockPos(4, 2, 4), CTBlocks.TRAIN_MONITOR.get());
        var monitor = (TrainMonitorBlockEntity)h.getBlockEntity(new BlockPos(4, 2, 4));
        monitor.lazyTick();
        h.assertTrue(monitor.view() == null && monitor.reading("speed") == null, "Missing station or train is unavailable, rather than a measured zero");
        monitor.preview(view);
        h.assertTrue(monitor.reading("speed").value() == 72 && monitor.reading("power").value() == 377
            && monitor.reading("train_max_speed").value() == 120, "Station metrics convert ticks to km/h and W to kW exactly once");
        var off = example(false, 0, 0, false);
        h.assertTrue(!off.powered() && example(false, .5, 0, false).powered(),
            "The monitor needs actual CEE supply or charge, including while parked");
        h.succeed();
    }
    @GameTest(template = "test_empty", timeoutTicks = 100)
    public static void platformMonitorReadsOnlyItsNativeStoppedTrain(GameTestHelper h) {
        for (int x = 1; x <= 9; x++) {
            h.setBlock(new BlockPos(x, 2, 4), AllBlocks.TRACK.getDefaultState());
        }
        var stationPos = new BlockPos(4, 2, 6);
        var monitorPos = stationPos.south();
        h.setBlock(stationPos, AllBlocks.TRACK_STATION.getDefaultState());
        h.setBlock(monitorPos, CTBlocks.TRAIN_MONITOR.get());
        var station = (com.simibubi.create.content.trains.station.StationBlockEntity)h.getBlockEntity(stationPos);
        var target = new net.minecraft.nbt.CompoundTag();
        target.put("TargetTrack", net.minecraft.nbt.NbtUtils.writeBlockPos(new BlockPos(0, 0, -2)));
        target.putBoolean("TargetDirection", true);
        target.putBoolean("Ortho", true);
        station.edgePoint.read(target, h.getLevel().registryAccess(), false);
        h.runAfterDelay(30, () -> {
            var point = station.getStation();
            h.assertTrue(point != null, "The physical station joins Create's actual track graph");
            var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor().defaultBlockState());
            rig.train().graph = station.edgePoint.determineGraphLocation().graph;
            rig.train().setCurrentStation(point);
            point.reserveFor(rig.train());
            ((ICEETrainExtension)rig.train()).getElectricTrainData().hasCreativeSource = true;
            rig.train().speed = 0;
            TrainTraction.update(h.getLevel(), rig.train());
            var monitor = (TrainMonitorBlockEntity)h.getBlockEntity(monitorPos);
            monitor.lazyTick();
            h.assertTrue(monitor.view() != null && monitor.reading("speed").value() == 0,
                "The real adjacent station supplies a measured zero for this stopped train, without a synthetic preview");
            rig.train().speed = .25;
            monitor.lazyTick();
            h.assertTrue(monitor.view() == null && monitor.reading("speed") == null,
                "Departure clears the display even before the station reservation is removed");
            point.cancelReservation(rig.train());
            h.succeed();
        });
    }

}
