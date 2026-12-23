package net.createtraincontrol.displayboard.client;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

import com.mojang.blaze3d.platform.NativeImage;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.displayboard.BoardMedia;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;

/** Images are client-only, bounded and never fetched or decoded from a render/server tick. CMS exposes no image API. */
public final class BoardImages {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8), task -> {
        Thread thread = new Thread(task, "CTCS board image");
        thread.setDaemon(true);
        return thread;
    });
    private static final LinkedHashMap<String, Entry> CACHE = new LinkedHashMap<>(16, .75f, true);
    private static int ids;

    private static final class Entry {
        BoardPicture picture;
        long touched = System.nanoTime();
        final long requested = touched;
        String error = "";
    }

    private BoardImages() { }

    public static BoardPicture get(String url) {
        Entry entry = CACHE.get(url);
        if (entry != null && !entry.error.isEmpty() && System.nanoTime() - entry.requested > TimeUnit.SECONDS.toNanos(30)) {
            CACHE.remove(url);
            entry = null;
        }
        if (entry == null) {
            while (CACHE.size() >= 8) {
                var iterator = CACHE.entrySet().iterator();
                Entry oldest = iterator.next().getValue();
                if (System.nanoTime() - oldest.touched < TimeUnit.SECONDS.toNanos(2)) {
                    return null;
                }
                close(oldest);
                iterator.remove();
            }
            entry = new Entry();
            CACHE.put(url, entry);
            start(url, entry);
        }
        entry.touched = System.nanoTime();
        return entry.picture;
    }

    private static void start(String url, Entry entry) {
        try {
            CompletableFuture.supplyAsync(() -> {
                try {
                    return read(url);
                } catch (Exception exception) {
                    throw new IllegalStateException(exception.getMessage(), exception);
                }
            }, WORKERS).whenComplete((image, error) -> Minecraft.getInstance().execute(() -> {
                if (error != null) {
                    entry.error = "failed";
                } else if (CACHE.get(url) != entry) {
                    image.close();
                } else {
                    var texture = CreateTrainControl.location("board_image/" + ++ids);
                    entry.picture = new BoardPicture(texture, image.getWidth(), image.getHeight());
                    Minecraft.getInstance().getTextureManager().register(texture, new DynamicTexture(image));
                }
            }));
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            entry.error = "busy";
        }
    }

    private static NativeImage read(String url) throws Exception {
        URI uri = URI.create(url);
        byte[] bytes = null;
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (!BoardMedia.allowed(uri.toString())) {
                throw new IllegalArgumentException("Host is not allowed by CMS");
            }
            var response = HTTP.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() >= 300 && response.statusCode() < 400) {
                    uri = uri.resolve(response.headers().firstValue("location").orElseThrow());
                    continue;
                }
                if (response.statusCode() != 200) {
                    throw new IllegalArgumentException("HTTP " + response.statusCode());
                }
                bytes = body.readNBytes((8 << 20) + 1);
                break;
            }
        }
        if (bytes == null || bytes.length > 8 << 20) {
            throw new IllegalArgumentException("Image exceeds the byte limit");
        }
        try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("Not an image");
            }
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 1 || h < 1 || w > 2048 || h > 2048 || (long) w * h > 2_097_152) {
                    throw new IllegalArgumentException("Image exceeds the pixel limit");
                }
                var source = reader.read(0);
                int width = Math.max(1, Math.min(w, 1024)), height = Math.max(1, h * width / w);
                if (height > 1024) {
                    height = 1024;
                    width = Math.max(1, w * height / h);
                }
                NativeImage image = new NativeImage(width, height, false);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int argb = source.getRGB(x * w / width, y * h / height);
                        image.setPixelRGBA(x, y, argb & 0xff00ff00 | (argb & 255) << 16 | argb >> 16 & 255);
                    }
                }
                return image;
            } finally {
                reader.dispose();
            }
        }
    }

    public static void sweep() {
        long now = System.nanoTime();
        CACHE.entrySet().removeIf(entry -> {
            if (now - entry.getValue().touched < TimeUnit.SECONDS.toNanos(30)) {
                return false;
            }
            close(entry.getValue());
            return true;
        });
    }

    private static void close(Entry entry) {
        if (entry.picture != null) {
            Minecraft.getInstance().getTextureManager().release(entry.picture.texture());
        }
    }

    public static void clear() {
        CACHE.values().forEach(BoardImages::close);
        CACHE.clear();
    }
}
