package net.createtraincontrol.displayboard.client;

import java.util.Locale;

import com.mojang.blaze3d.vertex.PoseStack;

import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.displayboard.MicroMeasurements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;

public final class MicroBoardRenderer {
    private static final int BACKGROUND = 0xff111f2d, INK = 0xffeef6fc, SECONDARY = 0xffb9cddc, ACCENT = 0xff61dac5;
    private static final int CHART = 0xff203345, GRID = 0xff496476;

    private MicroBoardRenderer() { }

    /** The information display of a microcomputer, drawn in the app area of the screen. */
    static void render(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        float width = board.width(), contentHeight = board.height();
        var view = board.microView();
        var g = Graphics.of(pose, buffers, contentHeight);
        if (view.canvas() != null) {
            dashboard(g, view.canvas(), width, contentHeight);
            return;
        }
        g.fill(0, 0, width, contentHeight, -.001f, BACKGROUND);
        if (view.lines().isEmpty() || view.lines().stream().allMatch(line -> line.getString().isBlank())) {
            g.text(label("no_input"), width * .06f, contentHeight * .42f, width * .88f, Math.min(contentHeight * .1f, width * .08f),
                -.004f, .5f, SECONDARY);
            return;
        }
        float rowHeight = contentHeight * .9f / Math.max(4, board.height() * DisplayBoardBlockEntity.ROWS_PER_PANEL);
        for (int i = 0; i < view.lines().size(); i++) {
            float top = contentHeight * .05f + i * rowHeight;
            g.text(view.lines().get(i), width * .05f, top + rowHeight * .15f, width * .90f,
                Math.min(rowHeight * .73f, width * .10f), -.004f, 0, INK);
        }
    }

    private static void dashboard(Graphics g, CompoundTag data, float w, float h) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        var registries = level.registryAccess();
        var title = Component.Serializer.fromJson(data.getString("Title"), registries);
        var value = Component.Serializer.fromJson(data.getString("Value"), registries);
        var detail = Component.Serializer.fromJson(data.getString("Detail"), registries);
        g.fill(0, 0, w, h, -.001f, BACKGROUND);
        g.fill(.055f * w, .075f * h, .062f * w, .167f * h, -.004f, ACCENT);
        text(g, title, .082f * w, .08f * h, .86f * w, .087f * h, SECONDARY);
        text(g, value, .055f * w, .22f * h, .89f * w, .22f * h, INK);
        if (data.contains("Fill")) {
            float left = .055f * w, right = .945f * w;
            g.fill(left, .56f * h, right, .69f * h, -.003f, CHART);
            g.fill(left, .56f * h, left + (right - left) * (float) data.getDouble("Fill"), .69f * h, -.004f, data.getInt("Color"));
            if (data.contains("Low")) {
                marker(g, left, right, h, data.getDouble("Low"), 0xffe6bb77);
                marker(g, left, right, h, data.getDouble("High"), INK);
            }
        }
        if (data.contains("Samples")) {
            graph(g, data.getLongArray("Samples"), data.getString("Unit"), w, h);
        } else if (detail != null) {
            text(g, detail, .055f * w, .77f * h, .89f * w, .10f * h, SECONDARY);
        }
    }

    private static void graph(Graphics g, long[] samples, String unit, float w, float h) {
        if (samples.length < 4) {
            text(g, label("collecting"), .055f * w, .67f * h, .89f * w, .10f * h, SECONDARY);
            return;
        }
        double min = 0, max = 0;
        for (int i = 1; i < samples.length; i += 2) {
            double sample = Double.longBitsToDouble(samples[i]);
            min = Math.min(min, sample);
            max = Math.max(max, sample);
        }
        float left = .25f * w, right = .945f * w, top = .53f * h, bottom = .82f * h;
        g.fill(left, top, right, bottom, -.003f, CHART);
        float rule = Math.min(w, h) * .003f;
        g.fill(left, top, right, top + rule, -.004f, GRID);
        g.fill(left, bottom - rule, right, bottom, -.004f, GRID);
        text(g, axis(max, unit), .055f * w, top - .018f * h, .18f * w, .07f * h, SECONDARY);
        if (max != min) {
            text(g, axis(min, unit), .055f * w, bottom - .035f * h, .18f * w, .07f * h, SECONDARY);
        }
        double newest = samples[samples.length - 2], span = Math.max(1, samples[0] - newest);
        float lastX = left, lastY = bottom;
        var lines = g.buffers().getBuffer(RenderType.textBackground());
        var plot = g.pose();
        plot.pushPose();
        plot.scale(1, -1, 1);
        for (int i = 0; i < samples.length; i += 2) {
            float x = (float) (right - (right - left) * (samples[i] - newest) / span);
            float y = max == min ? bottom - rule : (float) (bottom - (bottom - top) * (Double.longBitsToDouble(samples[i + 1]) - min) / (max - min));
            if (i != 0) {
                ComputerDesktopRenderer.line(lines, plot, lastX, -lastY, x, -y, rule * 2, -.005f, ACCENT);
            }
            lastX = x;
            lastY = y;
        }
        plot.popPose();
        text(g, label("history", String.format(Locale.ROOT, "%.1f", span / 20)), left, .866f * h, right - left, .067f * h, SECONDARY);
    }

    private static Component axis(double number, String unit) {
        return Component.literal(String.format(Locale.ROOT, "%.1f %s", number, unit));
    }

    private static void marker(Graphics g, float left, float right, float height, double position, int color) {
        float x = left + (right - left) * (float) position;
        g.fill(x - (right - left) * .002f, .54f * height, x + (right - left) * .002f, .71f * height, -.005f, color);
    }

    private static Component label(String key, Object... args) {
        return MicroMeasurements.label(key, args);
    }

    private static void text(Graphics g, Component text, float x, float y, float w, float h, int color) {
        if (text != null) {
            g.text(text, x, y, w, h, -.007f, 0, color);
        }
    }

    /**
     * Draws in block units from the top-left corner of the app area, with x right, y down and negative z toward the viewer.
     */
    private record Graphics(PoseStack pose, MultiBufferSource buffers) {
        static Graphics of(PoseStack parent, MultiBufferSource buffers, float top) {
            var pose = new PoseStack();
            pose.last().pose().set(parent.last().pose());
            pose.last().normal().set(parent.last().normal());
            pose.translate(0, top, 0);
            pose.scale(1, -1, 1);
            return new Graphics(pose, buffers);
        }

        void fill(float left, float top, float right, float bottom, float z, int argb) {
            BoardRenderer.quad(buffers.getBuffer(RenderType.textBackground()), pose, left, bottom, right, top, z, false, argb);
        }

        void text(Component text, float left, float top, float width, float height, float z, float alignment, int argb) {
            Font font = Minecraft.getInstance().font;
            var glyphs = BoardRenderer.smoothText(text);
            int textWidth = Math.max(1, font.width(glyphs));
            float scale = Math.min(height / font.lineHeight, width / textWidth);
            pose.pushPose();
            pose.translate(left + (width - textWidth * scale) * alignment, top, z);
            pose.scale(scale, scale, scale);
            font.drawInBatch(glyphs, 0, 0, argb, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
    }
}
