package net.createtraincontrol.client;

import java.util.Locale;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.createtraincontrol.block.TrainMonitorBlock;
import net.createtraincontrol.block.entity.TrainMonitorBlockEntity;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

public class TrainMonitorRenderer implements BlockEntityRenderer<TrainMonitorBlockEntity> {
    private static final int WHITE = 0xffe5e4cf, DIM = 0xff71858b, CYAN = 0xff6bd0cf, GREEN = 0xff9fcd7d, RED = 0xffef9869;

    public TrainMonitorRenderer(BlockEntityRendererProvider.Context context) { }

    @Override
    public int getViewDistance() {
        return 32;
    }

    @Override
    public void render(TrainMonitorBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        draw(be.getBlockState(), be.view(), pose, buffers);
    }

    public static void draw(BlockState state, TrainTraction.View view, PoseStack pose, MultiBufferSource buffers) {
        if (view == null || !view.enabled() || !view.powered()) {
            return;
        }
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - state.getValue(TrainMonitorBlock.FACING).toYRot()));
        pose.translate(-.5, 0, -.5);
        pose.translate(.5, .25, 9d / 16);
        pose.mulPose(Axis.XP.rotationDegrees(22.5f));
        pose.translate(-.5, -.25, -9d / 16);
        pose.translate(15d / 16, 15d / 16, 8.8 / 16);
        pose.scale(-14f / 16 / 160, -10f / 16 / 112, 1);
        rectangle(pose, buffers, 0, 0, 160, 112, 0xff0b151c, 0);
        rectangle(pose, buffers, 1, 1, 159, 15, 0xff25343c);
        text(pose, buffers, "CFS", 5, 4, WHITE, .8f);
        String supply = view.usingBattery() ? "battery" : view.gridAvailable() ? "grid" : "standby";
        text(pose, buffers, label(supply), 35, 4, view.usingBattery() ? RED : GREEN, .8f);
        text(pose, buffers, label(view.automatic() ? "auto" : "manual"), 119, 4, CYAN, .7f);
        double range = Math.max(160, Math.ceil(view.nominalSpeed() * 72 / 40) * 40);
        double speed = view.currentSpeed() * 72;
        for (int i = 0; i <= 32; i++) {
            double angle = Math.toRadians(150 + i * 240d / 32);
            float x1 = 44 + (float)Math.cos(angle) * 36;
            float y1 = 59 + (float)Math.sin(angle) * 36;
            float x2 = 44 + (float)Math.cos(angle) * (i % 4 == 0 ? 29 : 33);
            float y2 = 59 + (float)Math.sin(angle) * (i % 4 == 0 ? 29 : 33);
            line(pose, buffers, x1, y1, x2, y2, i * range / 32 > view.maxSpeed() * 72 ? DIM : WHITE);
        }
        for (int i = 0; i <= 4; i++) {
            double angle = Math.toRadians(150 + i * 60);
            text(pose, buffers, Long.toString(Math.round(range * i / 4)),
                41 + (float)Math.cos(angle) * 25, 56 + (float)Math.sin(angle) * 25, DIM, .6f);
        }
        double needle = Math.toRadians(150 + Math.clamp(speed / range, 0, 1) * 240);
        line(pose, buffers, 44, 59, 44 + (float)Math.cos(needle) * 27, 59 + (float)Math.sin(needle) * 27, WHITE);
        rectangle(pose, buffers, 42, 57, 46, 61, CYAN);
        text(pose, buffers, String.format(Locale.ROOT, "%3d", Math.round(speed)), 20, 75, WHITE, 1.8f);
        text(pose, buffers, "km/h", 62, 88, DIM, .65f);
        rectangle(pose, buffers, 87, 20, 88, 96, DIM);
        text(pose, buffers, label("voltage"), 93, 20, DIM, .75f);
        text(pose, buffers, String.format(Locale.ROOT, "%.2f kV", view.voltage() / 1000), 93, 31, CYAN, 1.0f);
        text(pose, buffers, label(view.regenerationWatts() > 0 ? "regeneration" : "input"), 93, 46, DIM, .7f);
        text(pose, buffers, Math.round((view.regenerationWatts() > 0 ? view.regenerationWatts() : view.electricWatts()) / 1000) + " kW", 93, 56, WHITE, .9f);
        text(pose, buffers, label("battery"), 93, 70, DIM, .7f);
        double fraction = view.batteries() > 0 ? Math.clamp(view.batteryCharge() / view.batteries(), 0, 1) : 0;
        rectangle(pose, buffers, 93, 81, 154, 88, 0xff34434b);
        rectangle(pose, buffers, 94, 82, 94 + (float)(fraction * 59), 87, fraction < .2 ? RED : GREEN, -.0008f);
        text(pose, buffers, view.batteries() == 0 ? "--" : Math.round(fraction * 100) + "%", 112, 90, WHITE, .7f);
        rectangle(pose, buffers, 0, 99, 160, 112, 0xff25343c);
        text(pose, buffers, "MAX " + Math.round(view.maxSpeed() * 72), 4, 102, RED, .75f);
        text(pose, buffers, String.format(Locale.ROOT, "%.1f t", view.kilograms() / 1000), 66, 102, DIM, .7f);
        text(pose, buffers, label(view.currentSpeed() < 1e-4 ? "stop" : view.regenerationWatts() > 0 ? "regen" : view.braking() ? "brake" : view.mechanicalWatts() > 0 ? "drive" : "coast"), 119, 102, CYAN, .7f);
        pose.popPose();
    }

    private static String label(String key) {
        return Component.translatable("machine.create_train_controlling_systems.monitor." + key).getString();
    }

    private static void text(PoseStack pose, MultiBufferSource buffers, String value, float x, float y, int color, float scale) {
        pose.pushPose();
        pose.translate(x, y, -.0012);
        pose.scale(scale, scale, 1);
        Minecraft.getInstance().font.drawInBatch(value, 0, 0, color, false, pose.last().pose(), buffers,
            Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    private static void rectangle(PoseStack pose, MultiBufferSource buffers, float left, float top, float right, float bottom, int color) {
        rectangle(pose, buffers, left, top, right, bottom, color, -.0004f);
    }

    private static void rectangle(PoseStack pose, MultiBufferSource buffers, float left, float top, float right, float bottom, int color, float depth) {
        var vertices = buffers.getBuffer(RenderType.debugQuads());
        var matrix = pose.last().pose();
        vertices.addVertex(matrix, left, top, depth).setColor(color);
        vertices.addVertex(matrix, left, bottom, depth).setColor(color);
        vertices.addVertex(matrix, right, bottom, depth).setColor(color);
        vertices.addVertex(matrix, right, top, depth).setColor(color);
    }

    private static void line(PoseStack pose, MultiBufferSource buffers, float x1, float y1, float x2, float y2, int color) {
        var vertices = buffers.getBuffer(RenderType.debugQuads());
        var matrix = pose.last().pose();
        float dx = x2 - x1, dy = y2 - y1;
        float length = Math.max(.001f, (float)Math.sqrt(dx * dx + dy * dy));
        float nx = -dy / length * .6f, ny = dx / length * .6f;
        vertices.addVertex(matrix, x1 + nx, y1 + ny, -.0006f).setColor(color);
        vertices.addVertex(matrix, x2 + nx, y2 + ny, -.0006f).setColor(color);
        vertices.addVertex(matrix, x2 - nx, y2 - ny, -.0006f).setColor(color);
        vertices.addVertex(matrix, x1 - nx, y1 - ny, -.0006f).setColor(color);
    }
}
