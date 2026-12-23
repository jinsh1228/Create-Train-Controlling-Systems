package net.createtraincontrol.item;

import net.createtraincontrol.computer.RackStructure;
import net.createtraincontrol.computer.ControlComputerBlock;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

public final class RackClusterItem extends Item {
    public RackClusterItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !player.mayBuild() || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var state = level.getBlockState(pos);
        if (!RackStructure.isRack(state)) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.rack.needs_cabinet"), true);
            }
            return InteractionResult.FAIL;
        }
        var front = state.getValue(ControlComputerBlock.FACING);
        var base = RackStructure.anchor(pos, state);
        boolean cabinet = state.getValue(RackStructure.CABINET);
        if (!cabinet) {
            return InteractionResult.FAIL;
        }
        if (!RackStructure.addCluster(level, base, front, player, cabinet)) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.rack.blocked"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            context.getItemInHand().consume(1, player);
            level.playSound(null, base, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, .8f, 1);
            int installed = RackStructure.installed(level, base, front, cabinet);
            if (installed == RackStructure.CAPACITY) {
            }
            player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.rack.trays",
                installed, RackStructure.CAPACITY), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
