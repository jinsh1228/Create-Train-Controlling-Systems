package net.createtraincontrol.registry;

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
 * and the broadcast console. The train speaker, disc reader, detector and signal receiver came from a fork of Create:
 * Media Systems; CMS itself still has its own under its ids, so these keep theirs ({@code create_train_controlling_systems:}).
 */
public final class CTAnnounce {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateTrainControl.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateTrainControl.MOD_ID);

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

    private CTAnnounce() { }

    private static <T extends Block> DeferredBlock<T> block(String name, java.util.function.Function<BlockBehaviour.Properties, T> factory,
            BlockBehaviour.Properties properties) {
        DeferredBlock<T> block = BLOCKS.registerBlock(name, factory, properties);
        CTItems.ITEMS.registerSimpleBlockItem(block);
        return block;
    }

    /**
     * Create: Media Systems dropped its Train Speaker for this one: once it has none, its id is read as ours, so the
     * speakers placed with it (on trains too) become ours. While an older CMS still has its own, it is left alone.
     */
    static boolean cmsDroppedTrainSpeaker() {
        var cms = net.neoforged.fml.ModList.get() == null ? null : net.neoforged.fml.ModList.get().getModFileById("create_media_systems");
        return cms == null || !java.nio.file.Files.exists(cms.getFile().findResource("assets", "create_media_systems", "blockstates", "train_speaker.json"));
    }

    public static void register(IEventBus bus) {
        if (cmsDroppedTrainSpeaker()) {
            var cms = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create_media_systems", "train_speaker");
            BLOCKS.addAlias(cms, TRAIN_SPEAKER.getId());
            CTItems.ITEMS.addAlias(cms, TRAIN_SPEAKER.getId());
        }
        BLOCKS.register(bus);
        TYPES.register(bus);
    }
}
