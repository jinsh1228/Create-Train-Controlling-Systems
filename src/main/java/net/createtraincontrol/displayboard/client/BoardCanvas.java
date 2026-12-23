package net.createtraincontrol.displayboard.client;

import java.util.Locale;

import com.google.gson.JsonArray;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.displayboard.BoardBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Where a board painting goes, in blocks from the top-left corner. The same painting can go to the HTML renderer as a display list
 * ({@link ListCanvas} for the {@code create_train_controlling_systems:display_list} screen), for the smooth LCD font, or straight onto the
 * board ({@link WorldCanvas}) until that frame is ready. Text arrives already fitted: {@code em} is the font size in blocks.
 */
public interface BoardCanvas {
    /** The smooth LCD font. */
    ResourceLocation FONT = CreateTrainControl.location("lcd_board");
    /** Font size of {@link #FONT} in its own units. */
    float EM = 11;

    enum Align { LEFT, CENTER, RIGHT }

    void rect(BoardBox box, int argb);

    void outline(BoardBox box, int argb, float thickness);

    void circle(float x, float y, float radius, int argb);

    void arrow(BoardBox box, boolean right, int argb);

    /** A straight stroke from one point to another, {@code thickness} wide. */
    void line(float x0, float y0, float x1, float y1, float thickness, int argb);

    void text(String value, int argb, BoardBox box, Align align, float em);

        /** The painting as a list for the {@code display_list} HTML screen, in CSS pixels of its viewport. */
        final class ListCanvas implements BoardCanvas {
            private final JsonArray items = new JsonArray();
            private final float kx, ky, inset;

            /**
             * A canvas whose coordinates start {@code inset} blocks in from the top-left corner of the screen; {@code kx} and {@code ky}
             * are CSS pixels per block.
             */
            public ListCanvas(float kx, float ky, float inset) {
                this.kx = kx;
                this.ky = ky;
                this.inset = inset;
            }

            private JsonArray item(String kind, BoardBox box) {
                var item = new JsonArray();
                item.add(kind);
                item.add(round((box.x() - inset) * kx));
                item.add(round((box.y() - inset) * ky));
                item.add(round(box.w() * kx));
                item.add(round(box.h() * ky));
                items.add(item);
                return item;
            }

            /**
             * The renderer rounds both edges of a box to whole CSS pixels, so a line thinner than a pixel can vanish. Such
             * a line is snapped to a whole pixel and kept at least one pixel thick.
             */
            @Override
            public void rect(BoardBox box, int argb) {
                float x = (box.x() - inset) * kx, y = (box.y() - inset) * ky, w = box.w() * kx, h = box.h() * ky;
                if (w < 1.5f) {
                    x = Math.round(x + w / 2 - .5f);
                    w = Math.max(1, Math.round(w));
                }
                if (h < 1.5f) {
                    y = Math.round(y + h / 2 - .5f);
                    h = Math.max(1, Math.round(h));
                }
                var item = new JsonArray();
                item.add("r");
                item.add(round(x));
                item.add(round(y));
                item.add(round(w));
                item.add(round(h));
                item.add(color(argb));
                items.add(item);
            }

            /** Four strips on whole pixels rather than a CSS border, whose thin top and bottom edges can round away. */
            @Override
            public void outline(BoardBox box, int argb, float thickness) {
                int t = Math.max(1, Math.round(thickness * Math.min(kx, ky)));
                int x0 = Math.round((box.x() - inset) * kx), y0 = Math.round((box.y() - inset) * ky);
                int x1 = Math.round((box.right() - inset) * kx), y1 = Math.round((box.bottom() - inset) * ky);
                strip(x0, y0, x1 - x0, t, argb);
                strip(x0, y1 - t, x1 - x0, t, argb);
                strip(x0, y0, t, y1 - y0, argb);
                strip(x1 - t, y0, t, y1 - y0, argb);
            }

            private void strip(int x, int y, int w, int h, int argb) {
                var item = new JsonArray();
                item.add("r");
                item.add(x);
                item.add(y);
                item.add(w);
                item.add(h);
                item.add(color(argb));
                items.add(item);
            }

            @Override
            public void circle(float x, float y, float radius, int argb) {
                item("c", new BoardBox(x - radius, y - radius, radius * 2, radius * 2)).add(color(argb));
            }

            @Override
            public void arrow(BoardBox box, boolean right, int argb) {
                var item = item("a", box);
                item.add(right ? 1 : -1);
                item.add(color(argb));
            }

            @Override
            public void line(float x0, float y0, float x1, float y1, float thickness, int argb) {
                if (y0 == y1) {
                    // Snap both endpoints so separate strokes meeting at the same coordinate share the same pixel edge.
                    int left = Math.round((Math.min(x0, x1) - inset) * kx);
                    int right = Math.round((Math.max(x0, x1) - inset) * kx);
                    int height = Math.max(1, Math.round(thickness * Math.min(kx, ky)));
                    if (left < right) {
                        strip(left, Math.round((y0 - inset) * ky - height / 2f), right - left, height, argb);
                    }
                    return;
                }
                var item = new JsonArray();
                item.add("l");
                item.add(round((x0 - inset) * kx));
                item.add(round((y0 - inset) * ky));
                item.add(round((x1 - inset) * kx));
                item.add(round((y1 - inset) * ky));
                item.add(round(Math.max(1, thickness * Math.min(kx, ky))));
                item.add(color(argb));
                items.add(item);
            }

            @Override
            public void text(String value, int argb, BoardBox box, Align align, float em) {
                var item = item("t", box);
                item.add(value);
                item.add(color(argb));
                item.add(align.name().toLowerCase(Locale.ROOT));
                item.add(round(em * Math.min(kx, ky)));
            }

