package net.createtraincontrol.compat.media.client;

import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntUnaryOperator;

import org.haruyq.createmediasystems.api.media.client.MediaListener;
import org.haruyq.createmediasystems.api.media.client.MediaPlaybacks;

import com.mojang.blaze3d.platform.NativeImage;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.displayboard.client.BoardPicture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;

/** Supported CMS media-listener API; one pending small frame, no GL calls on a decoder thread. */
public final class BoardVideo {
    private record Frame(int width, int height, int[] pixels) { }
    private static final LinkedHashMap<BlockPos, Listener> LISTENERS = new LinkedHashMap<>(8, .75f, true);
    private static int ids;

    private static final class Listener implements MediaListener {
        final String url;
        final AtomicReference<Frame> pending = new AtomicReference<>();
        volatile boolean closed;
        long lastFrame, touched;
        DynamicTexture texture;
        BoardPicture picture;

        Listener(String url) {
            this.url = url;
        }

        @Override
        public void picture(int width, int height, IntUnaryOperator pixel, long micros) {
            long now = System.nanoTime();
            if (closed || now - lastFrame < TimeUnit.MILLISECONDS.toNanos(50) || width < 1 || height < 1) {
                return;
            }
            lastFrame = now;
            int w = Math.min(width, 512), h = Math.max(1, height * w / width);
            if (h > 288) {
                h = 288;
                w = Math.max(1, width * h / height);
            }
            int[] copy = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int rgb = pixel.applyAsInt(y * height / h * width + x * width / w);
                    copy[y * w + x] = 0xff000000 | (rgb & 255) << 16 | rgb & 0xff00 | rgb >> 16 & 255;
                }
            }
            pending.set(new Frame(w, h, copy));
        }

        @Override
        public void restarted() {
            pending.set(null);
        }

        void upload() {
            Frame frame = pending.getAndSet(null);
            if (frame == null) {
                return;
            }
            if (picture == null || picture.width() != frame.width || picture.height() != frame.height) {
                release();
                texture = new DynamicTexture(new NativeImage(frame.width, frame.height, false));
                var id = CreateTrainControl.location("board_video/" + ++ids);
                picture = new BoardPicture(id, frame.width, frame.height);
                Minecraft.getInstance().getTextureManager().register(id, texture);
            }
            NativeImage image = texture.getPixels();
            for (int y = 0; y < frame.height; y++) {
                for (int x = 0; x < frame.width; x++) {
                    image.setPixelRGBA(x, y, frame.pixels[y * frame.width + x]);
                }
            }
            texture.upload();
        }

        void release() {
            if (picture != null) {
                Minecraft.getInstance().getTextureManager().release(picture.texture());
            }
            picture = null;
            texture = null;
        }

        void close() {
            closed = true;
            pending.set(null);
            release();
        }
    }

    private BoardVideo() { }

    public static BoardPicture get(DisplayBoardBlockEntity board) {
        BlockPos pos = board.getBlockPos();
        Listener listener = LISTENERS.get(pos);
        if (listener != null && !listener.url.equals(board.mediaUrl())) {
            listener.close();
            LISTENERS.remove(pos);
            listener = null;
        }
        if (listener == null) {
            while (LISTENERS.size() >= 4) {
                var iterator = LISTENERS.entrySet().iterator();
                Listener oldest = iterator.next().getValue();
                if (System.nanoTime() - oldest.touched < TimeUnit.SECONDS.toNanos(2)) {
                    return null;
                }
                oldest.close();
                iterator.remove();
            }
            listener = new Listener(board.mediaUrl());
            LISTENERS.put(pos, listener);
        }
        listener.touched = System.nanoTime();
        if (!board.paused()) {
            MediaPlaybacks.follow(pos, board.mediaUrl(), listener);
        }
        listener.upload();
        return listener.picture;
    }

    public static void sweep() {
        long now = System.nanoTime();
        LISTENERS.entrySet().removeIf(entry -> {
            if (now - entry.getValue().touched < TimeUnit.SECONDS.toNanos(2)) {
                return false;
            }
            entry.getValue().close();
            return true;
        });
    }

    public static void clear() {
        LISTENERS.values().forEach(Listener::close);
        LISTENERS.clear();
    }
}
