package net.createtraincontrol.registry;

import java.util.List;
import java.util.function.Supplier;

import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.track.TrackTargetingBlockItem;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.announce.BroadcastConsoleItem;
import net.createtraincontrol.announce.PlatformSpeakerBlock;
import net.createtraincontrol.announce.TrainDetectorBlock;
import net.createtraincontrol.announce.TrainDiscReaderBlock;
import net.createtraincontrol.announce.TrainSignalReceiverBlock;
import net.createtraincontrol.announce.TrainSpeakerBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The announcement devices: train and platform speakers, the train disc reader, the train detector and signal receiver,
 * and the broadcast console. The first four of them (with the detector and receiver) came from Create: Media Systems,
 * whose ids ({@code create_media_systems:} and, from before its rename, {@code disksb:}) they answer to.
 */
public final class CTAnnounce {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateTrainControl.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateTrainControl.MOD_ID);
    private static final List<String> MEDIA_NAMESPACES = List.of("create_media_systems", "disksb");

    public static final DeferredBlock<TrainSpeakerBlock> TRAIN_SPEAKER = block("train_speaker", TrainSpeakerBlock::new,
        BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK));
    public static final DeferredBlock<PlatformSpeakerBlock> PLATFORM_SPEAKER = block("platform_speaker", PlatformSpeakerBlock::new,
        BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK));
    public static final Supplier<BlockEntityType<PlatformSpeakerBlock.Entity>> PLATFORM_SPEAKER_ENTITY = TYPES.register("platform_speaker",
        () -> BlockEntityType.Builder.of(PlatformSpeakerBlock.Entity::new, PLATFORM_SPEAKER.get()).build(null));
    public static final DeferredBlock<TrainDiscReaderBlock> TRAIN_DISC_READER = block("train_disc_reader", TrainDiscReaderBlock::new,
        BlockBehaviour.Properties.ofFullCopy(Blocks.JUKEBOX));
    public static final Supplier<BlockEntityType<TrainDiscReaderBlock.Entity>> TRAIN_DISC_READER_ENTITY = TYPES.register("train_disc_reader",
        () -> BlockEntityType.Builder.of(TrainDiscReaderBlock.Entity::new, TRAIN_DISC_READER.get()).build(null));
    /** Placed by first right-clicking a track, like Create's Train Observer. */
    public static final DeferredBlock<TrainDetectorBlock> TRAIN_DETECTOR = BLOCKS.registerBlock("train_detector", TrainDetectorBlock::new,
        BlockBehaviour.Properties.ofFullCopy(Blocks.OBSERVER).noOcclusion());
    public static final DeferredItem<TrackTargetingBlockItem> TRAIN_DETECTOR_ITEM = CTItems.ITEMS.registerItem("train_detector",
        properties -> new TrackTargetingBlockItem(TRAIN_DETECTOR.get(), properties, EdgePointType.OBSERVER));
    public static final Supplier<BlockEntityType<TrainDetectorBlock.Entity>> TRAIN_DETECTOR_ENTITY = TYPES.register("train_detector",
        () -> BlockEntityType.Builder.of(TrainDetectorBlock.Entity::new, TRAIN_DETECTOR.get()).build(null));
    public static final DeferredBlock<TrainSignalReceiverBlock> TRAIN_SIGNAL_RECEIVER = block("train_signal_receiver", TrainSignalReceiverBlock::new,
        BlockBehaviour.Properties.ofFullCopy(Blocks.REDSTONE_LAMP).lightLevel(state -> state.getValue(TrainSignalReceiverBlock.POWERED) ? 7 : 0));
    public static final Supplier<BlockEntityType<TrainSignalReceiverBlock.Entity>> TRAIN_SIGNAL_RECEIVER_ENTITY = TYPES.register("train_signal_receiver",
        () -> BlockEntityType.Builder.of(TrainSignalReceiverBlock.Entity::new, TRAIN_SIGNAL_RECEIVER.get()).build(null));
    /** Opens the broadcast console. */
    public static final DeferredItem<BroadcastConsoleItem> BROADCAST_CONSOLE = CTItems.ITEMS.registerItem("broadcast_console",
        properties -> new BroadcastConsoleItem(properties.stacksTo(1)));

    static {
        for (String name : List.of("train_speaker", "train_disc_reader", "train_detector", "train_signal_receiver")) {
            for (String namespace : MEDIA_NAMESPACES) {
                ResourceLocation old = ResourceLocation.fromNamespaceAndPath(namespace, name);
                ResourceLocation current = CreateTrainControl.location(name);
                BLOCKS.addAlias(old, current);
                CTItems.ITEMS.addAlias(old, current);
                TYPES.addAlias(old, current);
            }
        }
        // The train disc reader was the train jukebox before Create: Media Systems renamed it.
        ResourceLocation reader = CreateTrainControl.location("train_disc_reader");
        BLOCKS.addAlias(ResourceLocation.fromNamespaceAndPath("disksb", "train_jukebox"), reader);
        CTItems.ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("disksb", "train_jukebox"), reader);
        TYPES.addAlias(ResourceLocation.fromNamespaceAndPath("disksb", "train_jukebox"), reader);
    }

    private CTAnnounce() { }

    private static <T extends Block> DeferredBlock<T> block(String name, java.util.function.Function<BlockBehaviour.Properties, T> factory,
            BlockBehaviour.Properties properties) {
        DeferredBlock<T> block = BLOCKS.registerBlock(name, factory, properties);
        CTItems.ITEMS.registerSimpleBlockItem(block);
        return block;
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        TYPES.register(bus);
    }
}