            /** The items for the {@code display_list} screen: {@code {"items": items()}}. */
            public JsonArray items() {
                return items;
            }

            private static float round(float value) {
                return Math.round(value * 100) / 100f;
            }

            private static String color(int argb) {
                int alpha = argb >>> 24;
                return alpha == 255 ? String.format(Locale.ROOT, "#%06x", argb & 0xffffff)
                    : String.format(Locale.ROOT, "rgba(%d,%d,%d,%.3f)", argb >> 16 & 0xff, argb >> 8 & 0xff, argb & 0xff, alpha / 255f);
            }
        }

        /** The painting drawn straight onto the board, later shapes in front of earlier ones. */
        final class WorldCanvas implements BoardCanvas {
            private final PoseStack pose;
            private final MultiBufferSource buffers;
            private final float height, inset;
            private int order;

            /**
             * Draws in a pose with its origin at the bottom-left corner of a screen {@code height} blocks high, Y up, with the screen's
             * top-left corner {@code inset} blocks in from the board's edge.
             */
            public WorldCanvas(PoseStack pose, MultiBufferSource buffers, float height, float inset) {
                this.pose = pose;
                this.buffers = buffers;
                this.height = height;
                this.inset = inset;
            }

            private float z() {
                return -.0003f - order++ * .0000015f;
            }

            @Override
            public void rect(BoardBox box, int argb) {
                if (box.w() <= 0 || box.h() <= 0) {
                    return;
                }
                // Keep the screen inside the board's frame.
                float x0 = Math.max(inset, box.x()), x1 = Math.min(box.right(), 1e9f), y0 = Math.max(inset, height - box.bottom()), y1 = height - box.y();
                VertexConsumer v = buffers.getBuffer(RenderType.textBackground());
                float z = z();
                vertex(v, x0, y0, z, argb);
                vertex(v, x1, y0, z, argb);
                vertex(v, x1, y1, z, argb);
                vertex(v, x0, y1, z, argb);
            }

            @Override
            public void outline(BoardBox box, int argb, float t) {
                rect(new BoardBox(box.x(), box.y(), box.w(), t), argb);
                rect(new BoardBox(box.x(), box.bottom() - t, box.w(), t), argb);
                rect(new BoardBox(box.x(), box.y(), t, box.h()), argb);
                rect(new BoardBox(box.right() - t, box.y(), t, box.h()), argb);
            }

            @Override
            public void circle(float cx, float cy, float r, int argb) {
                float z = z();
                int segments = 16;
                for (int i = 0; i < segments; i++) {
                    double a0 = Math.PI * 2 * i / segments, a1 = Math.PI * 2 * (i + 1) / segments;
                    triangle(cx, cy, cx + r * (float) Math.cos(a0), cy + r * (float) Math.sin(a0),
                        cx + r * (float) Math.cos(a1), cy + r * (float) Math.sin(a1), argb, z);
                }
            }

            @Override
            public void arrow(BoardBox box, boolean right, int argb) {
                float size = Math.min(box.w(), box.h()) * .28f;
                float cx = box.centerX(), cy = box.centerY();
                float tip = right ? cx + size * .6f : cx - size * .6f, base = right ? cx - size * .5f : cx + size * .5f;
                triangle(base, cy - size, base, cy + size, tip, cy, argb, z());
            }

            @Override
            public void line(float x0, float y0, float x1, float y1, float thickness, int argb) {
                float dx = x1 - x0, dy = y1 - y0, length = (float) Math.sqrt(dx * dx + dy * dy);
                if (length < 1e-5f) {
                    return;
                }
                float nx = -dy / length * thickness / 2, ny = dx / length * thickness / 2, z = z();
                triangle(x0 + nx, y0 + ny, x1 + nx, y1 + ny, x1 - nx, y1 - ny, argb, z);
                triangle(x0 + nx, y0 + ny, x1 - nx, y1 - ny, x0 - nx, y0 - ny, argb, z);
            }

            @Override
            public void text(String value, int argb, BoardBox box, Align align, float em) {
                Font font = Minecraft.getInstance().font;
                var glyphs = Component.literal(value).withStyle(style -> style.withFont(FONT)).getVisualOrderText();
                float scale = em / EM;
                float width = font.width(glyphs) * scale;
                float x = switch (align) {
                    case LEFT -> box.x();
                    case CENTER -> box.centerX() - width / 2;
                    case RIGHT -> box.right() - width;
                };
                pose.pushPose();
                pose.translate(x, height - box.centerY() + 4 * scale, z() - .0005f);
                pose.scale(scale, -scale, -scale);
                font.drawInBatch(glyphs, 0, 0, argb, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
                pose.popPose();
            }

            private void triangle(float x0, float y0, float x1, float y1, float x2, float y2, int argb, float z) {
                VertexConsumer v = buffers.getBuffer(RenderType.textBackground());
                float a = height - y0, b = height - y1, c = height - y2;
                if ((x1 - x0) * (c - a) - (b - a) * (x2 - x0) < 0) {
                    vertex(v, x0, a, z, argb);
                    vertex(v, x2, c, z, argb);
                    vertex(v, x1, b, z, argb);
                    vertex(v, x1, b, z, argb);
                } else {
                    vertex(v, x0, a, z, argb);
                    vertex(v, x1, b, z, argb);
                    vertex(v, x2, c, z, argb);
                    vertex(v, x2, c, z, argb);
                }
            }

            private void vertex(VertexConsumer v, float x, float y, float z, int argb) {
                v.addVertex(pose.last().pose(), x, y, z).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
            }
        }
}
