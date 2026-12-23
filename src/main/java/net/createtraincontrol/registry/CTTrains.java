package net.createtraincontrol.registry;

import net.createtraincontrol.CreateTrainControl;

import com.george_vi.electroenergetics.CEERegistries;
import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.sound_types.ElectricTrainSoundType;
import com.simibubi.create.api.contraption.storage.fluid.MountedFluidStorageType;
import com.simibubi.create.api.registry.CreateRegistries;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createtraincontrol.train.UnderfloorTankStorage;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CTTrains {
    private static final DeferredRegister<MountedFluidStorageType<?>> STORAGES = DeferredRegister.create(CreateRegistries.MOUNTED_FLUID_STORAGE_TYPE, CreateTrainControl.MOD_ID);
    private static final DeferredRegister<ElectricTrainSoundType> SOUNDS = DeferredRegister.create(CEERegistries.ELECTRIC_TRAIN_SOUND_TYPE.key(), CreateTrainControl.MOD_ID);
    private static final DeferredRegister<net.minecraft.sounds.SoundEvent> AUDIO = DeferredRegister.create(net.minecraft.core.registries.Registries.SOUND_EVENT, CreateTrainControl.MOD_ID);
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> VVVF_AUDIO = AUDIO.register("vvvf_synth",
        () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(CreateTrainControl.location("vvvf_synth")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> BRAKE_RELEASE = AUDIO.register("brake_release",
        () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(CreateTrainControl.location("brake_release")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> BRAKE_RELEASE_E235 = AUDIO.register("brake_release_e235",
        () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(CreateTrainControl.location("brake_release_e235")));
    /** Rail joint, turnout and rolling sounds made by tools/generate_rail_audio.py; played by RailSounds and CarriageRailSoundMixin. */
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> RAIL_JOINT = rail("rail_joint");
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> RAIL_SWITCH = rail("rail_switch");
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> RAIL_FROG = rail("rail_frog");
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> RAIL_ROLLING = rail("rail_rolling");
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> RAIL_ROLLING_INSIDE = rail("rail_rolling_inside");
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> RAIL_ROAR = rail("rail_roar");
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> RAIL_FLANGE = rail("rail_flange");
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> RAIL_BRAKE_SQUEAL = rail("rail_brake_squeal");
    /** One stroke of the cab bell, rung for the driver when ATS applies or lets go of the brake. */
    /** The stream every broadcast clip plays through; its own audio comes from the clip (announce.audio.ClipSound). */
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> ANNOUNCE_STREAM = AUDIO.register("announce_stream",
        () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(net.createtraincontrol.CreateTrainControl.location("announce_stream")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> ATS_BELL = AUDIO.register("ats_bell",
        () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(CreateTrainControl.location("ats_bell")));
    /** Recorded cab handle sounds, keyed by their file names in sounds/train/handle. Only the driver hears them. */
    public static final java.util.Map<String, DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent>> HANDLE =
        java.util.stream.Stream.of("power_up", "power_down", "power_max", "power_min", "brake_apply", "brake_release", "brake_max", "brake_min", "reverser")
            .collect(java.util.stream.Collectors.toUnmodifiableMap(name -> name, name -> AUDIO.register("handle_" + name,
                () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(CreateTrainControl.location("handle_" + name)))));
    public static final DeferredHolder<MountedFluidStorageType<?>, MountedFluidStorageType<UnderfloorTankStorage>> TANK_STORAGE = STORAGES.register("underfloor_tank",
        () -> new MountedFluidStorageType<>(UnderfloorTankStorage.CODEC) {
            @Override
            public UnderfloorTankStorage mount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
                return be instanceof UnderfloorBlockEntity tank ? new UnderfloorTankStorage(tank.tank().getFluid(), tank.fuelCredit()) : null;
            }
        });
    public static final DeferredHolder<ElectricTrainSoundType, ElectricTrainSoundType> GTO_SOUND = SOUNDS.register("gto",
        () -> new ElectricTrainSoundType(() -> net.createtraincontrol.client.sound.SynthTrainSoundBehaviour.gto(), CreateTrainControl.location("gto"), () -> soundBlocks(CTBlocks.UNDERFLOOR_GTO.get(), 100)));
    public static final DeferredHolder<ElectricTrainSoundType, ElectricTrainSoundType> IGBT_SOUND = SOUNDS.register("igbt",
        () -> new ElectricTrainSoundType(() -> net.createtraincontrol.client.sound.SynthTrainSoundBehaviour.igbt(), CreateTrainControl.location("igbt"), () -> soundBlocks(CTBlocks.UNDERFLOOR_IGBT.get(), 110)));

    public static final DeferredHolder<ElectricTrainSoundType, ElectricTrainSoundType> SIC_SOUND = SOUNDS.register("sic",
        () -> new ElectricTrainSoundType(() -> net.createtraincontrol.client.sound.SynthTrainSoundBehaviour.igbt(), CreateTrainControl.location("sic"), () -> soundBlocks(CTBlocks.UNDERFLOOR_SIC.get(), 120)));

    private static final DeferredRegister<com.simibubi.create.api.contraption.storage.item.MountedItemStorageType<?>> BATTERIES =
        DeferredRegister.create(CreateRegistries.MOUNTED_ITEM_STORAGE_TYPE, CreateTrainControl.MOD_ID);
    public static final DeferredHolder<com.simibubi.create.api.contraption.storage.item.MountedItemStorageType<?>,
        com.simibubi.create.api.contraption.storage.item.MountedItemStorageType<net.createtraincontrol.train.TrainBatteryStorage>> BATTERY_STORAGE =
        BATTERIES.register("underfloor_accumulator", () -> new com.simibubi.create.api.contraption.storage.item.MountedItemStorageType<>(net.createtraincontrol.train.TrainBatteryStorage.CODEC) {
            @Override
            public net.createtraincontrol.train.TrainBatteryStorage mount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
                return be instanceof UnderfloorBlockEntity battery ? new net.createtraincontrol.train.TrainBatteryStorage(battery.batteryCharge(), "") : null;
            }
        });

    /** Where a speed limit sign takes effect on the track; saved and synced with Create's track graph. */
    public static final com.simibubi.create.content.trains.graph.EdgePointType<net.createtraincontrol.train.SpeedLimitPoint> SPEED_LIMIT =
        com.simibubi.create.content.trains.graph.EdgePointType.register(CreateTrainControl.location("speed_limit"), net.createtraincontrol.train.SpeedLimitPoint::new);

    static {
        for (String name : java.util.List.of("vvvf_synth", "brake_release", "ats_bell")) LegacyIds.moved(AUDIO, name);
        HANDLE.keySet().forEach(name -> LegacyIds.moved(AUDIO, "handle_" + name));
        LegacyIds.moved(STORAGES, "underfloor_tank");
        LegacyIds.moved(BATTERIES, "underfloor_accumulator");
        for (String name : java.util.List.of("gto", "igbt", "sic")) LegacyIds.moved(SOUNDS, name);
        // Old track graphs and schedules name these by their CFS ids (see LegacyEdgePointMixin, LegacyScheduleInstructionMixin).
        for (String name : java.util.List.of("speed_limit", "follow_dispatch", "rail_service_pattern", "direction")) LegacyIds.moved(name);
    }

    private CTTrains() { }

    private static Object2IntOpenHashMap<Block> soundBlocks(Block block, int priority) {
        var map = new Object2IntOpenHashMap<Block>();
        map.put(block, priority);
        return map;
    }

    public static void register(IEventBus bus) {
        STORAGES.register(bus);
        BATTERIES.register(bus);
        SOUNDS.register(bus);
        AUDIO.register(bus);
        bus.addListener(CTTrains::capabilities);
        bus.addListener(net.createtraincontrol.train.ConfigReload::reloading);
        bus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
            event.registrar("18").playToClient(net.createtraincontrol.train.ConfigReload.Packet.TYPE,
                net.createtraincontrol.train.ConfigReload.Packet.CODEC, net.createtraincontrol.train.ConfigReload.Packet::handle)
                .playToClient(net.createtraincontrol.train.TrainDrivePacket.TYPE,
                net.createtraincontrol.train.TrainDrivePacket.CODEC, net.createtraincontrol.train.TrainDrivePacket::handle)
                .playToClient(net.createtraincontrol.train.sound.TrainSoundPacket.TYPE, net.createtraincontrol.train.sound.TrainSoundPacket.CODEC,
                    net.createtraincontrol.train.sound.TrainSoundPacket::handle)
                .playToServer(net.createtraincontrol.train.TascSettingsPacket.TYPE, net.createtraincontrol.train.TascSettingsPacket.CODEC,
                    net.createtraincontrol.train.TascSettingsPacket::handle)
                .playToServer(net.createtraincontrol.train.MasconInputPacket.TYPE, net.createtraincontrol.train.MasconInputPacket.CODEC,
                    net.createtraincontrol.train.MasconInputPacket::handle)
                .playToServer(net.createtraincontrol.train.TrainDoorPacket.TYPE, net.createtraincontrol.train.TrainDoorPacket.CODEC,
                    net.createtraincontrol.train.TrainDoorPacket::handle)
                .playToClient(net.createtraincontrol.train.MasconStatePacket.TYPE, net.createtraincontrol.train.MasconStatePacket.CODEC,
                    net.createtraincontrol.train.MasconStatePacket::handle));
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            com.simibubi.create.api.contraption.storage.item.MountedItemStorageType.REGISTRY.register(CTBlocks.UNDERFLOOR_BATTERY.get(), BATTERY_STORAGE.get());
            com.simibubi.create.api.behaviour.movement.MovementBehaviour.REGISTRY.register(CTBlocks.TRAIN_MONITOR.get(), new net.createtraincontrol.train.TrainMonitorMovement());
            com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour.REGISTRY.register(CTBlocks.TRAIN_MONITOR.get(), new net.createtraincontrol.train.UnderfloorInteraction());
            MountedFluidStorageType.REGISTRY.register(CTBlocks.UNDERFLOOR_TANK.get(), TANK_STORAGE.get());
            var interaction = new net.createtraincontrol.train.UnderfloorInteraction();
            for (var block : java.util.List.of(CTBlocks.UNDERFLOOR_DIESEL, CTBlocks.UNDERFLOOR_GTO, CTBlocks.UNDERFLOOR_IGBT, CTBlocks.UNDERFLOOR_SIC, CTBlocks.UNDERFLOOR_RESISTOR, CTBlocks.UNDERFLOOR_COMPRESSOR, CTBlocks.UNDERFLOOR_TANK, CTBlocks.UNDERFLOOR_BATTERY, CTBlocks.UNDERFLOOR_MOTOR, CTBlocks.UNDERFLOOR_ATS)) {
                com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour.REGISTRY.register(block.get(), interaction);
            }
            if (net.createtraincontrol.compat.Mods.DIESEL_GENERATORS) {
                com.simibubi.create.api.behaviour.movement.MovementBehaviour.REGISTRY.register(CTBlocks.UNDERFLOOR_DIESEL.get(),
                    new net.createtraincontrol.compat.diesel.UnderfloorMovement());
            }
            if (net.neoforged.fml.ModList.get().isLoaded("create_train_physics")) {
                org.slf4j.LoggerFactory.getLogger(CTTrains.class).warn("Train Controlling Systems traction is disabled: create_train_physics owns train movement. Underfloor blocks remain available.");
            }
        }));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(TrainTraction.class);
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, CTBlocks.UNDERFLOOR_ENTITY.get(), (be, side) ->
            be.getBlockState().is(CTBlocks.UNDERFLOOR_TANK.get()) && side != Direction.UP ? be.tank() : null);
    }

    private static DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> rail(String name) {
        return AUDIO.register(name, () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(CreateTrainControl.location(name)));
    }
}
