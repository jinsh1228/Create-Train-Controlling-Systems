package net.createtraincontrol.screen.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;

import net.createtraincontrol.screen.ClockSnapshot;
import net.createtraincontrol.screen.ScreenDocument;
import org.tukaani.xz.XZInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class NativeRenderer implements AutoCloseable {
    // Screens lay out in a 512x256 CSS viewport unless they are flexible (at most MAX_SIDE CSS px per side).
    // Frames render at 1..MAX_SCALE device pixels per CSS pixel and never above MAX_PIXELS device pixels.
    public static final int WIDTH = 512;
    public static final int HEIGHT = 256;
    public static final int MAX_SCALE = 3;
    public static final int MAX_SIDE = 2048;
    public static final int MAX_PIXELS = WIDTH * HEIGHT * MAX_SCALE * MAX_SCALE;
    private static final int MAX_EXECUTABLE_BYTES = 64 * 1024 * 1024;
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "CTCS LCD watchdog");
        thread.setDaemon(true);
        return thread;
    });
    private final Path cache;

    private record State(String train, String clock, String station, String facility) {}

    private final Map<String, State> opened = new HashMap<>();
    private volatile Process process;
    private DataInputStream input;
    private DataOutputStream output;

    public NativeRenderer(Path cache) {
        this.cache = cache;
    }

    public static String hash(String value) {
        return ScreenDocument.hash(value.getBytes(StandardCharsets.UTF_8));
    }

    public static int frameBytes(int scale) {
        return frameBytes(WIDTH, HEIGHT, scale);
    }

    public static int frameBytes(int width, int height, int scale) {
        return width * height * scale * scale * 4;
    }

    /** Largest device scale whose frame stays within MAX_PIXELS for this CSS size. */
    public static int maxScale(int width, int height) {
        int scale = MAX_SCALE;
        while (scale > 1 && width * height * scale * scale > MAX_PIXELS) scale--;
        return scale;
    }

    public byte[] render(String key, String html, String data) throws IOException {
        return render(key, html, data, "null");
    }

    public byte[] render(String key, String html, String data, String train) throws IOException {
        return render(key, html, data, train, MAX_SCALE);
    }

    public byte[] render(String key, String html, String data, String train, int scale) throws IOException {
        return render(key, html, data, train, ClockSnapshot.pc(ZonedDateTime.now()).json(), scale);
    }

    public byte[] render(String key, String html, String data, String train, String clock, int scale) throws IOException {
        return render(key, html, data, train, clock, WIDTH, HEIGHT, scale);
    }

    public byte[] render(String key, String html, String data, String train, String clock, int width, int height, int scale)
            throws IOException {
        return render(key, html, data, train, clock, "null", width, height, scale);
    }

    public byte[] render(String key, String html, String data, String train, String clock, String station, int width, int height, int scale)
            throws IOException {
        return render(key, html, data, train, clock, station, "null", width, height, scale);
    }

    public byte[] render(
            String key,
            String html,
            String data,
            String train,
            String clock,
            String station,
            String facility,
            int width,
            int height,
            int scale)
            throws IOException {
        if (scale < 1 || scale > maxScale(width, height))
            throw new IllegalArgumentException("scale " + scale);
        start();
        JsonObject request = new JsonObject();
        request.addProperty("key", key);
        request.addProperty("scale", scale);
        State state = new State(train, clock, station, facility);
        if (opened.containsKey(key)) {
            request.addProperty("op", state.equals(opened.get(key)) ? "frame" : "update");
            if (!state.equals(opened.get(key))) {
                request.add("train", JsonParser.parseString(train));
                request.add("clock", JsonParser.parseString(clock));
                request.add("station", JsonParser.parseString(station));
                request.add("facility", JsonParser.parseString(facility));
            }
        } else {
            request.addProperty("op", "open");
            request.addProperty("width", width);
            request.addProperty("height", height);
            request.addProperty("html", html);
            request.add("data", JsonParser.parseString(data));
            request.add("train", JsonParser.parseString(train));
            request.add("clock", JsonParser.parseString(clock));
            request.add("station", JsonParser.parseString(station));
            request.add("facility", JsonParser.parseString(facility));
        }
        byte[] pixels = exchange(request, frameBytes(width, height, scale));
        opened.put(key, state);
        return pixels;
    }

    public void retain(Set<String> keys) throws IOException {
        Process child = process;
        if (child == null || !child.isAlive()) return;
        for (String key : Set.copyOf(opened.keySet())) {
            if (keys.contains(key)) continue;
            JsonObject request = new JsonObject();
            request.addProperty("op", "close");
            request.addProperty("key", key);
            exchange(request, 0);
            opened.remove(key);
        }
    }

    private void start() throws IOException {
        Process running = process;
        if (running != null && running.isAlive()) return;
        opened.clear();
        Process child = new ProcessBuilder(executable().toString()).start();
        process = child;
        input = new DataInputStream(new BufferedInputStream(child.getInputStream()));
        output = new DataOutputStream(new BufferedOutputStream(child.getOutputStream()));
        Thread.ofVirtual()
                .name("CTCS LCD diagnostics")
                .start(
                        () -> {
                            try (var errors = child.getErrorStream()) {
                                byte[] buffer = new byte[2048];
                                int remaining = 32_768;
                                for (int length; (length = errors.read(buffer)) >= 0; ) {
                                    if (remaining <= 0) continue;
                                    int count = Math.min(length, remaining);
                                    LogUtils.getLogger()
                                            .warn(
                                                    "CTCS LCD renderer: {}",
                                                    new String(
                                                                    buffer,
                                                                    0,
                                                                    count,
                                                                    StandardCharsets.UTF_8)
                                                            .strip());
                                    remaining -= count;
                                }
                            } catch (IOException ignored) {
                            }
                        });
        var timeout = WATCHDOG.schedule(child::destroyForcibly, 10, TimeUnit.SECONDS);
        try {
            if (input.readInt() != 0x544c4344 || input.readInt() != 7)
                throw new IOException("Unsupported renderer protocol");
        } catch (IOException exception) {
            child.destroyForcibly();
            process = null;
            throw new IOException("Could not start the CTCS LCD renderer", exception);
        } finally {
            timeout.cancel(false);
        }
    }

    private byte[] exchange(JsonObject request, int frameBytes) throws IOException {
        Process child = process;
        if (child == null) throw new IOException("The CTCS LCD renderer was stopped");
        var timeout = WATCHDOG.schedule(child::destroyForcibly, 5, TimeUnit.SECONDS);
        try {
            byte[] bytes = request.toString().getBytes(StandardCharsets.UTF_8);
            output.writeInt(bytes.length);
            output.write(bytes);
            output.flush();
            int status = input.readUnsignedByte();
            int length = input.readInt();
            if (length < 0 || length > frameBytes(MAX_SCALE) || (status == 0 && length != 0 && length != frameBytes)) {
                throw new IOException("Invalid renderer response size");
            }
            byte[] result = new byte[length];
            input.readFully(result);
            if (status != 0) throw new IOException(new String(result, StandardCharsets.UTF_8));
            return result;
        } catch (IOException exception) {
            child.destroyForcibly();
            process = null;
            throw new IOException(
                    "LCD rendering failed or exceeded 5 seconds: " + exception.getMessage(),
                    exception);
        } finally {
            timeout.cancel(false);
        }
    }

    private Path executable() throws IOException {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch");
        String platform = (os.contains("win") ? "windows" : os.contains("mac") ? "macos" : "linux")
                + (arch.equals("aarch64") || arch.equals("arm64") ? "-aarch64" : "-x86_64");
        String name = os.contains("win") ? "trainlcd-renderer.exe" : "trainlcd-renderer";
        String resource = "/create_train_controlling_systems/native/" + platform + "/" + name;
        String hash;
        try (var checksum = NativeRenderer.class.getResourceAsStream(resource + ".sha256")) {
            if (checksum == null) {
                throw new IOException(
                        "This JAR has no renderer for "
                                + platform
                                + "; build the mod on this platform");
            }
            hash = new String(checksum.readNBytes(66), StandardCharsets.US_ASCII).strip();
        }
        if (!hash.matches("[a-f0-9]{64}")) {
            throw new IOException("Invalid bundled LCD renderer checksum");
        }
        Path target = cache.resolve(hash).resolve(name);
        if (!Files.isRegularFile(target) || Files.size(target) > MAX_EXECUTABLE_BYTES
                || !ScreenDocument.hash(Files.readAllBytes(target)).equals(hash)) {
            extract(resource, hash, target);
        }
        if (!os.contains("win") && !target.toFile().setExecutable(true, true)) {
            throw new IOException("Cannot make the CTCS LCD renderer executable: " + target);
        }
        return target;
    }

    private static void extract(String resource, String hash, Path target) throws IOException {
        byte[] bytes;
        try (var packed = NativeRenderer.class.getResourceAsStream(resource + ".xz")) {
            if (packed == null) {
                throw new IOException("Missing bundled LCD renderer archive");
            }
            try (var decoder = new XZInputStream(new BufferedInputStream(packed), 16 * 1024)) {
                bytes = decoder.readNBytes(MAX_EXECUTABLE_BYTES + 1);
            }
        }
        if (bytes.length == 0 || bytes.length > MAX_EXECUTABLE_BYTES || !ScreenDocument.hash(bytes).equals(hash)) {
            throw new IOException("Bundled LCD renderer does not match its checksum");
        }
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), "trainlcd-", ".tmp");
        try {
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public void stop() {
        Process child = process;
        if (child != null) {
            child.destroyForcibly();
            // A killed process can still report alive for a moment; forget it so the next frame starts a fresh one.
            process = null;
        }
    }

    @Override
    public void close() {
        Process child = process;
        if (child == null) return;
        child.destroyForcibly();
        try {
            child.waitFor(2, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
