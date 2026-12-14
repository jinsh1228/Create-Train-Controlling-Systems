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
 * A speaker on a station platform. Each approach and departure melody and announcement of a station plays from the
 * platform speakers nearest that station (within the rule's range), so a platform needs no setting: build the speakers
 * beside the track and the Create station and the rules do the rest.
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
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Entity(pos, state);
    }

    /** Only keeps itself in {@link #loaded}. */
    public static class Entity extends BlockEntity {
        public Entity(BlockPos pos, BlockState state) {
            super(CTAnnounce.PLATFORM_SPEAKER_ENTITY.get(), pos, state);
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
