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
 * A speaker on a station platform. The approach, arrival and departure broadcasts of a station play from the platform
 * speakers nearest that station (within the rule's range). The speaker's one setting is the name of its platform
 * (for example "1番線"), which the broadcasts say for the {@code platform} variable. Empty hand: set it.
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
        if (level.isClientSide && level.getBlockEntity(pos) instanceof Entity speaker) {
            net.createtraincontrol.announce.client.ChannelScreen.open(speaker.label, pos, "create_train_controlling_systems.screen.platform");
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Entity(pos, state);
    }

    /** Keeps itself in {@link #loaded}, and the name of its platform. */
    public static class Entity extends BlockEntity implements ChannelHolder {
        private String label = "";

        public Entity(BlockPos pos, BlockState state) {
            super(CTAnnounce.PLATFORM_SPEAKER_ENTITY.get(), pos, state);
        }

        /** The platform's name, as said in the broadcasts (empty: none). */
        public String label() {
            return label;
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
        }

        @Override
        protected void loadAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            label = TrainSignals.normalize(tag.getString("Platform"));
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
