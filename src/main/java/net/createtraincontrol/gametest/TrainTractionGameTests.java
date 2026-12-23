package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.foundation.nodes.AttachedNode;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.george_vi.electroenergetics.events.AddToElectricGraphEvent;
import com.george_vi.electroenergetics.simulation.CircuitBuilder;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.train.TractionConfig;
import net.createtraincontrol.train.TrainBraking;
import net.createtraincontrol.train.TrainTraction;
import net.createtraincontrol.train.UnderfloorTankStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainTractionGameTests {
    public record Rig(Train train, List<CarriageContraptionEntity> entities) { }

    public static final class NetworkProbe {
        final GameTestHelper helper;
        final BlockPos battery;
        final List<Rig> rigs;
        final String nodeKey = UUID.randomUUID().toString();
        double lineOhms = .05;
        double mechanicalOutput = Double.POSITIVE_INFINITY;
        double sharedFeedOhms;
        int activeCount = Integer.MAX_VALUE;

        NetworkProbe(GameTestHelper helper, BlockPos battery, List<Rig> rigs) {
            this.helper = helper;
            this.battery = helper.absolutePos(battery);
            this.rigs = rigs;
        }

        @net.neoforged.bus.api.SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
        public void connect(AddToElectricGraphEvent event) {
            if (event.level != helper.getLevel()) {
                return;
            }
            com.george_vi.electroenergetics.foundation.nodes.Node feed = new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(0, battery);
            com.george_vi.electroenergetics.foundation.nodes.Node back = new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(1, battery);
            if (sharedFeedOhms > 0) {
                var source = feed;
                var sourceBack = back;
                feed = new AttachedNode(1, "crt_test_feeder_" + nodeKey);
                back = new AttachedNode(2, "crt_test_feeder_" + nodeKey);
                event.builder.addNode(feed);
                event.builder.addNode(back);
                var line = com.george_vi.electroenergetics.simulation.electrical_properties.ElectricalProperties.resistor(sharedFeedOhms);
                event.builder.connect(source, feed, line);
                event.builder.connect(sourceBack, back, line);
            }
            for (int i = 0; i < rigs.size(); i++) {
                var train = rigs.get(i).train();
                var data = ((ICEETrainExtension)train).getElectricTrainData();
                data.connectedWireState = event.sd.wireSimulationState;
                if (i >= activeCount) {
                    data.trainNode = null;
                    data.groundNode = null;
                    continue;
                }
                data.trainNode = new AttachedNode(1600 + i, "crt_test_drive_" + nodeKey);
                data.groundNode = new AttachedNode(1600 + i, "crt_test_return_" + nodeKey);
                event.builder.addNode(data.trainNode);
                event.builder.addNode(data.groundNode);
                var properties = com.george_vi.electroenergetics.simulation.electrical_properties.ElectricalProperties.resistor(lineOhms);
                event.builder.connect(data.trainNode, feed, properties);
                event.builder.connect(data.groundNode, back, properties);
                var state = TrainTraction.state(train);
                if (state != null) {
                    state.demandUntil = TrainTraction.currentTick() + 3;
                    state.requestedDrive = Math.min(state.ratedElectric, mechanicalOutput) / state.efficiency * state.supplyFactor;
                    TrainTraction.configureLoad(train, event);
                }
            }
        }

        void close() {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(this);
            rigs.forEach(rig -> Create.RAILWAYS.trains.remove(rig.train().id));
        }
    }

    /** Create Diesel Generators' diesel, or whatever else the pack has for it (src/standalone without that mod). */
    static FluidStack diesel(int amount) {
        var id = ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel");
        var tag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.FLUID, ResourceLocation.fromNamespaceAndPath("c", "diesel"));
        var fluid = BuiltInRegistries.FLUID.getOptional(id)
            .orElseGet(() -> BuiltInRegistries.FLUID.getTag(tag).orElseThrow().get(0).value());
        return new FluidStack(fluid, amount);
    }

    /**
     * Adds body blocks of this material weighing at least this many kilograms. A block weighs what Sable says when it is
     * loaded and what CRT's density table says otherwise, so the same block count can differ several times in mass.
     */
    public static void body(GameTestHelper h, Rig rig, int carriageIndex, BlockState material, double kilograms) {
        double each = net.createtraincontrol.train.TrainMass.rawKilograms(h.getLevel(), h.absolutePos(BlockPos.ZERO), material)
            * TractionConfig.HULL_PLATE_METERS.get();
        body(rig, carriageIndex, material, (int)Math.ceil(kilograms / each));
    }

    public static void body(Rig rig, int carriageIndex, BlockState material, int blocks) {
        var contraption = rig.entities().get(carriageIndex).getContraption();
        for (int n = 0; n < blocks; n++) {
            BlockPos pos = new BlockPos(n % 10, 2 + n / 100, n / 10 % 10);
            contraption.getBlocks().put(pos, new StructureBlockInfo(pos, material, null));
        }
    }

    public static Rig rig(GameTestHelper h, int carCount, BlockState... equipment) {
        return rigWithBogey(h, carCount, () -> new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag()), equipment);
    }

    public static Rig rigWithBogey(GameTestHelper h, int carCount, java.util.function.Supplier<CarriageBogey> bogey, BlockState... equipment) {
        var cars = new ArrayList<Carriage>();
        var entities = new ArrayList<CarriageContraptionEntity>();
        for (int i = 0; i < carCount; i++) {
            var car = new Carriage(bogey.get(), null, 0);
            cars.add(car);
        }
        var train = new Train(UUID.randomUUID(), null, null, cars, new ArrayList<>(java.util.Collections.nCopies(Math.max(0, carCount - 1), 4)), false, 0);
        for (int i = 0; i < carCount; i++) {
            var contraption = new CarriageContraption(Direction.NORTH);
            contraption.anchor = BlockPos.ZERO;
            contraption.bounds = new net.minecraft.world.phys.AABB(0, 0, 0, Math.max(1, equipment.length), 2, 1);
            if (i == 0) {
                for (int x = 0; x < equipment.length; x++) {
                    BlockPos local = new BlockPos(x, 0, 0);
                    contraption.getBlocks().put(local, new StructureBlockInfo(local, equipment[x], null));
                }
            }
            cars.get(i).storage.initialize();
            var entity = CarriageContraptionEntity.create(h.getLevel(), contraption);
            entity.setCarriage(cars.get(i));
            cars.get(i).getDimensional(h.getLevel()).entity = new WeakReference<>(entity);
            entities.add(entity);
        }
        return new Rig(train, entities);
    }

    static UnderfloorTankStorage mountTank(GameTestHelper h, Rig rig, int amount) {
        BlockPos pos = new BlockPos(4, 2, 4);
        h.setBlock(pos, CTBlocks.UNDERFLOOR_TANK.get());
        var be = (UnderfloorBlockEntity)h.getBlockEntity(pos);
        be.tank().setFluid(diesel(amount));
        // A fresh cargo manager is used so Create performs its real mount/initialize lifecycle.
        var storage = new com.simibubi.create.content.contraptions.minecart.TrainCargoManager();
        storage.addBlock(h.getLevel(), be.getBlockState(), h.absolutePos(pos), pos, be);
        storage.initialize();
        rig.train().carriages.getFirst().storage = storage;
        return (UnderfloorTankStorage)storage.getFluids().storages.get(pos);
    }

    @GameTest(template = "test_empty")
    public static void tanksKeepFuelCreditAndCopycatMaterialThroughMountAndReload(GameTestHelper h) {
        BlockPos pos = new BlockPos(4, 2, 4);
        h.setBlock(pos, CTBlocks.UNDERFLOOR_TANK.get());
        var be = (UnderfloorBlockEntity)h.getBlockEntity(pos);
        var side = h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, h.absolutePos(pos), Direction.NORTH);
        h.assertTrue(side != null && h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, h.absolutePos(pos), Direction.UP) == null,
            "The floor stays closed and the actual side fluid capability is available");
        h.assertTrue(com.simibubi.create.content.fluids.pipes.FluidPipeBlock.canConnectTo(h.getLevel(), h.absolutePos(pos), be.getBlockState(), Direction.SOUTH)
            && !com.simibubi.create.content.fluids.pipes.FluidPipeBlock.canConnectTo(h.getLevel(), h.absolutePos(pos), be.getBlockState(), Direction.DOWN),
            "Create's own pipe connection rule accepts the tank side and rejects the floor");
        h.assertTrue(side.fill(new FluidStack(net.minecraft.world.level.material.Fluids.WATER, 1000), IFluidHandler.FluidAction.EXECUTE) == 0,
            "The dedicated tank rejects water");
        h.assertTrue(side.fill(diesel(1000), IFluidHandler.FluidAction.SIMULATE) == 1000 && be.tank().isEmpty(), "Fluid previews do not fill");
        side.fill(diesel(1000), IFluidHandler.FluidAction.EXECUTE);
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var planks = Items.OAK_PLANKS.getDefaultInstance().copyWithCount(2);
        player.setItemInHand(InteractionHand.MAIN_HAND, planks);
        var hit = new BlockHitResult(Vec3.atCenterOf(h.absolutePos(pos)).add(0, .5, 0), Direction.UP, h.absolutePos(pos), false);
        be.getBlockState().useItemOn(planks, h.getLevel(), player, InteractionHand.MAIN_HAND, hit);
        h.assertTrue(be.getMaterial().is(Blocks.OAK_PLANKS) && planks.getCount() == 1, "The real copycat interaction changes only the floor and consumes one building block");
        var mounted = CTTrains.TANK_STORAGE.get().mount(h.getLevel(), be.getBlockState(), h.absolutePos(pos), be);
        h.assertTrue(Math.abs(mounted.consume(.125) - .125) < 1e-8 && mounted.fluid().getAmount() == 999
            && Math.abs(mounted.credit() - .875) < 1e-8, "Fractional consumption prepays one mB and retains the remaining diesel");
        var ops = h.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var encoded = UnderfloorTankStorage.CODEC.codec().encodeStart(ops, mounted).getOrThrow();
        var restored = UnderfloorTankStorage.CODEC.codec().parse(ops, encoded).getOrThrow();
        restored.unmount(h.getLevel(), be.getBlockState(), h.absolutePos(pos), be);
        var saved = be.saveWithFullMetadata(h.getLevel().registryAccess());
        be.loadWithComponents(saved, h.getLevel().registryAccess());
        h.assertTrue(be.tank().getFluidAmount() == 999 && Math.abs(be.fuelCredit() - .875) < 1e-8 && be.getMaterial().is(Blocks.OAK_PLANKS),
            "Actual mount codec, unmount and block reload retain fuel, fractional credit and floor material");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void anEngineWithoutFuelDoesNotDrive(GameTestHelper h) {
        var diesel = rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        diesel.train().fuelTicks = 1600;
        TrainTraction.update(h.getLevel(), diesel.train());
        h.assertTrue(diesel.train().maxSpeed() == 0 && diesel.train().fuelTicks == 0, "An engine without a dedicated fuel tank cannot start");
        diesel.train().targetSpeed = 1;
        diesel.train().approachTargetSpeed(1);
        h.assertTrue(diesel.train().speed == 0, "The native Train acceleration call cannot create power");
        diesel.train().speed = .5;
        diesel.train().targetSpeed = 0;
        diesel.train().approachTargetSpeed(1);
        h.assertTrue(diesel.train().speed < .5 && diesel.train().speed >= 0, "Braking is preserved without engine power");
        h.succeed();
    }


    @GameTest(template = "test_empty")
    public static void actualTrainAcceleratesWithDieselAndScalesWithConsist(GameTestHelper h) {
        var rig = rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        body(rig, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        var fuel = mountTank(h, rig, 1000);
        TrainTraction.update(h.getLevel(), rig.train());
        float solo = rig.train().maxSpeed();
        h.assertTrue(solo > 0, "A fueled engine has a positive attainable speed");
        rig.train().targetSpeed = solo;
        rig.train().approachTargetSpeed(1);
        TrainTraction.update(h.getLevel(), rig.train());
        rig.train().approachTargetSpeed(1);
        h.assertTrue(rig.train().speed > 0 && fuel.available() < 1000, "The actual Train method accelerates only after fuel supplies mechanical work");
        double after = fuel.available();
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(fuel.available() < after, "Fuel is consumed progressively rather than granted for free");
        rig.train().speed = solo;
        rig.train().targetSpeed = solo;
        TrainTraction.state(rig.train()).demandUntil = TrainTraction.currentTick() - 1;
        after = fuel.available();
        rig.train().approachTargetSpeed(1);
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(fuel.available() < after, "Holding a powered cruise speed still consumes fuel");
        var longTrain = rig(h, 4, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        for (int i = 0; i < 4; i++) {
            body(longTrain, i, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        }
        mountTank(h, longTrain, 1000);
        TrainTraction.update(h.getLevel(), longTrain.train());
        h.assertTrue(longTrain.train().maxSpeed() == solo
            && TrainTraction.state(longTrain.train()).assembly.performance().secondsTo95() > TrainTraction.state(rig.train()).assembly.performance().secondsTo95(),
            "One engine keeps its equipment-based speed with four carriages but takes longer to accelerate");
        var twin = rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState(), CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        body(twin, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        mountTank(h, twin, 1000);
        TrainTraction.update(h.getLevel(), twin.train());
        h.assertTrue(twin.train().maxSpeed() > solo, "A second fueled engine raises attainable speed without the old fixed ceiling");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void unloadedCarriageRetainsEngineAndConsumesTheMountedTank(GameTestHelper h) {
        var rig = rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var tank = mountTank(h, rig, 1000);
        var car = rig.train().carriages.getFirst();
        car.write(new DimensionPalette(), h.getLevel().registryAccess());
        car.getDimensional(h.getLevel()).entity = new WeakReference<>(null);
        TrainTraction.invalidate(rig.train());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(rig.train().maxSpeed() > 0, "The saved block palette restores diesel capability without loading a carriage entity");
        rig.train().targetSpeed = rig.train().maxSpeed();
        rig.train().approachTargetSpeed(1);
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(tank.available() < 1000, "Unloaded train accounting consumes the actual mounted fuel storage");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void realGraphTravelUsesDieselAndPreservesFuelWhenParked(GameTestHelper h) {
        var rig = rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var tank = mountTank(h, rig, 1000);
        var level = h.getLevel();
        var graph = new com.simibubi.create.content.trains.graph.TrackGraph();
        Vec3 origin = Vec3.atCenterOf(h.absolutePos(new BlockPos(4, 20, 4)));
        var first = new com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation(level, origin)
            .withNormal(new Vec3(0, 1, 0)).materialA(com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
        var last = new com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation(level, origin.add(0, 0, 160))
            .withNormal(new Vec3(0, 1, 0)).materialA(com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        graph.connectNodes(level, first, last, null);
        Create.RAILWAYS.putGraphWithDefaultGroup(graph);
        var n1 = graph.locateNode(first);
        var n2 = graph.locateNode(last);
        var edge = graph.getConnectionsFrom(n1).get(n2);
        var train = rig.train();
        train.graph = graph;
        var leading = train.carriages.getFirst().getLeadingPoint();
        var trailing = train.carriages.getFirst().getTrailingPoint();
        leading.node1 = trailing.node1 = n1;
        leading.node2 = trailing.node2 = n2;
        leading.edge = trailing.edge = edge;
        leading.position = 20;
        trailing.position = 18;
        train.carriages.getFirst().updateContraptionAnchors();
        try {
            TrainTraction.update(level, train);
            double previousLaunchFuel = 0;
            for (int i = 0; i < 60; i++) {
                train.manualTick = true;
                train.targetSpeed = train.maxSpeed();
                train.approachTargetSpeed(1);
                TrainTraction.update(level, train);
                previousLaunchFuel += TrainTraction.state(train).dieselWatts / 20 / 14_000;
                train.tick(level);
            }
            h.assertTrue(leading.position > 20.1 && tank.available() < 1000,
                "The actual Create Train tick moves real travelling points on a graph using diesel: distance=" + leading.position + ", fuel=" + tank.available());
            h.assertTrue(1000 - tank.available() < previousLaunchFuel * .5,
                "Starting on level track consumes less than half the old debit for the same output");

            double cruiseStart = leading.position;
            double cruiseFuel = tank.available();
            float cruiseSpeed = train.maxSpeed();
            train.speed = cruiseSpeed;
            for (int i = 0; i < 60; i++) {
                train.manualTick = true;
                train.targetSpeed = cruiseSpeed;
                train.approachTargetSpeed(1);
                TrainTraction.update(level, train);
                train.tick(level);
            }
            double economy = (leading.position - cruiseStart) / (cruiseFuel - tank.available());
            h.assertTrue(Math.abs(economy - 1.5) < .02,
                "One 300 kW engine yields about 1.5 km/L on level track at rated speed, measured " + economy + " km/L");

            double remaining = tank.available();
            train.targetSpeed = 0;
            TrainTraction.update(level, train);
            h.assertTrue(tank.available() == remaining, "Braking does not consume diesel");
            train.speed = train.targetSpeed = 0;
            TrainTraction.state(train).demandUntil = TrainTraction.currentTick() - 1;
            double parked = tank.available();
            TrainTraction.update(level, train);
            h.assertTrue(tank.available() == parked, "Parked diesel engines do not consume traction fuel");
        } finally {
            for (var entity : rig.entities()) {
                entity.discard();
            }
            Create.RAILWAYS.removeGraphAndGroup(graph);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void vvvfGraphReplacesOneLoadAndUndervoltageDeratesNativeTrain(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var rig = rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor, motor);
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        state.reading = new TrainTraction.Reading(3000, 600_000, 300_000 / .80, TrainTraction.currentTick());
        // As a train that has stood under live catenary, not one just entering it.
        state.supplyFactor = 1;
        state.supplyReadingTick = TrainTraction.currentTick();
        TrainTraction.update(h.getLevel(), rig.train());
        float full = rig.train().maxSpeed();
        h.assertTrue(full > 0 && state.ratedElectric == 300_000, "One GTO drive controls two actual CEE motors");
        rig.train().targetSpeed = 1;
        rig.train().approachTargetSpeed(1);
        TrainTraction.update(h.getLevel(), rig.train());
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        var sd = InfrastructureSavedData.load(h.getLevel());
        data.connectedWireState = sd.wireSimulationState;
        data.groundNode = new AttachedNode(901, "test_return");
        data.trainNode = new AttachedNode(901, "test_train");
        var builder = new CircuitBuilder(java.util.Set.of());
        builder.addNode(data.groundNode);
        builder.addNode(data.trainNode);
        builder.connect(data.groundNode, data.trainNode, com.george_vi.electroenergetics.simulation.electrical_properties.ElectricalProperties.resistor(100));
        Create.RAILWAYS.trains.put(rig.train().id, rig.train());
        try {
            TrainTraction.graph(new AddToElectricGraphEvent(builder, h.getLevel(), sd));
            double r = builder.getConnectionProperties(data.groundNode, data.trainNode).resistance();
            h.assertTrue(Math.abs(9_000_000 / r - (state.requestedDrive + 2000)) < .01,
                "The real CEE graph contains the work-dependent GTO demand plus auxiliaries exactly once");
        } finally {
            Create.RAILWAYS.trains.remove(rig.train().id);
        }
        state.reading = new TrainTraction.Reading(2200, 300_000, 290_000, TrainTraction.currentTick());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(rig.train().maxSpeed() < full && rig.train().maxSpeed() > 0, "Lower voltage reduces attainable speed before the CEE undervoltage cutoff");
        state.reading = new TrainTraction.Reading(0, 0, 0, TrainTraction.currentTick());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(rig.train().maxSpeed() == 0, "Disconnected and uncharged electric trains cannot start");
        h.assertTrue(CTTrains.GTO_SOUND.get().validBlocks.get().containsKey(CTBlocks.UNDERFLOOR_GTO.get())
            && CTTrains.IGBT_SOUND.get().validBlocks.get().containsKey(CTBlocks.UNDERFLOOR_IGBT.get()), "CEE sees distinct installed sound profiles");
        h.succeed();
    }

    @GameTest(template = "test_empty", timeoutTicks = 220)
    public static void actualCeeSolverMeasuresVvvfLossesAndSupplySag(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var gto = rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor);
        var igbt = rig(h, 1, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor);
        var sic = rig(h, 1, CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), motor);
        body(sic, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        body(gto, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        body(igbt, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        BlockPos battery = new BlockPos(4, 2, 6);
        h.setBlock(battery, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery")));
        TrainTraction.update(h.getLevel(), gto.train());
        TrainTraction.update(h.getLevel(), igbt.train());
        TrainTraction.update(h.getLevel(), sic.train());
        Create.RAILWAYS.trains.put(sic.train().id, sic.train());
        Create.RAILWAYS.trains.put(gto.train().id, gto.train());
        Create.RAILWAYS.trains.put(igbt.train().id, igbt.train());
        var probe = new NetworkProbe(h, battery, List.of(gto, igbt, sic));
        probe.mechanicalOutput = 200_000;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(probe);
        double[] initial = new double[2];
        h.runAfterDelay(15, () -> {
            var source = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(h.getLevel()).getDevice(h.absolutePos(battery),
                com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
            source.voltage = 3000;
            source.acFrequency = 0;
        });
        h.runAfterDelay(60, () -> {
            try {
                var g = TrainTraction.state(gto.train());
                var i = TrainTraction.state(igbt.train());
                org.slf4j.LoggerFactory.getLogger(TrainTractionGameTests.class).info("TRAIN CEE: GTO {} W at {} V, IGBT {} W at {} V", g.electricalWatts, g.voltage, i.electricalWatts, i.voltage);
                h.assertTrue(g.electricalWatts > i.electricalWatts && i.electricalWatts > TrainTraction.state(sic.train()).electricalWatts
                    && TrainTraction.state(sic.train()).electricalWatts > 100_000,
                    "The real CEE circuit supplies both loads and GTO needs more input for the same rated output");
                initial[0] = g.voltage;
                initial[1] = gto.train().maxSpeed();
                probe.lineOhms = 2;
            } catch (RuntimeException | Error failure) {
                probe.close();
                throw failure;
            }
        });
        h.runAfterDelay(110, () -> {
            try {
                var state = TrainTraction.state(gto.train());
                h.assertTrue(state.voltage < initial[0] && gto.train().maxSpeed() < initial[1],
                    "Increased supply resistance causes measured voltage sag and a lower native speed cap");
                var source = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(h.getLevel()).getDevice(h.absolutePos(battery),
                    com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
                source.voltage = 0;
            } catch (RuntimeException | Error failure) {
                probe.close();
                throw failure;
            }
        });
        h.runAfterDelay(160, () -> {
            try {
                h.assertTrue(gto.train().maxSpeed() == 0 && igbt.train().maxSpeed() == 0 && sic.train().maxSpeed() == 0, "A live loss of supply removes traction from both native trains");
                h.succeed();
            } finally {
                probe.close();
            }
        });
    }

    @GameTest(template = "test_empty", timeoutTicks = 260)
    public static void heavyTrainOnWeakFeedSettlesAboveTheCutoff(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var rig = rig(h, 1, CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), motor, motor);
        body(rig, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
        BlockPos battery = new BlockPos(4, 2, 6);
        h.setBlock(battery, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery")));
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        Create.RAILWAYS.trains.put(rig.train().id, rig.train());
        var probe = new NetworkProbe(h, battery, List.of(rig));
        // Both legs together as resistive as the train at full power: a fixed load would pull the line to 1,500 V.
        probe.lineOhms = 9_000_000 / (state.ratedElectric / state.efficiency + 2000) / 2;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(probe);
        h.runAfterDelay(15, () -> {
            var source = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(h.getLevel()).getDevice(h.absolutePos(battery),
                com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
            source.voltage = 3000;
            source.acFrequency = 0;
        });
        double[] range = {Double.MAX_VALUE, 0};
        for (int t = 160; t <= 220; t++) {
            h.runAfterDelay(t, () -> {
                range[0] = Math.min(range[0], state.voltage);
                range[1] = Math.max(range[1], state.voltage);
            });
        }
        h.runAfterDelay(225, () -> {
            try {
                double cutoff = CEEConfigs.server().voltageValues.trainMinVoltage.get();
                org.slf4j.LoggerFactory.getLogger(TrainTractionGameTests.class).info("WEAK FEED: {} to {} V, share {}, {} W", range[0], range[1], state.supplyFactor, state.electricalWatts);
                h.assertTrue(range[0] > cutoff && range[1] < cutoff + .4 * (3000 - cutoff), "The drive cuts back and holds the line above CEE's cutoff instead of collapsing it");
                h.assertTrue(state.supplyFactor > .05 && state.supplyFactor < .95 && state.electricalWatts > 100_000, "It still draws what the feed can carry");
                h.assertTrue(range[1] - range[0] < 30, "The cut-back load settles rather than swinging");
                h.succeed();
            } finally {
                probe.close();
            }
        });
    }

    @GameTest(template = "test_empty")
    public static void deadLineCarriesNoDriveAndCurrentStaysRatedAboveNominal(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var rig = rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor, motor);
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        rig.train().targetSpeed = state.assembly.performance().nominalSpeed();
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        var sd = InfrastructureSavedData.load(h.getLevel());
        data.connectedWireState = sd.wireSimulationState;
        data.groundNode = new AttachedNode(902, "test_return");
        data.trainNode = new AttachedNode(902, "test_train");
        Create.RAILWAYS.trains.put(rig.train().id, rig.train());
        try {
            state.demandUntil = TrainTraction.currentTick() + 3;
            state.reading = new TrainTraction.Reading(1500, 1_000_000, 900_000, TrainTraction.currentTick());
            TrainTraction.update(h.getLevel(), rig.train());
            h.assertTrue(state.supplyFactor == 0 && state.requestedDrive == 0, "Under CEE's cutoff the drive lets go of the line");
            h.assertTrue(Math.abs(9_000_000 / resistance(h, rig, sd) - 2000) < .01, "Only the auxiliaries stay on a line the train cannot run from");
            state.reading = new TrainTraction.Reading(6000, 1_000_000, 900_000, TrainTraction.currentTick() + 1);
            state.supplyFactor = 1;
            TrainTraction.update(h.getLevel(), rig.train());
            double rated = (state.ratedElectric / state.efficiency + 2000) / 3000;
            h.assertTrue(state.requestedDrive > 0 && 6000 / resistance(h, rig, sd) <= rated * (1 + 1e-9),
                "On a line above the nominal voltage the drive draws no more than its rated current");
            double total = state.requestedDrive + 2000 + state.air.compressorWatts();
            h.assertTrue(Math.abs(6000d * 6000 / resistance(h, rig, sd) / total - 1) < 1e-6,
                "Above the nominal voltage the drive takes the power it needs, not (V/nominal)² times it");
            state.reading = new TrainTraction.Reading(10_000, 1_000_000, 900_000, TrainTraction.currentTick() + 2);
            TrainTraction.update(h.getLevel(), rig.train());
            total = state.requestedDrive + 2000 + state.air.compressorWatts();
            h.assertTrue(state.requestedDrive > 0 && Math.abs(1e8 / resistance(h, rig, sd) / total - 1) < 1e-6,
                "A 10 kV line drives the train with the same power as the nominal one");
        } finally {
            Create.RAILWAYS.trains.remove(rig.train().id);
        }
        h.succeed();
    }

    private static double resistance(GameTestHelper h, Rig rig, InfrastructureSavedData sd) {
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        var builder = new CircuitBuilder(java.util.Set.of());
        builder.addNode(data.groundNode);
        builder.addNode(data.trainNode);
        builder.connect(data.groundNode, data.trainNode, com.george_vi.electroenergetics.simulation.electrical_properties.ElectricalProperties.resistor(100));
        TrainTraction.graph(new AddToElectricGraphEvent(builder, h.getLevel(), sd));
        return builder.getConnectionProperties(data.groundNode, data.trainNode).resistance();
    }

    @GameTest(template = "test_empty")
    public static void batteryAssistMakesUpTheCutBackAndCanBeSwitchedOff(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var rig = rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor, motor);
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        data.accumulators = 1;
        data.accumulatorCharge = 1;
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        rig.train().targetSpeed = state.assembly.performance().nominalSpeed();
        boolean configured = TractionConfig.BATTERY_ASSIST.get();
        try {
            for (boolean assist : new boolean[] {true, false}) {
                TractionConfig.BATTERY_ASSIST.set(assist);
                data.accumulatorCharge = 1;
                state.demandUntil = TrainTraction.currentTick() + 3;
                // A weak feed has cut the catenary share back to 30%.
                state.reading = new TrainTraction.Reading(2300, 1_000_000, 900_000, TrainTraction.currentTick());
                state.supplyFactor = .3;
                state.supplyReadingTick = TrainTraction.currentTick();
                TrainTraction.update(h.getLevel(), rig.train());
                double requested = state.requestedDrive / state.supplyFactor * state.efficiency;
                if (assist) {
                    h.assertTrue(state.batteryAssistWatts > 0 && Math.abs(state.mechanicalWatts - requested) < 1e-6,
                        "The accumulators make up the drive the low line voltage held back");
                    double expected = 1 - state.batteryAssistWatts / state.efficiency / 20 / TrainBraking.joulesPerCharge(state);
                    h.assertTrue(Math.abs(data.accumulatorCharge - expected) < 1e-12 && !state.usingBattery && TrainTraction.view(rig.train()).usingBattery(),
                        "Assist is paid for by its own energy, not CEE's timed off-line debit, and the monitor shows the battery working");
                    double before = data.accumulatorCharge;
                    state.brakes.beforeNative(rig.train());
                    data.accumulatorCharge += 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorChargeOnTrain.get();
                    state.brakes.afterNative(rig.train());
                    h.assertTrue(data.accumulatorCharge == before, "An assisting battery does not also take CEE's timed charge");
                } else {
                    h.assertTrue(state.batteryAssistWatts == 0 && data.accumulatorCharge == 1 && state.mechanicalWatts > 0 && state.mechanicalWatts < requested,
                        "With assist switched off the train runs on what the line gives");
                }
            }
        } finally {
            TractionConfig.BATTERY_ASSIST.set(configured);
        }
        h.succeed();
    }
}
