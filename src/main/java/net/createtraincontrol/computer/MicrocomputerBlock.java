package net.createtraincontrol.computer;

import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * One block with two CEE terminals at the back. Empty hand: choose the next app. Simple GPU in hand: install it. Sneaking with an empty
 * hand: take the simple GPU out.
 */
public final class MicrocomputerBlock extends ControlComputerBlock {
    public MicrocomputerBlock(Properties properties) {
        super(properties);
    }

    @Override
    public Class<ControlComputerEntity> getBlockEntityClass() {
        return ControlComputerEntity.class;
    }

    @Override
    public BlockEntityType<? extends ControlComputerEntity> getBlockEntityType() {
        return CTBlocks.MICROCOMPUTER_ENTITY.get();
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(CTItems.SIMPLE_GPU.get())) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (player.isSpectator() || !player.mayBuild() || !level.mayInteract(player, pos)
                || !(level.getBlockEntity(pos) instanceof MicrocomputerEntity computer)) {
            return ItemInteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            if (computer.installGpu()) {
                stack.consume(1, player);
                level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, .7f, 1.2f);
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.micro.gpu_installed"), true);
            } else {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.micro.gpu_present"), true);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isSpectator() || !player.mayBuild() || !level.mayInteract(player, pos)
                || !player.getMainHandItem().isEmpty() || !(level.getBlockEntity(pos) instanceof MicrocomputerEntity computer)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            if (player.isShiftKeyDown()) {
                var gpu = computer.removeGpu();
                if (!gpu.isEmpty()) {
                    player.getInventory().placeItemBackInInventory(gpu);
                    level.playSound(null, pos, SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, .6f, 1.2f);
                }
            } else {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.micro.app_chosen",
                    computer.nextApp()), true);
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, .3f, 1.3f);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        if (!state.is(replacement.getBlock()) && !moved && level.getBlockEntity(pos) instanceof MicrocomputerEntity computer) {
            computer.dropContents();
        }
        super.onRemove(state, level, pos, replacement, moved);
    }
}
