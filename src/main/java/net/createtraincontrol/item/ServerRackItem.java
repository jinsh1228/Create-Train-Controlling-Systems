package net.createtraincontrol.item;

import net.createtraincontrol.computer.RackStructure;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;

public final class ServerRackItem extends BlockItem {
    public ServerRackItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !player.mayBuild() || player.isSpectator() || context.getClickedFace() != Direction.UP) {
            return InteractionResult.PASS;
        }
        var level = context.getLevel();
        var base = context.getClickedPos().above();
        var front = context.getHorizontalDirection().getOpposite();
        if (!RackStructure.placeCabinet(level, base, front, player)) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.rack.cabinet_blocked"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            context.getItemInHand().consume(1, player);
            level.playSound(null, base, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, .8f, .85f);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
