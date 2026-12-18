package net.createtraincontrol.client.mascon;

import net.createtraincontrol.CreateTrainControl;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.train.MasconClientConfig;
import net.createtraincontrol.train.MasconNotch;
import net.createtraincontrol.train.TrainProtection;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Cab instrumentation drawn from live train readings. The panel is painted with Java2D at the window's own pixel size and shown as
 * one texture, so curves and text stay smooth at every GUI scale. It is repainted only when a displayed value changes, and at
 * most thirty times a second.
 * What lies ahead is shown apart from the panel, each part in a texture of its own: rows at the upper right, a stop position
 * bar at the right edge and the next signal at the left.
 * The layout is tried out in tools/hud-mock.html; coordinates are GUI units at hudScale 1.
 */
public final class MasconHud {
    private static final int WIDTH = 190;
    private static final int HEIGHT = 116;
    private static final ResourceLocation TEXTURE = CreateTrainControl.location("mascon_hud");
    private static final Color WHITE = new Color(0xF2F5F4);
    private static final Color MUTED = new Color(0x99F2F5F4, true);
    private static final Color DIM = new Color(0x66F2F5F4, true);
    private static final Color INK = new Color(0x101B22);
    private static final Color FACE = new Color(0x8C080C10, true);
    private static final Color OUTLINE = new Color(0x8C000000, true);
    private static final Color POWER = new Color(0xF6C453);
    private static final Color BRAKE = new Color(0x3FB6F3);
    private static final Color EMERGENCY = new Color(0xFF5A5A);
    private static final Color LIMIT = new Color(0xF59A23);
    private static final Color REGENERATION = new Color(0x6EE07A);
    private static final Color ROW = new Color(236, 238, 238, 209);
    private static final Color LABEL = new Color(0x3A4044);
    private static final Color RED = new Color(0xE02A1F);
    private static final Color AMBER = new Color(0xF07D1C);
    private static final Color PLATE = new Color(0x3FAE4A);
    /** A four-lamp signal from the top: yellow, yellow, red, green. */
    private static final Color[] LAMPS = {new Color(0xFFC21A), new Color(0xFFC21A), new Color(0xFF3B30), new Color(0x2FE6A6)};
    /** Width of the rows at the upper right. */
    private static final double ROWS = 78;
    private static final Layer AHEAD = new Layer("mascon_hud_ahead");
    private static final Layer STOP = new Layer("mascon_hud_stop");
    private static final Layer SIGNAL = new Layer("mascon_hud_signal");
    // ponytail: system fonts, so the look follows the OS. Bundle a font file if every platform must match.
    private static final String[][] FAMILIES = {{"Segoe UI", "Helvetica Neue", "Noto Sans", "DejaVu Sans"}, {"Yu Gothic UI", "Hiragino Sans", "Noto Sans CJK JP"}, {}};
    /** [upright, italic][Latin, Japanese, any script]. */
    private static final Font[][] FONTS = new Font[2][FAMILIES.length];
    private static final FontRenderContext LAYOUT = new FontRenderContext(null, true, true);
    private static final Map<Run, Glyphs> GLYPHS = new HashMap<>();
    private static long lastFrame;
    private static UUID lastTrain;
    private static double speed;
    private static double fullScale = 100;
    private static Frame painted;
    private static long paintedAt;
    private static BufferedImage canvas;
    private static BufferedImage backdrop;
    private static Frame backdropFor;
    private static DynamicTexture texture;

    static {
        for (int italic = 0; italic < 2; italic++) {
            for (int script = 0; script < FAMILIES.length; script++) {
                FONTS[italic][script] = face(italic == 0 ? Font.BOLD : Font.BOLD | Font.ITALIC, FAMILIES[script]);
            }
        }
    }

    /** Everything the panel shows, already rounded to what is visible, so equal frames reuse the texture. */
    private record Frame(int width, int height, double scale, String language, int speed, int limit, int allowed, int ats, int notch, int reverser,
            double voltage, double kilowatts, double regeneration, double fullScale, String device, boolean waiting, boolean tasc,
            int mainReservoir, int brakeCylinder, boolean compressor) { }

    /** The rows at the upper right; a missing figure is Integer.MIN_VALUE. The grade is in tenths per mille. */
    /** How far through its flash the next limit is, from 0 to 1, and when that was. */
    private static double flash;
    private static long flashAt;

    private record Rows(double scale, String language, String station, int limit, int next, int distance, int grade) { }

    /** The stop position bar, with its pin this many pixels down its texture. */
    private record Bar(double scale, int pin) { }

    /** The next signal: its lit lamp counted from the top, -1 for none, and its distance. */
    private record Signal(double scale, int lit, int metres) { }

    /** One more texture beside the panel, painted again when what it shows changes and at most thirty times a second. */
    private static final class Layer {
        private final ResourceLocation id;
        private Object shown;
        private long shownAt;
        private BufferedImage image;
        private DynamicTexture texture;

        private Layer(String name) {
            id = CreateTrainControl.location(name);
        }

