package net.createtraincontrol.announce;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/**
 * Plays the in-train announcements of its train, to those aboard its own carriage only. Needs no linking; it does
 * nothing off a train. Which announcements play is set in the broadcast console.
 */
public class TrainSpeakerBlock extends Block implements IWrenchable {
    public TrainSpeakerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(Speakers.FACING, Direction.DOWN));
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

    /** Has nothing to set: it says every in-train broadcast; tells so. */
    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, net.minecraft.world.level.Level level,
            net.minecraft.core.BlockPos pos, net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (!level.isClientSide) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("create_train_controlling_systems.broadcast.assign.train")
                .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }
}
