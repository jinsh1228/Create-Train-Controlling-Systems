package net.createtraincontrol.item;

import java.util.List;

import net.createtraincontrol.computer.RackStructure;
import net.createtraincontrol.computer.ControlComputerBlock;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** A GPU card for the server rack's GPU bay: the rack drives {@link #DISPLAY_SLOTS} screens with it and none without. One card for each rack. */
public final class GpuCardItem extends Item {
    /** Screens a card drives, and its draw at 120 V. */
    public static final int DISPLAY_SLOTS = 4;
    public static final double WATTS = 40;

    public GpuCardItem(Properties properties) {
        super(properties);
    }

    /** The rack computer a click on any part of a server rack reaches, or null. */
    public static ControlComputerEntity rackAt(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!RackStructure.isRack(state) || !state.getValue(RackStructure.CABINET)) {
            return null;
        }
        var terminal = RackStructure.cell(RackStructure.anchor(pos, state), state.getValue(ControlComputerBlock.FACING), 0,
            RackStructure.REAR_TERMINAL);
        return level.getBlockEntity(terminal) instanceof ControlComputerEntity computer && computer.isRack() ? computer : null;
    }

    /** Server: puts a card into the rack's bay; returns the message for the player. */
    public static Component install(ControlComputerEntity computer, Player player, ItemStack card) {
        if (!computer.mayLink(player)) {
            return text("denied");
        }
        if (!computer.installGpuCard(card)) {
            return text("present");
        }
        if (!player.getAbilities().instabuild) {
            card.shrink(1);
        }
        computer.getLevel().playSound(null, computer.getBlockPos(), SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, .8f, 1.2f);
        return text("installed", computer.displaySlots());
    }

    /** Server: takes the card out of the rack's bay into the player's hands; returns the message, or null when the bay is empty. */
    public static Component remove(ControlComputerEntity computer, Player player) {
        if (computer.gpuCard().isEmpty()) {
            return null;
        }
        if (!computer.mayLink(player)) {
            return text("denied");
        }
        var card = computer.removeGpuCard();
        if (!player.getInventory().add(card)) {
            player.drop(card, false);
        }
        computer.getLevel().playSound(null, computer.getBlockPos(), SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, .8f, 1.2f);
        return text("removed", computer.screens().size(), computer.displaySlots());
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !player.mayBuild() || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        var level = context.getLevel();
        var computer = rackAt(level, context.getClickedPos());
        if (computer == null) {
            if (!level.isClientSide) {
                player.displayClientMessage(text("needs_rack"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            player.displayClientMessage(install(computer, player, context.getItemInHand()), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(text("tooltip", DISPLAY_SLOTS).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("machine.create_train_controlling_systems.computer.gpu." + key, args);
    }
}
