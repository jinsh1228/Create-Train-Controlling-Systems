package net.createtraincontrol.item.client;

import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.item.InfoLinkToolItem;
import net.createtraincontrol.registry.CTItems;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** While the info link tool is held: outlines of the chosen computer, its screens and inputs, and the range being chosen. */
public final class InfoLinkToolClient {
    private static final int SCREEN = 0x61dac5, RANGE = 0xffd36a, INPUT = 0x8fb8ff, COMPUTER = 0xffffff;

    private InfoLinkToolClient() { }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> tick());
    }

    private static void tick() {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        var level = minecraft.level;
        if (player == null || level == null) {
            return;
        }
        ItemStack stack = player.getMainHandItem().is(CTItems.INFO_LINK_TOOL.get()) ? player.getMainHandItem()
            : player.getOffhandItem().is(CTItems.INFO_LINK_TOOL.get()) ? player.getOffhandItem() : ItemStack.EMPTY;
        if (stack.isEmpty()) {
            return;
        }
        var outliner = Outliner.getInstance();
        var chosen = InfoLinkToolItem.chosen(stack, level);
        var computer = chosen != null && level.isLoaded(chosen) ? net.createtraincontrol.computer.Computers.at(level, chosen) : null;
        if (computer != null) {
            outliner.showAABB("info_link_computer", new AABB(chosen)).colored(COMPUTER).lineWidth(1 / 16f);
            int index = 0;
            for (var screen : computer.screens()) {
                if (level.isLoaded(screen) && level.getBlockEntity(screen) instanceof DisplayBoardBlockEntity board) {
                    outliner.showAABB("info_link_screen_" + index++, bounds(board)).colored(SCREEN).lineWidth(1 / 16f);
                }
            }
            index = 0;
            for (var input : computer.inputs()) {
                outliner.showAABB("info_link_input_" + index++, new AABB(input)).colored(INPUT).lineWidth(1 / 16f);
            }
            if (level.getGameTime() % 10 == 0) {
                player.displayClientMessage(InfoLinkToolItem.status(computer), true);
            }
        }
        var corner = InfoLinkToolItem.corner(stack);
        if (corner != null) {
            BlockPos target = corner;
            if (minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && level.getBlockEntity(hit.getBlockPos()) instanceof DisplayBoardBlockEntity) {
                target = hit.getBlockPos();
            }
            outliner.chaseAABB("info_link_range", new AABB(corner).minmax(new AABB(target))).colored(RANGE).lineWidth(1 / 16f);
        }
    }

    private static AABB bounds(DisplayBoardBlockEntity board) {
        var end = board.getBlockPos().relative(board.facing().getCounterClockWise(), board.width() - 1).above(board.height() - 1);
        return new AABB(board.getBlockPos()).minmax(new AABB(end));
    }
}
