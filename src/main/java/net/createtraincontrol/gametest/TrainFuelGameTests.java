package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import com.google.common.collect.ImmutableMap;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.contraption.storage.fluid.MountedFluidStorage;
import com.simibubi.create.api.contraption.storage.fluid.MountedFluidStorageWrapper;
import com.simibubi.create.content.contraptions.minecart.TrainCargoManager;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.fluids.tank.storage.FluidTankMountedStorage;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainAssemblyData;
import net.createtraincontrol.train.TrainDieselFuel;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainFuelGameTests {
    private static FluidStack diesel(int amount) {
        return new FluidStack(BuiltInRegistries.FLUID.get(ResourceLocation.parse("createdieselgenerators:diesel")), amount);
    }

    private static final class AddonTank extends FluidTankMountedStorage {
        AddonTank(FluidStack fluid) {
            super(2000, fluid);
        }
    }

    private static final class Cargo extends TrainCargoManager {
        Cargo(MountedFluidStorage storage) {
            initialize();
            fluids = new MountedFluidStorageWrapper(ImmutableMap.of(BlockPos.ZERO, storage));
        }
    }

    @GameTest(template = "test_empty")
    public static void stalledTrainBesideAStationCanBeDisassembledThere(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var train = rig.train();
        var graph = new com.simibubi.create.content.trains.graph.TrackGraph();
        var station = com.simibubi.create.content.trains.graph.EdgePointType.STATION.create();
        station.setId(java.util.UUID.randomUUID());
        station.blockEntityPos = h.absolutePos(new BlockPos(2, 2, 2));
        station.blockEntityDimension = h.getLevel().dimension();
        var origin = net.minecraft.world.phys.Vec3.atCenterOf(h.absolutePos(new BlockPos(1, 2, 0)));
        var first = new com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin)
            .withNormal(new net.minecraft.world.phys.Vec3(0, 1, 0)).materialA(com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
        var last = new com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin.add(0, 0, 10))
            .withNormal(new net.minecraft.world.phys.Vec3(0, 1, 0)).materialA(com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        graph.connectNodes(h.getLevel(), first, last, null);
        station.setLocation(net.createmod.catnip.data.Couple.create(first, last), 2);
        graph.addPoint(com.simibubi.create.content.trains.graph.EdgePointType.STATION, station);
        train.graph = graph;
        TrainTraction.update(h.getLevel(), train);
        var car = rig.entities().getFirst();
        car.setPos(station.blockEntityPos.getCenter().add(30, 0, 0));
        h.assertTrue(!net.createtraincontrol.train.StalledTrainDocking.dock(train), "A stalled train far from the station stays where it is");
        car.setPos(station.blockEntityPos.getCenter().add(1, -1, 0));
        h.assertTrue(net.createtraincontrol.train.StalledTrainDocking.dock(train) && train.getCurrentStation() == station
            && station.getPresentTrain() == train, "Without fuel the train beside the station counts as present for disassembly");
        train.speed = .1;
        net.createtraincontrol.train.StalledTrainDocking.tick(train, h.getLevel());
        h.assertTrue(train.getCurrentStation() == null, "A train driven off without a destination leaves the station");
        station.cancelReservation(train);
        train.speed = 0;
        station.blockEntityPos = station.blockEntityPos.offset(20, 0, 0);
        car.setPos(origin.add(0, 0, 2));
        h.assertTrue(net.createtraincontrol.train.StalledTrainDocking.dock(train) && train.getCurrentStation() == station,
            "A train on the station's track point docks though the station block stands away from the track");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void underfloorEquipmentTurnsTowardsThePlacer(GameTestHelper h) {
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        for (var look : new Direction[] {Direction.NORTH, Direction.EAST}) {
            player.setYRot(look.toYRot());
            var context = new net.minecraft.world.item.context.BlockPlaceContext(player, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(CTBlocks.UNDERFLOOR_TANK.get()),
                new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), Direction.UP, pos, false));
            var state = CTBlocks.UNDERFLOOR_TANK.get().getStateForPlacement(context);
            h.assertTrue(state.getValue(net.createtraincontrol.block.UnderfloorBlock.FACING) == look.getOpposite(), "The front faces the player looking " + look);
        }
        var east = CTBlocks.UNDERFLOOR_TANK.get().defaultBlockState().rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90);
        h.assertTrue(east.getValue(net.createtraincontrol.block.UnderfloorBlock.FACING) == Direction.EAST
            && east.getShape(h.getLevel(), pos).bounds().minZ < 2 / 16d, "Turning a train turns the tank and its outline");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void underfloorTankSuppliesAnotherCarriageWithoutPipes(GameTestHelper h) {
        var level = h.getLevel();
        var rig = TrainTractionGameTests.rig(h, 3, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var unrelated = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var local = new BlockPos(4, 2, 4);
        var pos = h.absolutePos(local);
        h.setBlock(local, CTBlocks.UNDERFLOOR_TANK.get());
        var tank = (UnderfloorBlockEntity) h.getBlockEntity(local);
        var fill = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.NORTH);
        h.assertTrue(fill != null && fill.fill(diesel(1000), FluidAction.EXECUTE) == 1000,
            "The plain tank accepts diesel at its side without attached pipes");

        var cargo = new TrainCargoManager();
        cargo.addBlock(level, tank.getBlockState(), pos, local, tank);
        cargo.initialize();
        rig.train().carriages.getLast().storage = cargo;
        var mounted = cargo.getFluids().storages.get(local);
        TrainTraction.update(level, unrelated.train());
        h.assertTrue(unrelated.train().maxSpeed() == 0 && TrainDieselFuel.consume(level, unrelated.train(), 1) == 0,
            "A separate train cannot draw from this tank");
        TrainTraction.update(level, rig.train());
        h.assertTrue(rig.train().maxSpeed() > 0 && TrainDieselFuel.available(level, rig.train()) == 1000,
            "The disconnected tank in the last carriage supplies the front engine without debiting a speed estimate");
        for (int tick = 0; tick < 2; tick++) {
            rig.train().targetSpeed = rig.train().maxSpeed();
            rig.train().approachTargetSpeed(1);
            TrainTraction.update(level, rig.train());
        }
        h.assertTrue(rig.train().speed > 0 && mounted.getFluidInTank(0).getAmount() < 1000,
            "Actual traction consumes only fuel mounted on the same train");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void nativeCreateTankInAnotherCarriageSuppliesDieselAndUnmountsRemainingFuel(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 2, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var pos = new BlockPos(4, 2, 4);
        h.setBlock(pos, AllBlocks.FLUID_TANK.get());
        var tank = (FluidTankBlockEntity)h.getBlockEntity(pos);
        tank.getTankInventory().setFluid(diesel(1000));
        var cargo = new TrainCargoManager();
        cargo.addBlock(h.getLevel(), tank.getBlockState(), h.absolutePos(pos), pos, tank);
        cargo.initialize();
        rig.train().carriages.get(1).storage = cargo;
        var mounted = cargo.getFluids().storages.get(pos);
        h.assertTrue(mounted instanceof FluidTankMountedStorage, "Create performs the real fluid-tank mount lifecycle");
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(rig.train().maxSpeed() > 0 && mounted.getFluidInTank(0).getAmount() == 1000,
            "Fuel in a different carriage enables traction without consuming fuel during a preview");
        rig.train().targetSpeed = rig.train().maxSpeed();
        rig.train().approachTargetSpeed(1);
        TrainTraction.update(h.getLevel(), rig.train());
        rig.train().approachTargetSpeed(1);
        h.assertTrue(rig.train().speed > 0 && mounted.getFluidInTank(0).getAmount() < 1000,
            "Native train acceleration is paid from the actual Create tank in the other carriage");
        int remaining = mounted.getFluidInTank(0).getAmount();
        mounted.unmount(h.getLevel(), tank.getBlockState(), h.absolutePos(pos), tank);
        h.assertTrue(tank.getTankInventory().getFluidAmount() == remaining, "Unmount returns the drained amount, never the original filled tank");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void addonMountedHandlersShareFractionalFuelWithoutDrainingWaterAndKeepSavedCredit(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 3, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var water = new AddonTank(new FluidStack(Fluids.WATER, 1000));
        var addon = new AddonTank(diesel(1000));
        rig.train().carriages.get(1).storage = new Cargo(water);
        rig.train().carriages.get(2).storage = new Cargo(addon);
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(TrainDieselFuel.available(h.getLevel(), rig.train()) == 1000, "Only drainable diesel contributes to the shared fuel pool");
        double used = TrainDieselFuel.consume(h.getLevel(), rig.train(), .25);
        used += TrainDieselFuel.consume(h.getLevel(), rig.train(), .5);
        var saved = TrainAssemblyData.get(h.getLevel());
        h.assertTrue(used == .75 && water.getFluidInTank(0).getAmount() == 1000 && addon.getFluidInTank(0).getAmount() == 999
            && Math.abs(saved.dieselCredit(rig.train().id) - .25) < 1e-9,
            "Addon storage uses whole-mB debits with a reusable prepaid fractional balance; other liquids remain untouched");
        var restored = TrainAssemblyData.load(saved.save(new CompoundTag(), h.getLevel().registryAccess()), h.getLevel().registryAccess());
        h.assertTrue(restored.dieselCredit(rig.train().id) == .25, "The fractional balance survives actual SavedData encoding and reload");
        var ops = h.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var encoded = MountedFluidStorage.CODEC.encodeStart(ops, addon).getOrThrow();
        var reloaded = MountedFluidStorage.CODEC.parse(ops, encoded).getOrThrow();
        h.assertTrue(reloaded.getFluidInTank(0).getAmount() == 999, "The native mounted storage codec retains the actual fuel debit");
        rig.train().carriages.get(2).storage = new Cargo(reloaded);
        h.assertTrue(TrainDieselFuel.consume(h.getLevel(), rig.train(), .25) == .25 && reloaded.getFluidInTank(0).getAmount() == 999,
            "A reload cannot debit the prepaid fraction twice");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void nonFuelTanksCannotMoveAnEngineOrBypassItsControlSwitch(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 2, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        rig.train().carriages.get(1).storage = new Cargo(new AddonTank(new FluidStack(Fluids.WATER, 1000)));
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(rig.train().maxSpeed() == 0 && TrainDieselFuel.consume(h.getLevel(), rig.train(), 1) == 0, "Water never substitutes for diesel");
        rig.train().carriages.get(1).storage = new Cargo(new AddonTank(diesel(1000)));
        rig.entities().getFirst().getContraption().getDisabledActors().add(CTBlocks.UNDERFLOOR_DIESEL.get().asItem().getDefaultInstance());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(rig.train().maxSpeed() == 0, "A shared tank cannot enable a disabled engine");
        h.succeed();
    }
}
