package net.createtraincontrol.announce;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Right-click to open the broadcast console, where the approach and departure melodies and announcements and the
 * in-train announcements are set. It is the one screen of these devices, and only operators and creative players
 * may change what it sets (the server checks).
 */
public class BroadcastConsoleItem extends Item {
    public BroadcastConsoleItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide) {
            PacketDistributor.sendToServer(new BroadcastRules.Request());
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }
}
