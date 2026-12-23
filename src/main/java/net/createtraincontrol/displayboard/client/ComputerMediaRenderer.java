package net.createtraincontrol.displayboard.client;

import com.mojang.blaze3d.vertex.PoseStack;

import net.createtraincontrol.displayboard.BoardMedia;
import net.createtraincontrol.displayboard.ComputerApp;
import net.createtraincontrol.displayboard.ComputerApp.MediaControl;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;

/**
 * The image viewer and video player apps of the control computer. Drawn inside the app window in content units,
 * with the address bar at the top (right-click pastes the clipboard) and, for video, play and restart buttons.
 */
final class ComputerMediaRenderer {
    private static final int BACKGROUND = 0xff16191e;
    private static final int BAR = 0xff272b32;
    private static final int BAR_HOVER = 0xff323843;
    private static final int EDGE = 0xff3a404a;
    private static final int ACCENT = 0xff4cc2ff;
    private static final int INK = 0xfff2f4f7;
    private static final float Z_BACK = -.001f;
    private static final float Z_PANEL = -.002f;
    private static final float Z_EDGE = -.0025f;
    private static final float Z_PICTURE = -.003f;
    private static final float Z_GLYPH = -.005f;

    private ComputerMediaRenderer() { }

    static void render(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        render(board, pose, buffers, board.width(), board.height(), ComputerApp.VIEW_LEFT, ComputerApp.VIEW_TOP, ComputerApp.VIEW_SCALE);
    }

