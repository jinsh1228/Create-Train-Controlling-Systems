package net.createtraincontrol.registry;

import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.block.SpeedLimitSignBlock;
import net.createtraincontrol.block.TrainMonitorBlock;
import net.createtraincontrol.block.UnderfloorBlock;
import net.createtraincontrol.block.entity.SpeedLimitSignBlockEntity;
import net.createtraincontrol.block.entity.TrainMonitorBlockEntity;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createtraincontrol.compat.Mods;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.computer.ControlRackBlock;
import net.createtraincontrol.computer.MicrocomputerBlock;
import net.createtraincontrol.computer.MicrocomputerEntity;
import net.createtraincontrol.computer.OpticalFiberBlock;
import net.createtraincontrol.computer.RackMemberBlock;
import net.createtraincontrol.computer.RackPortEntity;
import net.createtraincontrol.displayboard.BoardMedia;
import net.createtraincontrol.displayboard.DisplayBoardBlock;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.item.ServerRackItem;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.train.UnderfloorKind;
import net.createtraincontrol.train.dispatch.DispatchComputerBlock;
import net.createtraincontrol.train.dispatch.DispatchComputerEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CTBlocks {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateTrainControl.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateTrainControl.MOD_ID);

    public static final DeferredBlock<Block> SILICON_ORE = ore("silicon_ore", Blocks.IRON_ORE);
    public static final DeferredBlock<Block> DEEPSLATE_SILICON_ORE = ore("deepslate_silicon_ore", Blocks.DEEPSLATE_IRON_ORE);

    /** The plain LCD board has no terminals; it gets its power from the power board of its screen. */
    public static final DeferredBlock<DisplayBoardBlock> DISPLAY_BOARD = board("lcd_display_board", DisplayBoardBlock.Kind.PLAIN);
    /** The power board carries the two terminals for every board of its screen. */
    public static final DeferredBlock<DisplayBoardBlock> POWER_BOARD = board("lcd_power_board", DisplayBoardBlock.Kind.POWER);
    /** A power board with a microcomputer built in: a screen that runs on its own. */
    public static final DeferredBlock<DisplayBoardBlock> MICRO_POWER_BOARD = board("micro_lcd_power_board", DisplayBoardBlock.Kind.MICRO);
    public static final Supplier<BlockEntityType<DisplayBoardBlockEntity>> DISPLAY_BOARD_ENTITY = portedType("lcd_display_board",
        () -> BlockEntityType.Builder.of(BoardMedia::create, DISPLAY_BOARD.get(), POWER_BOARD.get(), MICRO_POWER_BOARD.get()).build(null));

    /** The common control computer: a cabinet of eighteen cells; every cell but its rear terminal is a {@link #RACK_MEMBER}. */
    public static final DeferredBlock<ControlRackBlock> SERVER_RACK = ported("server_rack", "server_rack",
        properties -> new ControlRackBlock(properties, true), metal().noOcclusion().pushReaction(PushReaction.BLOCK), ServerRackItem::new);
    public static final Supplier<BlockEntityType<ControlComputerEntity>> CONTROL_COMPUTER_ENTITY = portedType("control_computer",
        () -> BlockEntityType.Builder.of(ControlComputerEntity::new, SERVER_RACK.get()).build(null));
    public static final DeferredBlock<RackMemberBlock> RACK_MEMBER = BLOCKS.registerBlock("control_rack_member", RackMemberBlock::new,
        metal().noOcclusion().pushReaction(PushReaction.BLOCK));
    public static final Supplier<BlockEntityType<RackPortEntity>> RACK_PORT_ENTITY = portedType("rack_port",
        () -> BlockEntityType.Builder.of(RackPortEntity::new, RACK_MEMBER.get()).build(null));
    public static final DeferredBlock<MicrocomputerBlock> MICROCOMPUTER = ported("microcomputer", "microcomputer", MicrocomputerBlock::new,
        metal().noOcclusion(), BlockItem::new);
    /** The micro power board keeps a microcomputer inside its own block entity, so the type is valid for that board too. */
    public static final Supplier<BlockEntityType<MicrocomputerEntity>> MICROCOMPUTER_ENTITY = portedType("microcomputer",
        () -> BlockEntityType.Builder.of(MicrocomputerEntity::new, MICROCOMPUTER.get(), MICRO_POWER_BOARD.get()).build(null));
    public static final DeferredBlock<OpticalFiberBlock> OPTICAL_FIBER = ported("optical_fiber", "me_optical_fiber", OpticalFiberBlock::new,
        BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).noOcclusion(), BlockItem::new);

    public static final DeferredBlock<DispatchComputerBlock> DISPATCH_COMPUTER = block("rail_dispatch_computer", DispatchComputerBlock::new, metal());
    public static final Supplier<BlockEntityType<DispatchComputerEntity>> DISPATCH_ENTITY = type("rail_dispatch_computer",
        () -> BlockEntityType.Builder.of(DispatchComputerEntity::new, DISPATCH_COMPUTER.get()).build(null));

    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_DIESEL = underfloor("underfloor_diesel_engine", UnderfloorKind.DIESEL);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_GTO = underfloor("underfloor_gto_vvvf", UnderfloorKind.GTO);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_IGBT = underfloor("underfloor_igbt_vvvf", UnderfloorKind.IGBT);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_SIC = underfloor("underfloor_sic_vvvf", UnderfloorKind.SIC);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_TANK = underfloor("underfloor_fuel_tank", UnderfloorKind.TANK);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_BATTERY = underfloor("underfloor_accumulator", UnderfloorKind.BATTERY);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_MOTOR = underfloor("underfloor_motor", UnderfloorKind.MOTOR);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_ATS = underfloor("underfloor_ats", UnderfloorKind.ATS);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_COMPRESSOR = underfloor("underfloor_compressor", UnderfloorKind.COMPRESSOR);
    public static final DeferredBlock<UnderfloorBlock> UNDERFLOOR_RESISTOR = underfloor("underfloor_resistance_controller", UnderfloorKind.RESISTOR);
    public static final Supplier<BlockEntityType<UnderfloorBlockEntity>> UNDERFLOOR_ENTITY = type("underfloor_equipment",
        () -> BlockEntityType.Builder.of(UnderfloorBlockEntity::new,
            UNDERFLOOR_DIESEL.get(), UNDERFLOOR_GTO.get(), UNDERFLOOR_IGBT.get(), UNDERFLOOR_SIC.get(), UNDERFLOOR_RESISTOR.get(), UNDERFLOOR_TANK.get(),
            UNDERFLOOR_BATTERY.get(), UNDERFLOOR_MOTOR.get(), UNDERFLOOR_ATS.get(), UNDERFLOOR_COMPRESSOR.get()).build(null));
    /** Only with Steam 'n' Rails, whose monorail track it feeds. */
    public static final DeferredBlock<Block> MONORAIL_FEED = Mods.loaded("railways")
        ? block("monorail_feed", net.createtraincontrol.compat.train.MonorailFeedBlock::new, metal().noOcclusion().forceSolidOff()) : null;

    /** Placed like a Create signal: its item first picks the point of track it is aimed at. */
    public static final DeferredBlock<SpeedLimitSignBlock> SPEED_LIMIT_SIGN = block("speed_limit_sign", SpeedLimitSignBlock::new, metal().noOcclusion(),
        (block, properties) -> new com.simibubi.create.content.trains.track.TrackTargetingBlockItem(block, properties, CTTrains.SPEED_LIMIT));
    public static final Supplier<BlockEntityType<SpeedLimitSignBlockEntity>> SPEED_LIMIT_SIGN_ENTITY = type("speed_limit_sign",
        () -> BlockEntityType.Builder.of(SpeedLimitSignBlockEntity::new, SPEED_LIMIT_SIGN.get()).build(null));
    public static final DeferredBlock<TrainMonitorBlock> TRAIN_MONITOR = block("train_monitor", TrainMonitorBlock::new, metal().noOcclusion());
    public static final Supplier<BlockEntityType<TrainMonitorBlockEntity>> TRAIN_MONITOR_ENTITY = type("train_monitor",
        () -> BlockEntityType.Builder.of(TrainMonitorBlockEntity::new, TRAIN_MONITOR.get()).build(null));

    public static final DeferredBlock<LcdBlock> TRAIN_LCD = block("train_lcd", LcdBlock::new, metal().noOcclusion().dynamicShape());
    public static final DeferredBlock<LcdBlock> TRAIN_LCD_BASE = block("train_lcd_base", LcdBlock::new, metal().noOcclusion().dynamicShape());
    public static final DeferredBlock<LcdBlock> STATION_SIGN = block("station_sign", LcdBlock::new, metal().noOcclusion().dynamicShape());
    public static final Supplier<BlockEntityType<LcdBlockEntity>> TRAIN_LCD_ENTITY = type("train_lcd",
        () -> BlockEntityType.Builder.of(LcdBlockEntity::new, TRAIN_LCD.get(), TRAIN_LCD_BASE.get(), STATION_SIGN.get()).build(null));

    static {
        LegacyIds.ported(BLOCKS, "control_rack_member", "control_rack_member");
    }

    private CTBlocks() { }

    private static DeferredBlock<Block> ore(String name, Block like) {
        DeferredBlock<Block> block = BLOCKS.registerBlock(name,
            properties -> new DropExperienceBlock(UniformInt.of(0, 2), properties), BlockBehaviour.Properties.ofFullCopy(like));
        CTItems.ITEMS.registerSimpleBlockItem(block);
        return block;
    }

    private static DeferredBlock<DisplayBoardBlock> board(String name, DisplayBoardBlock.Kind kind) {
        return ported(name, name, properties -> new DisplayBoardBlock(properties, kind), metal().noOcclusion(), BlockItem::new);
    }

    /** A block taken over from Create: Frontier Science, which still has its own under the old id where it is installed. */
    private static <T extends Block> DeferredBlock<T> ported(String name, String old, Function<BlockBehaviour.Properties, T> factory,
            BlockBehaviour.Properties properties, BiFunction<T, Item.Properties, Item> item) {
        DeferredBlock<T> block = BLOCKS.registerBlock(name, factory, properties);
        CTItems.ITEMS.registerItem(name, itemProperties -> item.apply(block.get(), itemProperties));
        LegacyIds.ported(BLOCKS, old, name);
        LegacyIds.ported(CTItems.ITEMS, old, name);
        return block;
    }

    private static <T extends BlockEntityType<?>> Supplier<T> portedType(String name, Supplier<T> factory) {
        LegacyIds.ported(TYPES, name, name);
        return TYPES.register(name, factory);
    }

    private static BlockBehaviour.Properties metal() {
        return BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK);
    }

    private static DeferredBlock<UnderfloorBlock> underfloor(String name, UnderfloorKind kind) {
        return block(name, properties -> new UnderfloorBlock(properties, kind), metal().noOcclusion());
    }

    private static <T extends Block> DeferredBlock<T> block(String name, Function<BlockBehaviour.Properties, T> factory, BlockBehaviour.Properties properties) {
        DeferredBlock<T> block = BLOCKS.registerBlock(name, factory, properties);
        CTItems.ITEMS.registerSimpleBlockItem(block);
        LegacyIds.moved(BLOCKS, name);
        LegacyIds.moved(CTItems.ITEMS, name);
        return block;
    }

    private static <T extends Block> DeferredBlock<T> block(String name, Function<BlockBehaviour.Properties, T> factory,
            BlockBehaviour.Properties properties, BiFunction<T, Item.Properties, Item> item) {
        DeferredBlock<T> block = BLOCKS.registerBlock(name, factory, properties);
        CTItems.ITEMS.registerItem(name, itemProperties -> item.apply(block.get(), itemProperties));
        LegacyIds.moved(BLOCKS, name);
        LegacyIds.moved(CTItems.ITEMS, name);
        return block;
    }

    private static <T extends BlockEntityType<?>> Supplier<T> type(String name, Supplier<T> factory) {
        LegacyIds.moved(TYPES, name);
        return TYPES.register(name, factory);
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        TYPES.register(bus);
        if (MONORAIL_FEED != null) {
            bus.addListener((net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent event) ->
                event.modify(com.simibubi.create.AllBlockEntityTypes.TRACK.get(), MONORAIL_FEED.get()));
        }
    }
}
