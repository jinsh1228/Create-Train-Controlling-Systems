package net.createtraincontrol.computer;

import net.createtraincontrol.registry.CTBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class RackMemberBlock extends Block implements net.minecraft.world.level.block.EntityBlock {
    public RackMemberBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(RackStructure.LAYERS, 1));
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(RackStructure.CABINET) ? new RackPortEntity(pos, state) : null;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ControlComputerBlock.FACING);
        RackStructure.addProperties(builder);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return RackStructure.shape(state);
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return new ItemStack(state.getValue(RackStructure.CABINET) ? CTBlocks.SERVER_RACK.asItem() : net.createtraincontrol.registry.CTItems.CPU_CLUSTER.get());
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (!state.getValue(RackStructure.CABINET)) {
            if (!level.isClientSide) {
                level.removeBlock(pos, false);
            }
            return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
        }
        return net.createtraincontrol.computer.ComputerFront.press(state, level, pos, player, hit);
    }

    /** Sections of the cabinet-less stack of older versions are no longer used: they remove themselves. */
    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return !state.getValue(RackStructure.CABINET);
    }

    @Override
    protected void randomTick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (!state.getValue(RackStructure.CABINET)) {
            level.removeBlock(pos, false);
        }
    }

    @Override
    protected void tick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        randomTick(state, level, pos, random);
    }

    @Override
    protected BlockState updateShape(BlockState state, net.minecraft.core.Direction direction, BlockState neighbor,
                                     net.minecraft.world.level.LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (!state.getValue(RackStructure.CABINET)) {
            level.scheduleTick(pos, this, 1);
        }
        return state;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        super.onRemove(state, level, pos, replacement, moved);
        if (!moved && state.getValue(RackStructure.CABINET)) {
            RackStructure.removeTier(level, pos, state, replacement);
        }
    }
}
