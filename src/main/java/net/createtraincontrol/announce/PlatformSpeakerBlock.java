package net.createtraincontrol.announce;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.createtraincontrol.registry.CTAnnounce;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/**
 * A speaker on a station platform. It is set to a station and a platform (or every platform of the station); the
 * approach, arrival and departure broadcasts of a train play from the speakers set to where it stops, and the idle
 * broadcasts from those set to the station. A speaker set to no station (as placed before 0.1.55) belongs to the
 * station nearest it and says its own platform name. Empty hand: set it.
 */
public class PlatformSpeakerBlock extends Block implements EntityBlock, IWrenchable {
    /** The loaded platform speakers of each dimension. */
    private static final Map<ResourceKey<Level>, Set<BlockPos>> LOADED = new ConcurrentHashMap<>();

    public PlatformSpeakerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(Speakers.FACING, Direction.UP));
    }

    /** The positions of the loaded platform speakers in {@code level}. */
    public static Set<BlockPos> loaded(Level level) {
        return LOADED.getOrDefault(level.dimension(), Set.of());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(Speakers.FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(Speakers.FACING, context.getNearestLookingDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(Speakers.FACING, rotation.rotate(state.getValue(Speakers.FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(Speakers.FACING, mirror.mirror(state.getValue(Speakers.FACING)));
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer server && level.getBlockEntity(pos) instanceof Entity speaker) {
            var names = StationNames.all();
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(server, new Open(pos, speaker.station, speaker.label,
                names.stream().map(StationNames.Name::station).toList(), names.stream().map(StationNames.Name::platform).toList()));
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Entity(pos, state);
    }

    /** Server → client: shows the speaker's settings, with every station and platform it can be set to (parallel lists). */
    public record Open(BlockPos pos, String station, String platform, java.util.List<String> stations, java.util.List<String> platforms)
            implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(net.createtraincontrol.CreateTrainControl.location("platform_speaker_open"));
        private static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, java.util.List<String>> NAMES =
            net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512).apply(net.minecraft.network.codec.ByteBufCodecs.list(4096));
        public static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, Open> CODEC = net.minecraft.network.codec.StreamCodec.composite(
            BlockPos.STREAM_CODEC, Open::pos, net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512), Open::station,
            net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512), Open::platform, NAMES, Open::stations, NAMES, Open::platforms, Open::new);

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    /** Client → server: set the speaker to this station ("" for the nearest, as before) and platform ("" for all). */
    public record Assign(BlockPos pos, String station, String platform) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        public static final Type<Assign> TYPE = new Type<>(net.createtraincontrol.CreateTrainControl.location("platform_speaker_set"));
        public static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, Assign> CODEC = net.minecraft.network.codec.StreamCodec.composite(
            BlockPos.STREAM_CODEC, Assign::pos, net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512), Assign::station,
            net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512), Assign::platform, Assign::new);

        @Override
        public Type<Assign> type() {
            return TYPE;
        }
    }

    /** Set by the client side: shows the speaker's settings. */
    public static java.util.function.Consumer<Open> opener = open -> { };

    public static void register(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(Open.TYPE, Open.CODEC, (payload, context) -> opener.accept(payload));
        registrar.playToServer(Assign.TYPE, Assign.CODEC, (payload, context) -> {
            var player = context.player();
            if (player.level().isLoaded(payload.pos()) && player.position().distanceToSqr(payload.pos().getCenter()) <= 64
                && player.level().getBlockEntity(payload.pos()) instanceof Entity speaker) {
                speaker.set(payload.station(), payload.platform());
            }
        });
    }

    /** Keeps itself in {@link #loaded}, the station and platform it is set to, and (unset speakers) its platform name. */
    public static class Entity extends BlockEntity implements ChannelHolder {
        private String station = "";
        private String label = "";

        public Entity(BlockPos pos, BlockState state) {
            super(CTAnnounce.PLATFORM_SPEAKER_ENTITY.get(), pos, state);
        }

        /** The platform it is set to (empty: every platform), or for a speaker set to no station its platform's name. */
        public String label() {
            return label;
        }

        /** The station it is set to (empty: the nearest one). */
        public String station() {
            return station;
        }

        public void set(String station, String platform) {
            this.station = clip(station);
            label = clip(platform);
            setChanged();
            if (level != null) {
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
            }
        }

        private static String clip(String text) {
            String clean = text == null ? "" : text.replaceAll("\\p{Cntrl}", "").strip();
            return clean.length() > 128 ? clean.substring(0, 128) : clean;
        }

        /** Sets the platform's name; the channel of a {@link ChannelHolder} is this speaker's. */
        @Override
        public void setChannel(String channel) {
            label = TrainSignals.normalize(channel);
            setChanged();
        }

        @Override
        protected void saveAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putString("Platform", label);
            tag.putString("Station", station);
        }

        @Override
        protected void loadAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            label = clip(tag.getString("Platform"));
            station = clip(tag.getString("Station"));
        }

        /** The name is shown in the client's screen. */
        @Override
        public net.minecraft.nbt.CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider registries) {
            return saveWithoutMetadata(registries);
        }

        @Override
        public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (level != null && !level.isClientSide) {
                LOADED.computeIfAbsent(level.dimension(), key -> ConcurrentHashMap.newKeySet()).add(worldPosition.immutable());
            }
        }

        @Override
        public void setRemoved() {
            super.setRemoved();
            if (level != null && !level.isClientSide) {
                Set<BlockPos> set = LOADED.get(level.dimension());
                if (set != null) {
                    set.remove(worldPosition);
                }
            }
        }
    }
}
