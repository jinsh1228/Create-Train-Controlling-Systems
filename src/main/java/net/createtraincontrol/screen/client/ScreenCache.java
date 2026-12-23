package net.createtraincontrol.screen.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.logging.LogUtils;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.screen.ClockSnapshot;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.screen.ScreenDocument;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import org.lwjgl.opengl.EXTTextureFilterAnisotropic;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

public final class ScreenCache {
    public static final int MAX_SCREENS = 16;
    private static final long SCALE_DOWN_DELAY = TimeUnit.SECONDS.toNanos(2);
    private static final long RENDER_WINDOW = TimeUnit.SECONDS.toNanos(1);
    private static final float MAX_ANISOTROPY = 8;
    private static final Pattern META = Pattern.compile("<meta\\s[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern FLEXIBLE_NAME =
            Pattern.compile(
                    "name\\s*=\\s*[\"']?trainlcd-viewport[\"'\\s/>]", Pattern.CASE_INSENSITIVE);
    private static final Pattern FLEXIBLE_CONTENT =
            Pattern.compile("content\\s*=\\s*[\"']?flexible[\"'\\s/>]", Pattern.CASE_INSENSITIVE);
    private final Map<String, Entry> shared = new ConcurrentHashMap<>();
    private record ContentKey(DisplayContent content, String scope, float panelWidth, float panelHeight, boolean printed) {}
    private record Shown(DisplayContent content, String scope) {}
    /** The entry whose frame was last drawn for each screen, whatever the panel's shape. */
    private final Map<Shown, Entry> shown = new HashMap<>();
    private final Map<String, Boolean> flexiblePages = new HashMap<>();
    private float anisotropy = -1;
    private final Map<ContentKey, Entry> contents = new LinkedHashMap<>();
    private final Map<ResourceLocation, DevScreens.Page> pages = new HashMap<>();
    private final DevScreens development = new DevScreens();
    private final NativeRenderer renderer =
            new NativeRenderer(
                    Minecraft.getInstance()
                            .gameDirectory
                            .toPath()
                            .resolve("create_train_controlling_systems/lcd_renderer"));
    private final ByteBuffer upload = ByteBuffer.allocateDirect(NativeRenderer.frameBytes(NativeRenderer.MAX_SCALE));
    private volatile String clock = ClockSnapshot.pc(ZonedDateTime.now()).json();

    public ScreenCache() {
        var worker = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "CTCS LCD web renderer");
            thread.setDaemon(true);
            return thread;
        });
        worker.scheduleWithFixedDelay(this::renderActive, 0, 100, TimeUnit.MILLISECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(renderer::close, "CTCS LCD shutdown"));
    }

    /**
     * CSS size a screen lays out in. Flexible screens take the panel's aspect ratio and never get less than 512x256:
     * a panel wider than 2:1 adds width to a height of 256 CSS px, a narrower one adds height to a width of 512.
     * The added side is rounded to 8 CSS px so near-identical panels share one document. Others are always 512x256.
     */
    public record Viewport(int width, int height, boolean flexible) {
        public static final Viewport FIXED = new Viewport(NativeRenderer.WIDTH, NativeRenderer.HEIGHT, false);

        public static Viewport of(boolean flexible, float panelWidth, float panelHeight) {
            if (!flexible) return FIXED;
            float aspect = panelWidth / panelHeight;
            int width = Math.round(NativeRenderer.HEIGHT * aspect / 8) * 8;
            int height = Math.round(NativeRenderer.WIDTH / aspect / 8) * 8;
            // One of the two is always at its minimum, so the largest viewport, 512x2048, fits a 1x frame.
            return new Viewport(
                    Math.clamp(width, NativeRenderer.WIDTH, NativeRenderer.MAX_SIDE),
                    Math.clamp(height, NativeRenderer.HEIGHT, NativeRenderer.MAX_SIDE),
                    true);
        }

        public int maxScale() {
            return NativeRenderer.maxScale(width, height);
        }
    }

    /** True when the HTML opts into a panel-shaped viewport with {@code <meta name="trainlcd-viewport" content="flexible">}. */
    public static boolean flexible(String html) {
        var tags = META.matcher(html);
        while (tags.find()) {
            String tag = tags.group();
            if (FLEXIBLE_NAME.matcher(tag).find() && FLEXIBLE_CONTENT.matcher(tag).find()) return true;
        }
        return false;
    }

    /** Device pixels per CSS pixel needed to show a screen {@code height} CSS px high over {@code pixels} window pixels. */
    public static int scaleFor(double pixels, int height) {
        return (int) Math.max(1, Math.min(NativeRenderer.MAX_SCALE, Math.ceil(pixels / height)));
    }

    public Viewport viewport(DisplayContent content, ScreenContext context, float panelWidth, float panelHeight) {
        return viewport(content, context, panelWidth, panelHeight, false);
    }

    /** A printed display keeps the screen's transparency, so it gets its own document. */
    public Viewport viewport(DisplayContent content, ScreenContext context, float panelWidth, float panelHeight, boolean printed) {
        return entry(content, context.scope(), panelWidth, panelHeight, printed).viewport;
    }

    /**
     * Marks the screen as visible this frame; panels sharing one screen render at the largest requested scale,
     * capped so the frame stays within the renderer's pixel budget.
     */
    public ResourceLocation texture(DisplayContent content, ScreenContext context, float panelWidth, float panelHeight, int scale) {
        return texture(content, context, panelWidth, panelHeight, scale, false);
    }

    public ResourceLocation texture(DisplayContent content, ScreenContext context, float panelWidth, float panelHeight,
                                    int scale, boolean printed) {
        Entry entry = entry(content, context.scope(), panelWidth, panelHeight, printed);
        entry.train = context.json();
        entry.station = context.station();
        entry.facility = context.facility();
        entry.wanted.accumulateAndGet(Math.min(scale, entry.viewport.maxScale()), Math::max);
        entry.lastSeen = System.nanoTime();
        var screen = new Shown(content, context.scope() + (printed ? "\0printed" : ""));
        if (entry.texture != null) {
            if (shown.size() >= 64 && !shown.containsKey(screen)) shown.clear();
            shown.put(screen, entry);
            return entry.location;
        }
        // A flexible screen gets a new document for every panel shape, so resizing a panel in the designer would blank
        // it at each step. Until the new shape's first frame arrives, the frame of the previous shape is drawn instead,
        // stretched over the panel, and keeps updating.
        Entry previous = shown.get(screen);
        if (entry.error != null || previous == null || shared.get(previous.key) != previous) return null;
        previous.lastSeen = entry.lastSeen;
        return previous.location;
    }

    public String error(DisplayContent content, float panelWidth, float panelHeight) {
        return error(content, ScreenContext.NONE, panelWidth, panelHeight);
    }

    public String error(DisplayContent content, ScreenContext context, float panelWidth, float panelHeight) {
        return entry(content, context.scope(), panelWidth, panelHeight, false).error;
    }

    private Entry entry(DisplayContent content, String scope, float panelWidth, float panelHeight, boolean printed) {
        var remotes = ScreenClient.remotePages;
        boolean remote = remotes.owns(content.screen());
        DevScreens.Page page = remote ? remotes.get(content.screen()) : development.get(content.screen());
        if (page == null && !remote) page = pages.get(content.resource());
        String revision =
                page != null
                        ? page.revision()
                        : remote ? remotes.error(content.screen()) : "";
        ContentKey identity = new ContentKey(content, scope, panelWidth, panelHeight, printed);
        Entry known = contents.get(identity);
        if (known != null && ((!remote && page == null) || revision.equals(known.revision))) return known;
        if (known != null) {
            contents.remove(identity);
            if (!contents.containsValue(known)) {
                shared.remove(known.key);
                release(known);
            }
        }
        Entry entry;
        try {
            if (page == null && remote) throw new IOException(revision);
            if (page == null) page = localPage(content.screen());
            Viewport viewport = Viewport.of(flexible(page), panelWidth, panelHeight);
            String key = NativeRenderer.hash(page.html() + "\0" + content.data() + "\0" + scope
                    + "\0" + viewport.width() + "x" + viewport.height() + (printed ? "\0printed" : ""));
            entry = shared.get(key);
            if (entry == null) {
                if (shared.size() >= MAX_SCREENS) evictIdle();
                if (shared.size() >= MAX_SCREENS)
                    return new Entry("", "", "{}", "Too many different screens nearby");
                entry = new Entry(key, LcdFonts.apply(page.html(), content.data()), content.data(), null);
                entry.printed = printed;
                entry.viewport = viewport;
                entry.revision = page.revision();
                shared.put(key, entry);
            }
        } catch (IOException exception) {
            String error = content.resource() + ": " + exception.getMessage();
            if (!remote) LogUtils.getLogger().warn("Cannot load LCD screen {}", error);
            entry = new Entry("", "", "{}", error);
            entry.revision = revision;
        }
        if (contents.size() >= 64) contents.remove(contents.keySet().iterator().next());
        contents.put(identity, entry);
        return entry;
    }

    private boolean flexible(DevScreens.Page page) {
        if (flexiblePages.size() >= 64) flexiblePages.clear();
        return flexiblePages.computeIfAbsent(page.revision(), revision -> flexible(page.html()));
    }

    /** Frees the longest-unseen screen once it has stopped rendering, e.g. sizes left behind while resizing a panel. */
    private void evictIdle() {
        long now = System.nanoTime();
        shared.values().stream()
                .filter(entry -> now - entry.lastSeen > RENDER_WINDOW)
                .min((a, b) -> Long.compare(a.lastSeen, b.lastSeen))
                .ifPresent(this::remove);
    }

    private void remove(Entry entry) {
        shared.remove(entry.key);
        contents.values().removeIf(value -> value == entry);
        release(entry);
    }

    public DevScreens.Page localPage(String screen) throws IOException {
        var content = new DisplayContent(screen, "{}");
        var page = development.get(content.screen());
        if (page == null) page = pages.get(content.resource());
        if (page != null) return page;
        try (var input = Minecraft.getInstance().getResourceManager().open(content.resource())) {
            var document = new ScreenDocument(input.readAllBytes());
            page = new DevScreens.Page(LcdFonts.withBundledFont(document), document.hash());
        } catch (IllegalArgumentException exception) {
            throw new IOException(exception.getMessage(), exception);
        }
        pages.put(content.resource(), page);
        return page;
    }

    private void renderActive() {
        try {
            renderer.retain(new HashSet<>(shared.keySet()));
            long now = System.nanoTime();
            for (Entry entry : shared.values()) {
                if (entry.error != null || now - entry.lastSeen > RENDER_WINDOW) continue;
                // Go up immediately; go down only after the higher scale was not needed for a while,
                // so walking past a threshold does not reallocate the texture back and forth.
                int wanted = entry.wanted.getAndSet(0);
                if (wanted >= entry.scale) {
                    entry.scale = wanted;
                    entry.scaleNeeded = now;
                } else if (wanted > 0 && now - entry.scaleNeeded > SCALE_DOWN_DELAY) {
                    entry.scale = wanted;
                }
                if (entry.scale == 0) continue;
                try {
                    int scale = entry.scale;
                    Viewport viewport = entry.viewport;
                    byte[] pixels =
                            renderer.render(
                                    entry.key,
                                    entry.html,
                                    entry.data,
                                    entry.train,
                                    clock,
                                    entry.station,
                                    entry.facility,
                                    viewport.width(),
                                    viewport.height(),
                                    scale);
                    if (pixels.length == 0) continue;
                    if (entry.printed) {
                        straightAlpha(pixels);
                    } else {
                        // An LCD is opaque: what the screen leaves transparent is its dark glass.
                        for (int i = 3; i < pixels.length; i += 4) pixels[i] = -1;
                    }
                    entry.pending.set(new Frame(pixels, scale));
                } catch (IOException exception) {
                    entry.error = exception.getMessage();
                    LogUtils.getLogger().error("CTCS LCD screen {}: {}", entry.key, entry.error);
                }
            }
            if (shared.isEmpty()) renderer.stop();
        } catch (Exception exception) {
            renderer.stop();
            LogUtils.getLogger().error("CTCS LCD renderer stopped", exception);
        }
    }

    /**
     * The renderer's pixels have their colour multiplied by their alpha; Minecraft's translucent blending multiplies
     * again, which would darken the anti-aliased edges of printed text, so the colour is divided back out.
     */
    static void straightAlpha(byte[] pixels) {
        for (int i = 0; i < pixels.length; i += 4) {
            int alpha = pixels[i + 3] & 0xff;
            if (alpha == 0 || alpha == 255) continue;
            for (int c = i; c < i + 3; c++) pixels[c] = (byte) Math.min(255, ((pixels[c] & 0xff) * 255 + alpha / 2) / alpha);
        }
    }

    public void tick() {
        var snapshot = Minecraft.getInstance().level == null ? null : ScreenClient.clock.get();
        clock = (snapshot == null ? ClockSnapshot.pc(ZonedDateTime.now()) : snapshot).json();
        long now = System.nanoTime();
        Iterator<Entry> iterator = shared.values().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (now - entry.lastSeen > TimeUnit.SECONDS.toNanos(10)) {
                iterator.remove();
                contents.values().removeIf(value -> value == entry);
                release(entry);
                continue;
            }
            Frame frame = entry.pending.getAndSet(null);
            if (frame == null) continue;
            int width = entry.viewport.width() * frame.scale(), height = entry.viewport.height() * frame.scale();
            if (entry.texture == null || entry.textureScale != frame.scale()) {
                // Registering under the same location closes the previous texture.
                entry.texture = smoothTexture(width, height);
                entry.textureScale = frame.scale();
                Minecraft.getInstance().getTextureManager().register(entry.location, entry.texture);
            }
            // The renderer already sends RGBA bytes in OpenGL order, so upload them in one call
            // instead of copying pixel by pixel through the texture's NativeImage.
            upload.clear().put(frame.pixels()).flip();
            entry.texture.bind();
            GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
            NativeImage.Format.RGBA.setUnpackPixelStoreState();
            GlStateManager._texSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, MemoryUtil.memAddress(upload));
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        }
    }

    /**
     * A mipmapped texture sampled with trilinear and anisotropic filtering, so screens seen from far away or at a
     * steep angle do not shimmer. Render types reset filters with setFilter(false, false) on every draw, so this
     * texture always keeps linear mipmapped filtering instead.
     */
    private DynamicTexture smoothTexture(int width, int height) {
        var texture = new DynamicTexture(width, height, false) {
            @Override
            public void setFilter(boolean blur, boolean mipmap) {
                super.setFilter(true, true);
            }
        };
        int levels = 31 - Integer.numberOfLeadingZeros(Math.min(width, height));
        TextureUtil.prepareImage(texture.getId(), levels, width, height);
        texture.setFilter(true, true);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        if (anisotropy < 0) {
            var capabilities = GL.getCapabilities();
            anisotropy = capabilities.GL_EXT_texture_filter_anisotropic || capabilities.GL_ARB_texture_filter_anisotropic
                    ? Math.min(MAX_ANISOTROPY, GL11.glGetFloat(EXTTextureFilterAnisotropic.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT))
                    : 0;
        }
        if (anisotropy > 1) {
            GL11.glTexParameterf(GL11.GL_TEXTURE_2D, EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT, anisotropy);
        }
        return texture;
    }

    public void clear() {
        renderer.stop();
        shared.values().forEach(this::release);
        shared.clear();
        shown.clear();
        contents.clear();
        pages.clear();
        LcdFonts.clear();
    }

    private void release(Entry entry) {
        if (entry.texture != null) Minecraft.getInstance().getTextureManager().release(entry.location);
    }

    private record Frame(byte[] pixels, int scale) {}

    private static final class Entry {
        final String key;
        final String html;
        final String data;
        final ResourceLocation location;
        final AtomicReference<Frame> pending = new AtomicReference<>();
        final AtomicInteger wanted = new AtomicInteger();
        int scale;
        long scaleNeeded;
        int textureScale;
        boolean printed;
        Viewport viewport = Viewport.FIXED;
        String revision = "";
        volatile String train = "null";
        volatile String station = "null";
        volatile String facility = "null";
        volatile long lastSeen = System.nanoTime();
        volatile String error;
        DynamicTexture texture;

        Entry(String key, String html, String data, String error) {
            this.key = key;
            this.html = html;
            this.data = data;
            this.error = error;
            location = CreateTrainControl.location("screen/" + key);
        }
    }
}
