package net.createtraincontrol.lcd.client;

import com.google.gson.Gson;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.StationSign;
import net.createtraincontrol.lcd.LcdMountBounds;
import net.createtraincontrol.lcd.MaterialDesign;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

public final class LcdPresets {
    public static final int MAX_NAME = 48;
    private static final int MAX_PRESETS = 32;
    private static final long MAX_IMPORT_BYTES = 16 * 1024 * 1024;
    private static final Gson GSON = new Gson();
    private static final List<Preset> BUILT_INS = List.of(
            new Preset("single", 4, 4, List.of(DisplayPanel.DEFAULT)),
            new Preset("double", 4, 4, List.of(
                    new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 0, 8, 14, 7, 0, 0, 0),
                    new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 16, 8, 14, 7, 0, 0, 0))),
            new Preset("wide", 4, 4, List.of(
                    new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 30, 7, 0, 0, 0))),
            new Preset("information_clock", 4, 4, List.of(
                    new DisplayPanel(new DisplayContent("create_real_trains:telemetry", "{}"), 0, 8, 14, 7, 0, 0, 0),
                    new DisplayPanel(new DisplayContent("create_real_trains:clock", "{}"), 16, 8, 14, 7, 0, 0, 0))),
            // Departure boards with their header printed on the mount above the LED rows. A printed header is kept to
            // 8:1, the widest panel a screen is drawn for without stretching (ScreenCache.Viewport).
            new Preset("jrw_printed", 4, 4, List.of(
                    new DisplayPanel(new DisplayContent("create_real_trains:jrw_led_departures", "{\"part\":\"sign\"}"),
                            8, 13.875f, 46, 5.75f, 0, 0, 0, 0, 0, true),
                    new DisplayPanel(new DisplayContent("create_real_trains:jrw_led_departures", "{\"part\":\"led\"}"),
                            8, 5.5f, 46, 10, 0, 0, 0))),
            // The LED panel stands right of the header's centre as on the boards at Tokyo station.
            new Preset("jre_printed", 4, 4, List.of(
                    new DisplayPanel(new DisplayContent("create_real_trains:jre_led_platform_departures", "{\"part\":\"sign\"}"),
                            8, 13.5f, 48, 6, 0, 0, 0, 0, 0, true),
                    new DisplayPanel(new DisplayContent("create_real_trains:jre_led_platform_departures", "{\"part\":\"led\"}"),
                            9.25f, 7.375f, 40, 6.25f, 0, 0, 0))));
    private final Path file;

    public LcdPresets(Path gameDirectory) {
        file = legacyCopy(gameDirectory, "lcd/presets.json");
    }

    /**
     * This mod's copy of a client file kept under the folder of an earlier id: this mod's previous one, or CFS's before the railway
     * moved here. The newest of them is copied once, with the bundled screen ids it names pointed at this mod's screens, and left
     * in place.
     */
    static Path legacyCopy(Path gameDirectory, String name) {
        Path file = gameDirectory.resolve(net.createtraincontrol.CreateTrainControl.MOD_ID).resolve(name);
        Path previous = gameDirectory.resolve(net.createtraincontrol.registry.LegacyIds.PREVIOUS).resolve(name);
        Path old = Files.isRegularFile(previous) ? previous : gameDirectory.resolve(net.createtraincontrol.registry.LegacyIds.FRONTIER).resolve(name);
        if (Files.notExists(file) && Files.isRegularFile(old)) {
            try {
                String text = currentScreens(Files.readString(old));
                Files.createDirectories(file.getParent());
                Files.writeString(file, text);
            } catch (IOException exception) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not copy {} to {}", old, file, exception);
            }
        }
        return file;
    }

    /** The JSON with the screens it names under the mod's previous id, or under CFS's, pointed at this mod's screens. */
    private static String currentScreens(String json) {
        String text = json.replace('"' + net.createtraincontrol.registry.LegacyIds.PREVIOUS + ":", '"' + net.createtraincontrol.CreateTrainControl.MOD_ID + ":");
        for (String screen : net.createtraincontrol.lcd.TrainScreens.BUNDLED) {
            String id = net.createtraincontrol.registry.LegacyIds.FRONTIER + ":" + screen;
            text = text.replace('"' + id + '"', '"' + net.createtraincontrol.lcd.TrainScreens.current(id) + '"');
        }
        return text;
    }

    public static List<Preset> builtIns() {
        return BUILT_INS;
    }

    /** The first page adapts to the sign being edited, including its design, direction and station names. */
    public static List<Preset> signPresets(DisplayContent content) {
        var sign = StationSign.PANEL.withContent(content);
        var choices = new ArrayList<Preset>();
        choices.add(new Preset("sign_standard", 4, 4, List.of(sign)));
        choices.add(new Preset("sign_small", 4, 4, List.of(sign.withGeometry(8, 8, 25, 10))));
        choices.add(new Preset("sign_large", 4, 4, List.of(sign.withGeometry(8, 8, 60, 24))));
        choices.add(new Preset("sign_down", 7, 4, List.of(sign)));
        choices.add(new Preset("sign_up", 4, 7, List.of(sign)));
        choices.addAll(BUILT_INS);
        return List.copyOf(choices);
    }

    public List<Preset> list() throws IOException {
        if (Files.notExists(file)) return List.of();
        return read(file);
    }

    private static List<Preset> read(Path path) throws IOException {
        try {
            Preset[] presets = GSON.fromJson(currentScreens(Files.readString(path)), Preset[].class);
            if (presets == null) throw new IOException("Invalid preset list");
            // Gson builds records through their canonical constructor, so each entry is validated here.
            return List.of(presets);
        } catch (RuntimeException exception) {
            throw new IOException("Invalid preset file", exception);
        }
    }

    public void save(Preset preset) throws IOException {
        importPresets(List.of(preset), true);
    }

    /** Reads the same JSON array used by presets.json, without changing saved presets or the LCD. */
    public static List<Preset> readImport(Path path) throws IOException {
        if (Files.size(path) > MAX_IMPORT_BYTES) throw new IOException("Preset import is too large");
        var presets = read(path);
        if (presets.isEmpty() || presets.size() > MAX_PRESETS) throw new IOException("Invalid preset count");
        var names = new HashSet<String>();
        try {
            for (var preset : presets) {
                if (!names.add(preset.name())) throw new IOException("Duplicate preset name");
                if (preset.material() != null) preset.material().blockState();
            }
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid preset material", exception);
        }
        return presets;
    }

    /** Merges validated presets in one write; replacements require explicit permission from the caller. */
    public void importPresets(List<Preset> imported, boolean replace) throws IOException {
        var presets = new ArrayList<>(list());
        for (var preset : imported) {
            int index = -1;
            for (int i = 0; i < presets.size(); i++) {
                if (presets.get(i).name().equals(preset.name())) {
                    index = i;
                    break;
                }
            }
            if (index >= 0) {
                if (!replace) throw new IOException("Preset already exists");
                presets.set(index, preset);
            } else {
                presets.add(preset);
            }
        }
        if (presets.size() > MAX_PRESETS) throw new IOException("Too many presets");
        write(presets);
    }

    public static void exportFile(Path path, Preset preset) throws IOException {
        write(path.toAbsolutePath(), List.of(preset));
    }

    public void delete(String name) throws IOException {
        var presets = new ArrayList<>(list());
        if (presets.removeIf(preset -> preset.name().equals(name))) write(presets);
    }

    private void write(List<Preset> presets) throws IOException {
        write(file, presets);
    }

    private static void write(Path file, List<Preset> presets) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "presets-", ".json");
        try {
            Files.writeString(temporary, GSON.toJson(presets));
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** {@code frame} is the mount's extent set by hand; null, as in files saved before it existed, follows the displays. */
    public record Preset(String name, int top, int bottom, List<DisplayPanel> panels, MaterialDesign material, LcdMountBounds frame) {
        public Preset {
            name = name.strip();
            if (name.isEmpty() || name.length() > MAX_NAME || name.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Invalid preset name");
            }
            if (top < 0 || top > 12 || bottom < 0 || bottom > 12 || (top == 0 && bottom == 0)) {
                throw new IllegalArgumentException("Invalid mount depth");
            }
            if (panels.size() > DisplayPanel.MAX_PANELS) throw new IllegalArgumentException("Too many displays");
            if (frame != null && !frame.valid()) throw new IllegalArgumentException("Invalid mount frame");
            panels = List.copyOf(panels);
        }

        public Preset(String name, int top, int bottom, List<DisplayPanel> panels, MaterialDesign material) {
            this(name, top, bottom, panels, material, null);
        }

        public Preset(String name, int top, int bottom, List<DisplayPanel> panels) {
            this(name, top, bottom, panels, null, null);
        }
    }
}
