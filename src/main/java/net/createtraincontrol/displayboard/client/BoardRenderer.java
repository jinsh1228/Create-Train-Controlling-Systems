package net.createtraincontrol.displayboard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.createtraincontrol.displayboard.ComputerApp;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.AABB;

public final class BoardRenderer implements BlockEntityRenderer<DisplayBoardBlockEntity> {
    static final ResourceLocation FONT = net.createtraincontrol.CreateTrainControl.location("lcd_board");

    public BoardRenderer(BlockEntityRendererProvider.Context context) { }

    @Override
    public void render(DisplayBoardBlockEntity board, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (!board.isController()) {
            return;
        }
        pose.pushPose();
        pose.translate(.5, .5, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - board.facing().toYRot()));
        pose.translate(.5, -.5, .248);
        // The local X direction points to the viewer's left; use screen coordinates instead.
        pose.scale(-1, 1, 1);
        double w = board.width(), h = board.height();
        quad(buffers.getBuffer(RenderType.textBackground()), pose, .035f, .035f, (float) w - .035f, (float) h - .035f, 0, false, 0xff080f13);
        if (board.powered()) {
            boolean appViewport = board.computerAppViewport();
            if (appViewport) {
                pose.pushPose();
                pose.translate(ComputerApp.VIEW_LEFT * w, ComputerApp.VIEW_BOTTOM * h, 0);
                pose.scale(ComputerApp.VIEW_SCALE, ComputerApp.VIEW_SCALE, 1);
            }
            if (board.mode() == DisplayBoardBlockEntity.MICRO) {
                MicroBoardRenderer.render(board, pose, buffers);
            } else if (board.mode() == DisplayBoardBlockEntity.SCREEN_STANDBY) {
                ComputerDesktopRenderer.standby(board, pose, buffers);
            } else if (board.mode() == DisplayBoardBlockEntity.LOGO) {
                ComputerDesktopRenderer.logo(board, pose, buffers);
            } else if (board.mode() == DisplayBoardBlockEntity.COMPUTER_BOOT) {
                ComputerDesktopRenderer.boot(board, partialTick, pose, buffers);
            } else if (board.mode() == DisplayBoardBlockEntity.COMPUTER_HOME) {
                ComputerDesktopRenderer.desktop(board, pose, buffers);
            } else if (board.mode() == DisplayBoardBlockEntity.DESKTOP_APP) {
                DesktopAppClient.render(board, pose, buffers);
            } else if (board.mode() == DisplayBoardBlockEntity.IMAGE || board.mode() == DisplayBoardBlockEntity.VIDEO) {
                ComputerMediaRenderer.render(board, pose, buffers);
            }
            if (appViewport) {
                pose.popPose();
                ComputerDesktopRenderer.window(board, pose, buffers);
            }
            if (board.startMenuOpen()) {
                ComputerDesktopRenderer.startMenu(board, pose, buffers);
            }
        }
        pose.popPose();
    }

    /** Force the shared LCD font on every run, including styled children supplied by other mods. */
    static FormattedCharSequence smoothText(Component value) {
        var ordered = value.getVisualOrderText();
        return sink -> ordered.accept((index, style, point) -> sink.accept(index, style.withFont(FONT), point));
    }

    static void quad(VertexConsumer v, PoseStack pose, float x0, float y0, float x1, float y1, float z, boolean texture, int color) {
        vertex(v, pose, x0, y0, z, 0, 1, texture, color);
        vertex(v, pose, x1, y0, z, 1, 1, texture, color);
        vertex(v, pose, x1, y1, z, 1, 0, texture, color);
        vertex(v, pose, x0, y1, z, 0, 0, texture, color);
    }

    static void vertex(VertexConsumer v, PoseStack pose, float x, float y, float z, float u, float w, boolean texture, int color) {
        v.addVertex(pose.last().pose(), x, y, z).setColor(color);
        if (texture) {
            v.setUv(u, w);
        }
        v.setLight(LightTexture.FULL_BRIGHT);
    }

    @Override
    public AABB getRenderBoundingBox(DisplayBoardBlockEntity board) {
        var end = board.getBlockPos().relative(board.facing().getCounterClockWise(), board.width() - 1).above(board.height() - 1);
        return new AABB(board.getBlockPos()).minmax(new AABB(end)).inflate(.05);
    }

    @Override
    public boolean shouldRenderOffScreen(DisplayBoardBlockEntity board) {
        return board.isController();
    }
}