    static void render(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers, float w, float h,
                       float left, float top, float scale) {
        boolean video = board.activeMedia() == DisplayBoardBlockEntity.VIDEO;
        double[] screen = ComputerDesktopRenderer.aim(board);
        MediaControl hover = null;
        if (screen != null) {
            double x = board.mode() == DisplayBoardBlockEntity.MICRO ? screen[0] : (screen[0] - left) / scale;
            double y = (screen[1] - top) / scale;
            hover = MediaControl.at(x, y, w, h, video);
        }
        var v = buffers.getBuffer(RenderType.textBackground());
        ComputerDesktopRenderer.rect(v, pose, 0, 0, w, h, Z_BACK, BACKGROUND);
        String url = board.mediaUrl();

        float[] address = block(MediaControl.ADDRESS.rect(w, h, video), w, h);
        boolean addressHover = hover == MediaControl.ADDRESS;
        ComputerDesktopRenderer.rect(v, pose, address[0], address[3], address[2], address[1], Z_PANEL, addressHover ? BAR_HOVER : BAR);
        ComputerDesktopRenderer.outline(v, pose, address[0], address[3], address[2], address[1], Math.max(.004f, h * .004f), Z_EDGE,
            addressHover ? ACCENT : EDGE);
        float barHeight = address[1] - address[3];
        float pad = barHeight * .3f;
        Component shown = url.isEmpty() ? ComputerApp.label("paste_hint") : Component.literal(url);
        ComputerDesktopRenderer.text(shown, url.isEmpty() ? 0x9aa3ae : INK, address[0] + pad, address[1] - barHeight * .27f,
            address[2] - address[0] - pad * 2, barHeight * .46f, 0, false, pose, buffers);

        v = buffers.getBuffer(RenderType.textBackground());
        float[] clear = block(MediaControl.CLEAR.rect(w, h, video), w, h);
        button(v, pose, clear, hover == MediaControl.CLEAR);
        float cx = (clear[0] + clear[2]) / 2, cy = (clear[1] + clear[3]) / 2, g = barHeight * .2f, t = Math.max(.004f, barHeight * .07f);
        ComputerDesktopRenderer.line(v, pose, cx - g, cy - g, cx + g, cy + g, t, Z_GLYPH, INK);
        ComputerDesktopRenderer.line(v, pose, cx - g, cy + g, cx + g, cy - g, t, Z_GLYPH, INK);

        if (video) {
            float[] play = block(MediaControl.PLAY.rect(w, h, true), w, h);
            button(v, pose, play, hover == MediaControl.PLAY);
            float px = (play[0] + play[2]) / 2, py = (play[1] + play[3]) / 2, s = (play[1] - play[3]) * .25f;
            if (board.paused()) {
                ComputerDesktopRenderer.polygon(v, pose, Z_GLYPH, px - s * .7f, py - s, INK, px + s, py, INK, px - s * .7f, py + s, INK,
                    px - s * .7f, py + s, INK);
            } else {
                ComputerDesktopRenderer.rect(v, pose, px - s * .8f, py - s, px - s * .25f, py + s, Z_GLYPH, INK);
                ComputerDesktopRenderer.rect(v, pose, px + s * .25f, py - s, px + s * .8f, py + s, Z_GLYPH, INK);
            }
            float[] restart = block(MediaControl.RESTART.rect(w, h, true), w, h);
            button(v, pose, restart, hover == MediaControl.RESTART);
            float rx = (restart[0] + restart[2]) / 2, ry = (restart[1] + restart[3]) / 2;
            ComputerDesktopRenderer.rect(v, pose, rx - s * .9f, ry - s, rx - s * .55f, ry + s, Z_GLYPH, INK);
            ComputerDesktopRenderer.polygon(v, pose, Z_GLYPH, rx + s * .8f, ry - s, INK, rx + s * .8f, ry + s, INK, rx - s * .45f, ry, INK,
                rx - s * .45f, ry, INK);
            Component state = ComputerApp.label(board.paused() ? "paused" : "playing");
            float textLeft = restart[2] + (restart[2] - restart[0]) * .4f;
            ComputerDesktopRenderer.text(state, 0xc4ccd6, textLeft, restart[1] - (restart[1] - restart[3]) * .28f,
                w * .4f, (restart[1] - restart[3]) * .42f, 0, false, pose, buffers);
        }

        float[] area = block(MediaControl.picture(video), w, h);
        float areaW = area[2] - area[0], areaH = area[1] - area[3];
        Component message = null;
        if (!BoardMedia.available()) {
            message = Component.translatable("machine.create_train_controlling_systems.board.no_cms");
        } else if (url.isEmpty()) {
            message = ComputerApp.label(video ? "video_hint" : "image_hint");
        } else if (!BoardMedia.allowed(url)) {
            message = ComputerApp.label("url_blocked");
        } else {
            BoardPicture picture = video ? net.createtraincontrol.compat.media.client.BoardVideo.get(board) : BoardImages.get(url);
            if (picture != null) {
                float imageW = areaW, imageH = imageW * picture.height() / picture.width();
                if (imageH > areaH) {
                    imageH = areaH;
                    imageW = imageH * picture.width() / picture.height();
                }
                float x = area[0] + (areaW - imageW) / 2, y = area[3] + (areaH - imageH) / 2;
                v = buffers.getBuffer(RenderType.textBackground());
                ComputerDesktopRenderer.rect(v, pose, area[0], area[3], area[2], area[1], Z_PANEL, 0xff000000);
                BoardRenderer.quad(buffers.getBuffer(RenderType.text(picture.texture())), pose, x, y, x + imageW, y + imageH,
                    Z_PICTURE, true, 0xffffffff);
                return;
            }
            message = Component.translatable("machine.create_train_controlling_systems.board.loading");
        }
        ComputerDesktopRenderer.text(message, 0xc4ccd6, area[0] + areaW * .1f, area[3] + areaH * .55f, areaW * .8f, areaH * .07f, .5f, false,
            pose, buffers);
    }

    private static void button(com.mojang.blaze3d.vertex.VertexConsumer v, PoseStack pose, float[] r, boolean hover) {
        ComputerDesktopRenderer.rect(v, pose, r[0], r[3], r[2], r[1], Z_PANEL, hover ? BAR_HOVER : BAR);
        ComputerDesktopRenderer.outline(v, pose, r[0], r[3], r[2], r[1], Math.max(.004f, (r[1] - r[3]) * .05f), Z_EDGE, hover ? ACCENT : EDGE);
    }

    /** Converts a normalized top-left rectangle to content units: {left, top, right, bottom} with y up. */
    private static float[] block(float[] normal, float w, float h) {
        return new float[] {normal[0] * w, (1 - normal[1]) * h, normal[2] * w, (1 - normal[3]) * h};
    }
}