        /** Paints in GUI units from the layer's corner and shows it with that corner at this window pixel. */
        private void show(GuiGraphics g, Object key, double width, double height, double scale, double x, double y, java.util.function.Consumer<Graphics2D> painter) {
            int w = (int)Math.ceil(width * scale);
            int h = (int)Math.ceil(height * scale);
            long now = System.nanoTime();
            boolean resized = image == null || image.getWidth() != w || image.getHeight() != h;
            if (resized || !key.equals(shown) && now - shownAt >= 33_000_000L) {
                if (resized) {
                    image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                    texture = new DynamicTexture(w, h, false);
                    Minecraft.getInstance().getTextureManager().register(id, texture);
                } else {
                    Arrays.fill(pixels(image), 0);
                }
                Graphics2D pen = image.createGraphics();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                pen.scale(scale, scale);
                painter.accept(pen);
                pen.dispose();
                upload(image, texture);
                shown = key;
                shownAt = now;
            }
            double gui = Minecraft.getInstance().getWindow().getGuiScale();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.pose().pushPose();
            g.pose().scale((float)(1 / gui), (float)(1 / gui), 1);
            g.blit(id, (int)Math.round(x), (int)Math.round(y), 0, 0, w, h, w, h);
            g.pose().popPose();
        }
    }

    private record Run(String value, double size, boolean italic) { }

    /** A text outline with its baseline starting at the origin, its dark edge, its advance width and the x of its last painted column. */
    private record Glyphs(Shape outline, Shape edge, double width, double right) { }

    private MasconHud() { }

