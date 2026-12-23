package net.createtraincontrol.computer;

import java.util.Map;

import com.george_vi.electroenergetics.foundation.nodes.NodeConfigurator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ControlRackBlock extends ControlComputerBlock {
    private static final NodeConfigurator FRONT_NODES = new NodeConfigurator.Builder()
        .add(4.5f, 9, 0).add(11.5f, 9, 0).simple(Direction.NORTH);

    private static final NodeConfigurator REAR_NODES = new NodeConfigurator.Builder()
        .add(4.5f, 9, 16).add(11.5f, 9, 16).simple(Direction.NORTH);

    public ControlRackBlock(Properties properties, boolean cabinet) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(RackStructure.CABINET, cabinet)
            .setValue(RackStructure.PART, cabinet ? RackStructure.REAR_TERMINAL : 0)
            .setValue(RackStructure.LAYERS, cabinet ? 0 : 1));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        RackStructure.addProperties(builder);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return RackStructure.shape(state);
    }

    @Override
    public Map<Integer, Vec3> getNodePositions(Level level, BlockPos pos, BlockState state) {
        return nodes(state).getNodes(state.getValue(FACING));
    }

    @Override
    public Vec3 getNodePosition(Level level, BlockPos pos, BlockState state, int node) {
        return nodes(state).getNodePos(state.getValue(FACING), node);
    }

    private static NodeConfigurator nodes(BlockState state) {
        return state.getValue(RackStructure.CABINET) ? REAR_NODES : FRONT_NODES;
    }

    /** Sneaking with empty hands at the rear terminal takes the GPU card out of the bay; otherwise the front controls. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (player.isShiftKeyDown() && state.getValue(RackStructure.CABINET)
                && level.getBlockEntity(pos) instanceof net.createtraincontrol.computer.ControlComputerEntity computer
                && !computer.gpuCard().isEmpty()) {
            if (!level.isClientSide) {
                var message = net.createtraincontrol.item.GpuCardItem.remove(computer, player);
                if (message != null) {
                    player.displayClientMessage(message, true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        super.onRemove(state, level, pos, replacement, moved);
        if (!moved) {
            RackStructure.removeTier(level, pos, state, replacement);
        }
    }
}
