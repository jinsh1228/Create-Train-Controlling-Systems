package net.createtraincontrol.displayboard.client;

import com.mojang.blaze3d.vertex.PoseStack;

import net.createtraincontrol.computer.client.DesktopAppRenderers;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client side of the add-on desktop apps on a board. */
public final class DesktopAppClient {
    private DesktopAppClient() { }

    public static void register() {
        DisplayBoardBlockEntity.desktopClickHandler = DesktopAppClient::click;
    }

    static DesktopAppRenderers.Renderer renderer(DisplayBoardBlockEntity board) {
        return renderer(board.desktopApp());
    }

    static DesktopAppRenderers.Renderer renderer(net.createtraincontrol.displayboard.ComputerApp app) {
        return app == null ? null : DesktopAppRenderers.get(app.id());
    }

    static void render(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        var renderer = renderer(board);
        if (renderer != null && board.desktopData() != null) {
            renderer.render(board, board.desktopData(), pose, buffers);
        }
    }

    private static void click(DisplayBoardBlockEntity board, BlockPos panel, BlockHitResult hit, boolean sneaking) {
        var renderer = renderer(board);
        var point = board.appPoint(hit);
        if (renderer == null || point == null || board.desktopData() == null) {
            return;
        }
        var payload = renderer.clientClick(board, board.desktopData(), panel, (float) point.x, (float) point.y, sneaking);
        if (payload != null) {
            PacketDistributor.sendToServer(payload);
        }
    }
}
