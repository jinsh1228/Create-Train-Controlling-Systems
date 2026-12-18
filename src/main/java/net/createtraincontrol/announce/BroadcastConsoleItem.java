package net.createtraincontrol.announce;

import java.util.UUID;
import net.createtraincontrol.announce.audio.AudioPackets;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Right-click to open the broadcast console, where the approach and departure melodies and announcements and the
 * in-train announcements are set. It is the one screen of these devices, and only operators and creative players
 * may change what it sets (the server checks). The console keeps the broadcast it was put away on; a right-click on
 * a platform speaker with it makes that speaker say that one of its kind (sneaking: clears what is set there).
 */
public class BroadcastConsoleItem extends Item {
    private static final String KEY = "create_train_controlling_systems.broadcast.assign.";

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

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        boolean platform = level.getBlockState(context.getClickedPos()).getBlock() instanceof PlatformSpeakerBlock;
        boolean train = level.getBlockState(context.getClickedPos()).getBlock() instanceof TrainSpeakerBlock;
        if (!platform && !train) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && context.getPlayer() instanceof ServerPlayer player) {
            player.displayClientMessage(train ? Component.translatable(KEY + "train").withStyle(ChatFormatting.YELLOW)
                : assign(player, context.getItemInHand(), (PlatformSpeakerBlock.Entity) level.getBlockEntity(context.getClickedPos())), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static Component assign(ServerPlayer player, ItemStack console, PlatformSpeakerBlock.Entity speaker) {
        if (!AudioPackets.mayEdit(player)) {
            return Component.translatable("create_train_controlling_systems.broadcast.permission").withStyle(ChatFormatting.RED);
        }
        if (speaker == null) {
            return Component.empty();
        }
        if (player.isShiftKeyDown()) {
            speaker.assign(null, null);
            return Component.translatable(KEY + "cleared");
        }
        UUID id = selected(console);
        if (id == null) {
            return Component.translatable(KEY + "none").withStyle(ChatFormatting.RED);
        }
        BroadcastRule rule = BroadcastRules.snapshot().stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
        if (rule == null) {
            return Component.translatable(KEY + "unsaved").withStyle(ChatFormatting.RED);
        }
        if (!rule.kind().platform) {
            return Component.translatable(KEY + "interior").withStyle(ChatFormatting.RED);
        }
        speaker.assign(rule.kind(), rule.id());
        return Component.translatable(KEY + "done", Component.translatable("create_train_controlling_systems.broadcast.kind."
            + rule.kind().name().toLowerCase(java.util.Locale.ROOT)), summary(rule));
    }

    /** The first words of a rule, to tell which one was set. */
    static String summary(BroadcastRule rule) {
        String text = rule.synth() && !rule.lines().isEmpty() ? rule.lines().getFirst()
            : rule.parts().stream().map(p -> p.type() == Part.Type.TEXT ? p.text() : p.audio()).filter(t -> !t.isEmpty()).findFirst().orElse("");
        return text.length() > 24 ? text.substring(0, 24) + "…" : text;
    }

    /** The broadcast the console was last put away on, or null. */
    public static UUID selected(ItemStack console) {
        var tag = console.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.hasUUID("Rule") ? tag.getUUID("Rule") : null;
    }

    /** Keeps {@code rule} (null: none) on the console the player holds. */
    static void select(ServerPlayer player, UUID rule) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof BroadcastConsoleItem) {
                CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                    if (rule == null) {
                        tag.remove("Rule");
                    } else {
                        tag.putUUID("Rule", rule);
                    }
                });
                return;
            }
        }
    }
}