    public static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        var train = MasconClient.train();
        if (!MasconClient.visible() || train == null || mc.options.hideGui || mc.screen != null) {
            return;
        }
        var view = TrainTraction.monitorView(train.id);
        double actual = MasconClient.displayedSpeed() * 72;
        long now = System.nanoTime();
        if (!train.id.equals(lastTrain)) {
            speed = actual;
            lastTrain = train.id;
            fullScale = 100;
        } else {
            double dt = Math.clamp((now - lastFrame) / 1e9, 0, .1);
            speed += (actual - speed) * (1 - Math.exp(-dt * 12));
        }
        lastFrame = now;
        double max = MasconClient.speedLimit() * 72;
        draw(graphics, speed, max, MasconClient.pattern() * 72, MasconClient.ats(), MasconClient.displayedNotch(), MasconClient.reverser(),
            view == null ? Double.NaN : view.voltage(), view == null ? Double.NaN : view.electricWatts(),
            view == null ? Double.NaN : view.regenerationWatts(), MasconClient.deviceStatus(), MasconClient.waiting() || view == null,
            view == null ? Double.NaN : view.mainReservoirKpa(), view == null ? Double.NaN : view.brakeCylinderKpa(), view != null && view.compressorRunning());
        var ahead = MasconClient.ahead();
        ahead(graphics, ahead.station(), MasconClient.stationDistance(), ahead.limit() * 72, ahead.nextLimit() * 72, ahead.nextLimitWarning(), ahead.grade(), ahead.signal(),
            ahead.signalDistance());
        String cut = noDrive(max, MasconClient.waiting() || view == null, view == null ? Double.NaN : view.mainReservoirKpa());
        if (cut != null) {
            graphics.drawCenteredString(mc.font, MasconClient.text(cut), graphics.guiWidth() / 2, graphics.guiHeight() - 94, 0xFFFF5A5A);
        }
        if (com.simibubi.create.content.trains.TrainHUD.currentPrompt != null
            && com.simibubi.create.content.trains.TrainHUD.promptKeepAlive > 0) {
            graphics.drawCenteredString(mc.font, com.simibubi.create.content.trains.TrainHUD.currentPrompt,
                graphics.guiWidth() / 2, graphics.guiHeight() - 82, 0xFFF2F5F4);
        }
    }

    /** Why the drive gives no power, as a lang key under mascon., or null while it has power or the reading is not in. */
    static String noDrive(double limitKmh, boolean waiting, double mainReservoirKpa) {
        if (waiting || limitKmh > 0) {
            return null;
        }
        // Below RESTORE the MR cut may still hold; it lets go again at RESTORE.
        return mainReservoirKpa < net.createtraincontrol.train.TrainAir.RESTORE ? "no_drive_air" : "no_drive_power";
    }

    /**
     * The limit is what the drive allows and sets the dial's range; the pattern is what the track allows here and now.
     * The marker shows the lower of the two.
     */
    public static void draw(GuiGraphics g, double velocity, double limit, double pattern, int ats, int notch, int reverser, double voltage,
            double watts, double recovered, String device, boolean waiting, double mainReservoir, double brakeCylinder, boolean compressor) {
        Minecraft mc = Minecraft.getInstance();
        double gui = mc.getWindow().getGuiScale();
        double scale = scale(g);
        // ponytail: the bar's full scale doubles to follow the largest reading seen on this train. Send the rated input in
        // TrainTraction.View if bars must be comparable between trains.
        double peak = Math.max(Double.isFinite(watts) ? watts : 0, Double.isFinite(recovered) ? recovered : 0) / 1000;
        while (fullScale < peak) {
            fullScale *= 2;
        }
        Frame frame = new Frame((int)Math.ceil(WIDTH * scale), (int)Math.ceil(HEIGHT * scale), scale, mc.getLanguageManager().getSelected(),
            (int)Math.round(velocity * 10), (int)Math.round(limit), (int)Math.min(Math.round(limit), Math.floor(Math.max(0, pattern))), ats,
            notch, reverser, round(voltage, 10), round(watts, 1000) / 1000,
            round(recovered, 1000) / 1000, fullScale, device, waiting, MasconClientConfig.TASC.get(),
            kpa(mainReservoir), kpa(brakeCylinder), compressor);
        long now = System.nanoTime();
        if (painted == null || !frame.equals(painted) && now - paintedAt >= 33_000_000L) {
            paint(frame);
            painted = frame;
            paintedAt = now;
        }
        int margin = (int)Math.round(8 * gui);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.pose().pushPose();
        g.pose().scale((float)(1 / gui), (float)(1 / gui), 1);
        g.blit(TEXTURE, margin, mc.getWindow().getHeight() - margin - painted.height(), 0, 0, painted.width(), painted.height(), painted.width(), painted.height());
        g.pose().popPose();
    }

    /** Window pixels to a GUI unit of the HUD: the GUI scale times hudScale, or less where the panel would not fit. */
    private static double scale(GuiGraphics g) {
        // Stay left of the 182-wide hotbar and the hearts above it.
        double fit = Math.min(((g.guiWidth() - 182) / 2d - 12) / WIDTH, (g.guiHeight() - 16d) / HEIGHT);
        return Minecraft.getInstance().getWindow().getGuiScale() * Math.max(.35, Math.min(MasconClientConfig.HUD_SCALE.get(), fit));
    }

    /**
     * What lies ahead, laid out after JRETS. Rows at the upper right name the next station, the limit of this section, the
     * next limit, the distance to the stop position and the grade. Within 20 blocks of the stop position a bar at the right
     * edge shows where the train is against it. The next signal stands at the left, above the panel.
     * Speeds are km/h and are left blank unless finite; distances are blocks; the grade is per mille; the signal is 0 for
     * none, then green, yellow, red and invalid. With a warning, TrainProtection.View's share of the distance, the next limit
     * flashes: once a second at 1 and faster toward once in 0.4 s at 0, shown for the first half of each flash.
     */
    public static void ahead(GuiGraphics g, String station, double distance, double limit, double next, double warning, double grade, int signal,
            double signalDistance) {
        long clock = System.nanoTime();
        // The flash runs on from where it was as its rate changes, and starts lit.
        flash = Double.isNaN(warning) ? 0 : (flash + Math.clamp((clock - flashAt) / 1e9, 0, .1) / (.4 + .6 * warning)) % 1;
        flashAt = clock;
        Minecraft mc = Minecraft.getInstance();
        double gui = mc.getWindow().getGuiScale();
        double scale = scale(g);
        int width = mc.getWindow().getWidth();
        int height = mc.getWindow().getHeight();
        long margin = Math.round(8 * gui);
        // Minecraft draws status effects in the same corner: helpful ones in a first row of 24-unit icons, harmful ones in a second.
        int effects = 0;
        if (mc.player != null) {
            for (var effect : mc.player.getActiveEffects()) {
                if (effect.showIcon()) {
                    effects = Math.max(effects, effect.getEffect().value().isBeneficial() ? 1 : 2);
                }
            }
        }
        double top = (10 + 26 * effects) * gui;
        Rows rows = new Rows(scale, mc.getLanguageManager().getSelected(), station, whole(limit),
            flash >= .5 ? Integer.MIN_VALUE : whole(next),
            station.isEmpty() || !Double.isFinite(distance) ? Integer.MIN_VALUE : (int)Math.max(0, Math.round(distance)), (int)Math.round(grade * 10));
        // The rows end left of the bar, which is flush with the window's edge.
        AHEAD.show(g, rows, ROWS, 66, scale, width - (12 + ROWS) * scale, top, pen -> rows(pen, rows));
        if (!station.isEmpty() && Math.abs(distance) <= TrainProtection.NEAR) {
            // The bar is 133 tall for ten blocks and starts 25 down its texture; the pin runs on past either end by 30%.
            Bar bar = new Bar(scale, (int)Math.round((91.5 + Math.clamp(distance / (TrainProtection.TOLERANCE * 2), -1.3, 1.3) * 66.5) * scale));
            // At mid height, or under the rows where they reach that far down.
            STOP.show(g, bar, 20, 183, scale, width - 20 * scale, Math.max(top + 95.5 * scale, height / 2d - 66.5 * scale) - 25 * scale,
                pen -> bar(pen, bar.pin() / scale));
        }
        if (signal != 0 && Double.isFinite(signalDistance)) {
            // An invalid signal flashes red as Create's own block does.
            int lit = signal == 1 ? 3 : signal == 2 ? 1 : signal == 3 || System.nanoTime() / 1_000_000 % 2000 < 150 ? 2 : -1;
            Signal lamp = new Signal(scale, lit, (int)Math.round(signalDistance));
            SIGNAL.show(g, lamp, 36, 52, scale, margin, height - margin - 201 * scale, pen -> signal(pen, lamp));
        }
    }

    private static int whole(double value) {
        return Double.isFinite(value) ? (int)Math.round(value) : Integer.MIN_VALUE;
    }

    private static void rows(Graphics2D g, Rows frame) {
        double y = row(g, 0, 0, MasconClient.text("next_station").getString(), frame.station(), "", INK, true);
        y = row(g, y, 0, MasconClient.text("max_speed").getString(), frame.limit() == Integer.MIN_VALUE ? "" : Integer.toString(frame.limit()), "km/h", RED, false);
        y = row(g, y, 0, MasconClient.text("next_limit").getString(), frame.next() == Integer.MIN_VALUE ? "" : Integer.toString(frame.next()), "km/h", AMBER, false);
        y = row(g, y, 0, MasconClient.text("distance").getString(), frame.distance() == Integer.MIN_VALUE ? "" : Integer.toString(frame.distance()), "m", INK, false);
        // The grade has a gradient post for a name and a shorter row, as in JRETS.
        row(g, y, 21, "", (frame.grade() > 0 ? "+" : "") + String.format(Locale.ROOT, "%.1f", frame.grade() / 10d), "\u2030", INK, false);
        Path2D post = new Path2D.Double();
        post.append(new Rectangle2D.Double(25, y + 2.5, 2, 7.5), false);
        post.append(new Rectangle2D.Double(27, y + 3.5, 5, 2), false);
        g.setColor(WHITE);
        g.fill(post);
        g.setColor(INK);
        g.setStroke(new BasicStroke(.5f));
        g.draw(post);
    }

    /** One light row with dark type: a name or a green plate at the left, the figure and its unit at the right. Returns the next row's y. */
    private static double row(Graphics2D g, double y, double x, String name, String value, String unit, Color color, boolean plate) {
        g.setColor(ROW);
        g.fill(new RoundRectangle2D.Double(x, y, ROWS - x, 12, 2, 2));
        if (plate) {
            Path2D tag = new Path2D.Double();
            tag.moveTo(2.5, y + 2.5);
            tag.lineTo(19.5, y + 2.5);
            tag.lineTo(22.5, y + 6);
            tag.lineTo(19.5, y + 9.5);
            tag.lineTo(2.5, y + 9.5);
            tag.closePath();
            g.setColor(PLATE);
            g.fill(tag);
            g.setColor(WHITE);
            g.setStroke(new BasicStroke(.5f));
            g.draw(tag);
        }
        if (!name.isEmpty()) {
            text(g, name, plate ? 11.5 : x + 3, y + 7.7, 4.5, plate ? WHITE : LABEL, plate ? .5 : 0, false, false);
        }
        double right = ROWS - 3.5;
        if (!unit.isEmpty()) {
            text(g, unit, ROWS - 2.5, y + 9.6, 5, INK, 1, false, false);
            right -= width(unit, 5, false) + 1;
        }
        if (!value.isEmpty()) {
            // A long station name shrinks to the room left of its plate.
            double size = plate ? 8 : 9.5;
            text(g, value, right, y + 9.8, Math.min(size, size * (right - x - 25) / width(value, size, !plate)), color, 1, !plate, false);
        }
        return y + 13.5;
    }

    /**
     * The stop position bar, up being ahead: pale outside the tolerance, bright within it, a white band at the stop position
     * with a mark pointing at it, and the train as a pin this far down.
     */
    private static void bar(Graphics2D g, double pin) {
        double x = 11;
        double y = 25;
        double middle = y + 66.5;
        double band = 66.5 * TrainProtection.TOLERANCE / (TrainProtection.TOLERANCE * 2);
        g.setColor(new Color(30, 200, 60, 102));
        g.fill(new Rectangle2D.Double(x, y, 9, 133));
        g.setColor(new Color(0x19F032));
        g.fill(new Rectangle2D.Double(x, middle - band, 9, band * 2));
        g.setColor(WHITE);
        g.fill(new Rectangle2D.Double(x, middle - 3, 9, 6));
        Path2D mark = new Path2D.Double();
        mark.moveTo(x - 10, middle - 6);
        mark.lineTo(x - 4, middle);
        mark.lineTo(x - 10, middle + 6);
        g.setColor(new Color(190, 195, 198, 230));
        g.setStroke(new BasicStroke(2));
        g.draw(mark);
        Path2D train = new Path2D.Double();
        train.moveTo(x + 4.5, pin - 4);
        train.lineTo(x + 8.5, pin);
        train.lineTo(x + 4.5, pin + 4);
        train.lineTo(x + .5, pin);
        train.closePath();
        g.setColor(new Color(0xFFE14A));
        g.fill(train);
        g.setColor(RED);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(train);
    }

    /** A colour light signal's backplate, round at both ends, with its four hooded lamps, and the distance to it underneath. */
    private static void signal(Graphics2D g, Signal frame) {
        double x = 18;
        double first = 7.8;
        g.setColor(new Color(0x202224));
        g.fill(new RoundRectangle2D.Double(x - 8, 1, 16, 34.6, 16, 16));
        g.setColor(new Color(0x2A2C2F));
        g.fill(new Rectangle2D.Double(x - 4.4, first - 4.2, 8.8, 29.4));
        for (int lamp = 0; lamp < LAMPS.length; lamp++) {
            double y = first + lamp * 7;
            g.setColor(new Color(0x0B0C0D));
            g.fill(new Ellipse2D.Double(x - 2.9, y - 3.7, 6.6, 6.6));
            if (lamp == frame.lit()) {
                // The glow stays inside the backplate.
                Color glow = LAMPS[lamp];
                g.setColor(new Color(glow.getRed(), glow.getGreen(), glow.getBlue(), 89));
                g.fill(new Ellipse2D.Double(x - 4.5, y - 3.9, 8.4, 8.4));
            }
            g.setColor(lamp == frame.lit() ? LAMPS[lamp] : new Color(0x3A3E42));
            g.fill(new Ellipse2D.Double(x - 2.8, y - 2.2, 5, 5));
        }
        text(g, frame.metres() + " m", x, 45.6, 7, WHITE, .5, true);
    }

    private static double round(double value, double step) {
        return Double.isFinite(value) ? Math.round(value / step) * step : Double.NaN;
    }

    private static void paint(Frame frame) {
        int width = frame.width();
        int height = frame.height();
        if (canvas == null || canvas.getWidth() != width || canvas.getHeight() != height) {
            canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            backdrop = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            backdropFor = null;
            texture = new DynamicTexture(width, height, false);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
        }
        // Speed and power change on most repaints while the train runs, so they are painted over a kept image of everything else.
        Frame still = new Frame(width, height, frame.scale(), frame.language(), 0, frame.limit(), frame.allowed(), frame.ats(), frame.notch(),
            frame.reverser(), 0, 0, 0, 0, frame.device(), frame.waiting(), frame.tasc(), 0, 0, false);
        if (!still.equals(backdropFor)) {
            Arrays.fill(pixels(backdrop), 0);
            Graphics2D g = pen(backdrop, frame.scale());
            ladder(g, frame.notch(), 0, 27);
            dial(g, frame, 82, 50, 44);
            gauge(g, 142, 24);
            pressureFace(g, frame, 150, 109, 10);
            status(g, frame, 0, 97);
            g.dispose();
            backdropFor = still;
        }
        int[] argb = pixels(canvas);
        System.arraycopy(pixels(backdrop), 0, argb, 0, argb.length);
        Graphics2D g = pen(canvas, frame.scale());
        needle(g, frame, 82, 50, 44);
        flow(g, frame, 142, 24);
        pressure(g, frame, 150, 109, 10);
        g.dispose();
        upload(canvas, texture);
    }

    private static void upload(BufferedImage image, DynamicTexture texture) {
        int[] argb = pixels(image);
        int width = image.getWidth();
        NativeImage target = texture.getPixels();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < width; x++) {
                int color = argb[y * width + x];
                target.setPixelRGBA(x, y, color & 0xFF00FF00 | color >> 16 & 0xFF | (color & 0xFF) << 16);
            }
        }
        texture.upload();
    }

    private static int[] pixels(BufferedImage image) {
        return ((DataBufferInt)image.getRaster().getDataBuffer()).getData();
    }

    /** Smooth drawing in GUI units, with room above the dial for the speed limit marker. */
    private static Graphics2D pen(BufferedImage image, double scale) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(scale, scale);
        g.translate(0, 4);
        return g;
    }

    /** Brake column of nine steps (EB, B8..B1 from the top) and, lower left, five power steps (P1..P5 from the top). Nothing lit is N. */
    private static void ladder(Graphics2D g, int notch, double x, double y) {
        for (int row = 0; row < 9; row++) {
            segment(g, x + 5, 1.1, x + 20, .3, y, row, notch < 0 && row - 9 >= notch, row == 0 ? EMERGENCY : BRAKE);
        }
        for (int row = 7; row < 12; row++) {
            segment(g, x + 2.5, 0, x + 8.4, .3, y, row, notch >= row - 6, POWER);
        }
        Path2D brackets = new Path2D.Double();
        brackets.moveTo(x + 23.5, y - 1);
        brackets.lineTo(x + 25, y - 1);
        brackets.lineTo(x + 25, y + 50);
        brackets.lineTo(x + 23.5, y + 50);
        brackets.moveTo(x + 10, y + 38);
        brackets.lineTo(x, y + 38);
        brackets.lineTo(x, y + 66.8);
        brackets.lineTo(x + 1.5, y + 66.8);
        g.setColor(WHITE);
        g.setStroke(new BasicStroke(.5f));
        g.draw(brackets);
        String brake = MasconClient.text("brake_column").getString();
        for (int i = 0; i < brake.length(); i++) {
            var upright = g.getTransform();
            g.translate(x + 30, y + 6 + i * 5.75);
            if (brake.charAt(i) == 'ー') {
                // The long vowel mark runs along the column in vertical Japanese.
                g.rotate(Math.PI / 2);
            }
            text(g, brake.substring(i, i + 1), 0, 1.8, 5, WHITE, .5, false);
            g.setTransform(upright);
        }
        Path2D pointer = new Path2D.Double();
        pointer.moveTo(x + 14.5, y + 63.9);
        pointer.lineTo(x + 17.5, y + 62);
        pointer.lineTo(x + 17.5, y + 65.8);
        pointer.closePath();
        g.setColor(WHITE);
        g.fill(pointer);
        text(g, MasconClient.text("power_column").getString(), x + 19.5, y + 65.6, 5, WHITE, 0, false);
    }

    /** One step; both edges move with the row, so each column reads as one slanted strip. */
    private static void segment(Graphics2D g, double left, double leftSlope, double right, double rightSlope, double y, int row,
            boolean lit, Color color) {
        double bottom = row + .72;
        Path2D path = new Path2D.Double();
        path.moveTo(left + leftSlope * row, y + row * 5.6);
        path.lineTo(right + rightSlope * row, y + row * 5.6);
        path.lineTo(right + rightSlope * bottom, y + bottom * 5.6);
        path.lineTo(left + leftSlope * bottom, y + bottom * 5.6);
        path.closePath();
        if (lit) {
            g.setColor(color);
            g.fill(path);
        } else {
            g.setColor(WHITE);
            g.setStroke(new BasicStroke(.7f));
            g.draw(path);
        }
    }

    /** Steps of 80 keep the eight labels on multiples of ten. */
    private static double range(Frame frame) {
        return Math.min(2000, Math.max(160, Math.ceil(frame.limit() / 80d) * 80));
    }

    /** Face, scale, speed limit arc and marker, and the limit in the ring at the lower right. */
    private static void dial(Graphics2D g, Frame frame, double cx, double cy, double r) {
        double range = range(frame);
        g.setColor(FACE);
        g.fill(new Ellipse2D.Double(cx - r - 4, cy - r - 4, r * 2 + 8, r * 2 + 8));
        g.setColor(WHITE);
        g.setStroke(new BasicStroke(.8f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        g.draw(new Arc2D.Double(cx - r, cy - r, r * 2, r * 2, -135, -270, Arc2D.OPEN));
        double limit = angle(frame.allowed(), range);
        g.setColor(LIMIT);
        g.setStroke(new BasicStroke(3, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        g.draw(new Arc2D.Double(cx - r - .5, cy - r - .5, r * 2 + 1, r * 2 + 1, -135, 135 - Math.toDegrees(limit), Arc2D.OPEN));
        var upright = g.getTransform();
        g.translate(cx + Math.cos(limit) * (r + 3), cy + Math.sin(limit) * (r + 3));
        g.rotate(limit);
        Path2D marker = new Path2D.Double();
        marker.moveTo(0, 0);
        marker.lineTo(5, -3);
        marker.lineTo(5, 3);
        marker.closePath();
        g.fill(marker);
        g.setTransform(upright);
        for (int i = 0; i <= 32; i++) {
            double tick = angle(range * i / 32, range);
            boolean major = i % 4 == 0;
            double inner = r - 2 - (major ? 6 : 3);
            g.setColor(WHITE);
            g.setStroke(new BasicStroke(major ? 1 : .6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g.draw(new Line2D.Double(cx + Math.cos(tick) * inner, cy + Math.sin(tick) * inner, cx + Math.cos(tick) * (r - 2), cy + Math.sin(tick) * (r - 2)));
            if (major) {
                text(g, Long.toString(Math.round(range * i / 32)), cx + Math.cos(tick) * (r - 16), cy + Math.sin(tick) * (r - 16) + 2.3, 6.5, WHITE, .5, true);
            }
        }
        text(g, "km/h", cx, cy + 58, 6, MUTED, .5, true);
        Shape ring = new Ellipse2D.Double(cx + 32, cy + 35, 18, 18);
        g.setColor(FACE);
        g.fill(ring);
        g.setColor(WHITE);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(ring);
        text(g, Integer.toString(frame.allowed()), cx + 41, cy + 46.8, 7.5, WHITE, .5, false);
    }

    /** The needle and the speed in figures. */
    private static void needle(Graphics2D g, Frame frame, double cx, double cy, double r) {
        double velocity = frame.speed() / 10d;
        var upright = g.getTransform();
        g.translate(cx, cy);
        g.rotate(angle(velocity, range(frame)));
        Path2D needle = new Path2D.Double();
        needle.moveTo(-6, -1.6);
        needle.lineTo(r - 9, -.4);
        needle.lineTo(r - 9, .4);
        needle.lineTo(-6, 1.6);
        needle.closePath();
        g.setColor(WHITE);
        g.fill(needle);
        g.setTransform(upright);
        Shape hub = new Ellipse2D.Double(cx - 3.2, cy - 3.2, 6.4, 6.4);
        g.setColor(INK);
        g.fill(hub);
        g.setColor(WHITE);
        g.setStroke(new BasicStroke(1));
        g.draw(hub);
        text(g, Long.toString(Math.round(velocity)), cx, cy + 50, 24, WHITE, .5, true);
    }

    /** Clockwise from three o'clock in radians; the scale sweeps 270 degrees from the lower left. */
    private static double angle(double value, double range) {
        return Math.toRadians(135 + 270 * Math.clamp(value / range, 0, 1));
    }

    /** Names of the three readings and the frame of the bar. Line voltage is on top. */
    private static void gauge(Graphics2D g, double x, double y) {
        text(g, MasconClient.text("voltage").getString(), x, y - 9, 5, MUTED, 0, false);
        text(g, MasconClient.text("regeneration").getString(), x + 11, y + 14, 5, MUTED, 0, false);
        text(g, MasconClient.text("electric_input").getString(), x + 11, y + 57, 5, MUTED, 0, false);
        g.setColor(WHITE);
        g.setStroke(new BasicStroke(.8f));
        g.draw(new Rectangle2D.Double(x + 2, y + 8, 4, 60));
    }

    /** The three readings. The bar is zero at its middle: regeneration rises, electrical input falls. */
    private static void flow(Graphics2D g, Frame frame, double x, double y) {
        double zero = y + 38;
        double length = 30;
        reading(g, Double.isFinite(frame.voltage()) ? String.format(Locale.ROOT, "%.2f", frame.voltage() / 1000) : "--", "kV", x, y, WHITE);
        g.setColor(POWER);
        g.fill(new Rectangle2D.Double(x + 2, zero, 4, length * portion(frame.kilowatts(), frame.fullScale())));
        double up = length * portion(frame.regeneration(), frame.fullScale());
        g.setColor(REGENERATION);
        g.fill(new Rectangle2D.Double(x + 2, zero - up, 4, up));
        g.setColor(WHITE);
        g.fill(new Rectangle2D.Double(x, zero - .4, 8, .8));
        reading(g, kilowatts(frame.regeneration()), "kW", x + 11, zero - length + 15, frame.regeneration() > 0 ? REGENERATION : MUTED);
        reading(g, kilowatts(frame.kilowatts()), "kW", x + 11, zero + length - 2, WHITE);
    }

    /** Pressures to the 10 kPa the figures show; -1 when unknown. */
    private static int kpa(double value) {
        return Double.isFinite(value) ? (int)Math.round(value / 10) * 10 : -1;
    }

    /** Dial of the pressure gauge, 0 to 1000 kPa, at the lower right of the panel, and the names of its two readings. */
    private static void pressureFace(Graphics2D g, Frame frame, double cx, double cy, double r) {
        g.setColor(FACE);
        g.fill(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
        g.setColor(WHITE);
        g.setStroke(new BasicStroke(.7f));
        g.draw(new Arc2D.Double(cx - r, cy - r, r * 2, r * 2, -135, -270, Arc2D.OPEN));
        for (int i = 0; i <= 10; i += 2) {
            double a = angle(i * 100, 1000);
            g.draw(new Line2D.Double(cx + Math.cos(a) * (r - 2.2), cy + Math.sin(a) * (r - 2.2), cx + Math.cos(a) * r, cy + Math.sin(a) * r));
        }
        text(g, MasconClient.text("air_main").getString(), cx + r + 4, cy - 1, 5, MUTED, 0, false);
        text(g, MasconClient.text("air_cylinder").getString(), cx + r + 4, cy + 8, 5, MUTED, 0, false);
        text(g, "kPa", 199, cy - 10, 4.5, MUTED, 1, false);
        lamp(g, "CP", cx - r, cy - r - 7, DIM, 0);
    }

    /** Red needle for the main reservoir, white for the brake cylinder, their figures and the lit compressor lamp. */
    private static void pressure(Graphics2D g, Frame frame, double cx, double cy, double r) {
        int[] values = {frame.mainReservoir(), frame.brakeCylinder()};
        Color[] colors = {RED, WHITE};
        for (int i = 0; i < 2; i++) {
            text(g, values[i] < 0 ? "--" : Integer.toString(values[i]), 199, cy - 1 + 9 * i, 7.5, values[i] < 0 ? MUTED : colors[i], 1, true);
        }
        for (int i = 1; i >= 0; i--) {
            if (values[i] >= 0) {
                var upright = g.getTransform();
                g.translate(cx, cy);
                g.rotate(angle(values[i], 1000));
                g.setColor(colors[i]);
                g.setStroke(new BasicStroke(i == 0 ? 1.1f : .8f));
                g.draw(new Line2D.Double(0, 0, r - (i == 0 ? 2 : 3.5), 0));
                g.setTransform(upright);
            }
        }
        g.setColor(INK);
        g.fill(new Ellipse2D.Double(cx - 1.3, cy - 1.3, 2.6, 2.6));
        if (frame.compressor()) {
            lamp(g, "CP", cx - r, cy - r - 7, REGENERATION, 0);
        }
    }

    private static double portion(double value, double fullScale) {
        return Double.isFinite(value) ? Math.clamp(value / fullScale, 0, 1) : 0;
    }

    private static String kilowatts(double value) {
        return Double.isFinite(value) ? Long.toString(Math.round(value)) : "--";
    }

    /** An italic value and its unit. */
    private static void reading(Graphics2D g, String value, String unit, double x, double y, Color color) {
        double right = text(g, value, x, y, 9, color, 0, true);
        text(g, unit, right + 2.5, y, 5.5, color, 0, true);
    }

    /** Accepted notch, direction, TASC and ATS lamps and the input device or its fault. */
    private static void status(Graphics2D g, Frame frame, double x, double y) {
        int notch = frame.notch();
        g.setColor(notch == MasconNotch.EMERGENCY ? EMERGENCY : notch < 0 ? BRAKE : notch > 0 ? POWER : WHITE);
        g.fill(new RoundRectangle2D.Double(x, y, 20, 12, 4, 4));
        text(g, MasconNotch.label(notch), x + 10, y + 8.9, 8, INK, .5, false, false);
        g.setColor(WHITE);
        g.fill(new RoundRectangle2D.Double(x + 24, y, 12, 12, 4, 4));
        var upright = g.getTransform();
        g.translate(x + 30, y + 6);
        g.scale(1, frame.reverser() > 0 ? 1 : -1);
        Path2D arrow = new Path2D.Double();
        arrow.moveTo(0, -4.5);
        arrow.lineTo(4.5, 0);
        arrow.lineTo(1.6, 0);
        arrow.lineTo(1.6, 4.5);
        arrow.lineTo(-1.6, 4.5);
        arrow.lineTo(-1.6, 0);
        arrow.lineTo(-4.5, 0);
        arrow.closePath();
        g.setColor(INK);
        g.fill(arrow);
        g.setTransform(upright);
        lamp(g, "TASC", x + 40, y, frame.tasc() ? REGENERATION : DIM, 0);
        // In the free corner above the handle column: dim without a working unit, green standing by, red while it brakes, amber cut out.
        lamp(g, "ATS", x, y - 91, frame.ats() == 3 ? LIMIT : frame.ats() == 2 ? EMERGENCY : frame.ats() == 1 ? REGENERATION : DIM, .5);
        text(g, MasconClient.text(frame.waiting() ? "waiting" : frame.device()).getString(), x + 40, y + 13, 4.5, frame.waiting() ? LIMIT : MUTED, 0, false);
    }

    /** A name over a bar 15 wide; align places the name along the bar, 0 at its left end and .5 centred. */
    private static void lamp(Graphics2D g, String name, double x, double y, Color color, double align) {
        text(g, name, x + 15 * align, y + 4.8, 5.5, color, align, false);
        g.setColor(color);
        g.fill(new Rectangle2D.Double(x, y + 6.2, 15, 1.6));
    }

    /** Filled text with a dark edge, so it stays readable over bright scenery. Returns the x of its right edge. */
    private static double text(Graphics2D g, String value, double x, double y, double size, Color color, double align, boolean italic) {
        return text(g, value, x, y, size, color, align, italic, true);
    }

    /** Text with its baseline at y; align is 0 for left, .5 for centre, 1 for right. */
    private static double text(Graphics2D g, String value, double x, double y, double size, Color color, double align, boolean italic, boolean edge) {
        if (GLYPHS.size() > 2048) {
            GLYPHS.clear();
        }
        Glyphs glyphs = GLYPHS.computeIfAbsent(new Run(value, size, italic), MasconHud::glyphs);
        var placed = g.getTransform();
        g.translate(x - glyphs.width() * align, y);
        if (edge) {
            g.setColor(OUTLINE);
            g.fill(glyphs.edge());
        }
        g.setColor(color);
        g.fill(glyphs.outline());
        g.setTransform(placed);
        return x - glyphs.width() * align + glyphs.right();
    }

    private static double width(String value, double size, boolean italic) {
        return GLYPHS.computeIfAbsent(new Run(value, size, italic), MasconHud::glyphs).width();
    }

    /** Lays the text out once; the speed and power readings repeat the same few hundred strings. */
    private static Glyphs glyphs(Run run) {
        Font[] fonts = FONTS[run.italic() ? 1 : 0];
        Font font = fonts[fonts.length - 1];
        for (Font candidate : fonts) {
            if (candidate.canDisplayUpTo(run.value()) < 0) {
                font = candidate;
                break;
            }
        }
        var vector = font.deriveFont((float)run.size()).createGlyphVector(LAYOUT, run.value());
        Shape outline = vector.getOutline();
        // Widening the outline is the costly step, so it is kept with the layout.
        Shape edge = new BasicStroke((float)(run.size() * .18), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(outline);
        return new Glyphs(outline, edge, vector.getLogicalBounds().getWidth(), outline.getBounds2D().getMaxX());
    }

    /** The first installed family; the JVM's own sans-serif, which covers every script the system has, when none is. */
    private static Font face(int style, String... families) {
        for (String family : families) {
            Font font = new Font(family, style, 1);
            if (font.getFamily(Locale.ROOT).equalsIgnoreCase(family)) {
                return font;
            }
        }
        return new Font(Font.SANS_SERIF, style, 1);
    }
}
