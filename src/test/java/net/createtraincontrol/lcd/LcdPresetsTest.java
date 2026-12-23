package net.createtraincontrol.lcd;

import net.createtraincontrol.screen.DisplayContent;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.createtraincontrol.lcd.client.LcdPresets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LcdPresetsTest {
    @TempDir
    Path gameDirectory;

    @Test
    void builtInPresetsAreReadOnlyAndSeparateFromUserFiles() throws IOException {
        var store = new LcdPresets(gameDirectory);
        var builtIns = LcdPresets.builtIns();
        assertEquals(6, builtIns.size());
        assertEquals(List.of(1, 2, 1, 2, 2, 2), builtIns.stream().map(preset -> preset.panels().size()).toList());
        assertEquals(List.of("create_real_trains:telemetry", "create_real_trains:clock"), builtIns.get(3).panels().stream()
                .map(panel -> panel.content().screen()).toList());
        // The JR West and JR East boards print their header above the LED rows, which stay an LCD display. A printed
        // header is at most 8:1 so its screen is not stretched.
        for (var preset : builtIns.subList(4, 6)) {
            assertNull(preset.material());
            var printed = preset.panels();
            assertEquals(List.of("{\"part\":\"sign\"}", "{\"part\":\"led\"}"), printed.stream().map(panel -> panel.content().data()).toList());
            assertEquals(List.of(true, false), printed.stream().map(DisplayPanel::printed).toList());
            assertTrue(printed.getFirst().width() / printed.getFirst().height() <= 8);
        }
        for (var preset : builtIns.subList(0, 4)) {
            assertNull(preset.material());
            for (var panel : preset.panels()) assertEquals("{}", panel.content().data());
        }
        assertThrows(UnsupportedOperationException.class, () -> builtIns.clear());
        assertEquals(List.of(), store.list());
        assertFalse(Files.exists(gameDirectory.resolve("create_real_trains/lcd/presets.json")));

        var userPreset = new LcdPresets.Preset(builtIns.getFirst().name(), 2, 3, List.of());
        store.save(userPreset);
        String saved = Files.readString(gameDirectory.resolve("create_real_trains/lcd/presets.json"));
        assertEquals(List.of(userPreset), new LcdPresets(gameDirectory).list());
        assertEquals(builtIns, LcdPresets.builtIns());
        assertEquals(saved, Files.readString(gameDirectory.resolve("create_real_trains/lcd/presets.json")));
        store.delete(userPreset.name());
        assertEquals(List.of(), store.list());
        assertEquals(builtIns, LcdPresets.builtIns());
    }

    @Test
    void signPresetsReuseStationDataAndOfferFivePrintedLayouts() {
        var content = customSignContent();
        var normal = LcdPresets.builtIns();
        var presets = LcdPresets.signPresets(content);
        assertEquals(11, presets.size());
        var signs = presets.subList(0, 5);
        assertEquals(List.of("sign_standard", "sign_small", "sign_large", "sign_down", "sign_up"),
                signs.stream().map(LcdPresets.Preset::name).toList());
        assertEquals(List.of(4, 4, 4, 7, 4), signs.stream().map(LcdPresets.Preset::top).toList());
        assertEquals(List.of(4, 4, 4, 4, 7), signs.stream().map(LcdPresets.Preset::bottom).toList());

        var standard = new DisplayPanel(content, 8, 8, 40, 16, 0, 0, 0, 0, 0, true);
        var compact = new DisplayPanel(content, 8, 8, 25, 10, 0, 0, 0, 0, 0, true);
        var large = new DisplayPanel(content, 8, 8, 60, 24, 0, 0, 0, 0, 0, true);
        assertEquals(List.of(List.of(standard), List.of(compact), List.of(large), List.of(standard), List.of(standard)),
                signs.stream().map(LcdPresets.Preset::panels).toList());
        for (var sign : signs) {
            assertEquals(0, DisplayPanel.screens(sign.panels()));
            assertNull(sign.frame());
            assertNull(sign.material());
        }

        // Tilt comes from the mount depths, leaving the print flush against the mount.
        assertTrue(signs.get(3).top() > signs.get(3).bottom());
        assertTrue(signs.get(4).top() < signs.get(4).bottom());
        assertEquals(normal, presets.subList(5, presets.size()));
        assertEquals(6, LcdPresets.builtIns().size());
        assertEquals(normal, LcdPresets.builtIns());
        assertThrows(UnsupportedOperationException.class, presets::clear);
    }

    @Test
    void savedSignPresetKeepsItsStationDataAndLayoutWhenReopened() throws IOException {
        var content = customSignContent();
        var store = new LcdPresets(gameDirectory);
        var tilted = LcdPresets.signPresets(content).get(4);
        var personal = new LcdPresets.Preset("中央駅 上向き", tilted.top(), tilted.bottom(), tilted.panels());
        assertEquals(List.of(), store.list());
        store.save(personal);

        var otherContent = StationSign.PANEL.content();
        assertEquals(otherContent, LcdPresets.signPresets(otherContent).get(4).panels().getFirst().content());
        var reopened = new LcdPresets(gameDirectory);
        assertEquals(List.of(personal), reopened.list());
        var loaded = reopened.list().getFirst();
        assertEquals(content, loaded.panels().getFirst().content());
        assertEquals(0, DisplayPanel.screens(loaded.panels()));
    }

    private static DisplayContent customSignContent() {
        return new DisplayContent(StationSign.NANKAI, """
                {"left":"西町","here":"中央","right":"東町","kana":"ちゅうおう",
                 "leftEn":"West","hereEn":"Central","rightEn":"East",
                 "leftNumber":"CT 01","hereNumber":"CT 02","rightNumber":"CT 03","reverse":true}""");
    }

    @Test
    void builtInsDoNotReduceTheSavedPresetLimit() throws IOException {
        var store = new LcdPresets(gameDirectory);
        for (int i = 0; i < 32; i++) store.save(new LcdPresets.Preset("Saved " + i, 4, 4, List.of()));
        assertEquals(32, store.list().size());
        assertThrows(IOException.class, () -> store.save(new LcdPresets.Preset("One too many", 4, 4, List.of())));
        assertEquals(32, store.list().size());
        assertEquals(6, LcdPresets.builtIns().size());
    }

    @Test
    void presetsSurviveReopeningAndKeepTheFullDesign() throws IOException {
        var store = new LcdPresets(gameDirectory);
        var panel = new DisplayPanel(new DisplayContent("create_real_trains:route", "{\"station\":\"渋谷\"}"),
                3.25f, 9, 8, 5, -45, 15, 30, 2, -3);
        var state = Blocks.OAK_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.X);
        var material = MaterialDesign.capture(state, new ItemStack(Blocks.OAK_LOG));
        var frame = new LcdMountBounds(-4, 20.5f, 1, 15);
        var preset = new LcdPresets.Preset("斜めの車内案内", 0, 12, List.of(panel, DisplayPanel.DEFAULT), material, frame);
        store.save(preset);

        var reopened = new LcdPresets(gameDirectory);
        assertEquals(List.of(preset), reopened.list());
        assertEquals(state, reopened.list().getFirst().material().blockState());
        assertEquals(frame, reopened.list().getFirst().frame());
        var replacement = new LcdPresets.Preset(preset.name(), 12, 0, List.of(panel));
        reopened.save(replacement);
        assertEquals(List.of(replacement), store.list());
        // A file without the frame, as every file saved before the frame existed, reads as a mount that follows its displays.
        assertFalse(Files.readString(gameDirectory.resolve("create_real_trains/lcd/presets.json")).contains("frame"));
        assertNull(store.list().getFirst().frame());
        reopened.delete(preset.name());
        assertEquals(List.of(), store.list());
    }

    @Test
    void exportsTheSelectedPresetAndImportsWithoutReplacingOtherSavedDesigns() throws IOException {
        var store = new LcdPresets(gameDirectory);
        var existing = new LcdPresets.Preset("Existing", 4, 4, List.of(DisplayPanel.DEFAULT));
        store.save(existing);
        var panel = new DisplayPanel(new DisplayContent("create_real_trains:departures",
                "{\"station\":{\"kind\":\"name\",\"value\":\"中央駅\"}}"), 4, 10, 20, 6, 15, 30, -45, 2, -3);
        var material = MaterialDesign.capture(Blocks.OAK_LOG.defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.X), new ItemStack(Blocks.OAK_LOG));
        var preset = new LcdPresets.Preset("ホーム案内", 0, 12, List.of(panel), material);
        Path exported = gameDirectory.resolve("shared.json");
        LcdPresets.exportFile(exported, preset);
        var imported = LcdPresets.readImport(exported);
        assertEquals(List.of(preset), imported);
        assertEquals(List.of(existing), store.list());
        store.importPresets(imported, false);
        assertEquals(List.of(existing, preset), new LcdPresets(gameDirectory).list());

        var replacement = new LcdPresets.Preset(preset.name(), 2, 3, List.of(DisplayPanel.DEFAULT));
        assertThrows(IOException.class, () -> store.importPresets(List.of(replacement), false));
        assertEquals(List.of(existing, preset), store.list());
        store.importPresets(List.of(replacement), true);
        assertEquals(List.of(existing, replacement), store.list());
    }

    @Test
    void invalidOrOverCapacityImportsLeaveAllSavedPresetsIntact() throws IOException {
        var store = new LcdPresets(gameDirectory);
        var existing = new LcdPresets.Preset("Existing", 4, 4, List.of(DisplayPanel.DEFAULT));
        store.save(existing);
        var file = gameDirectory.resolve("create_real_trains/lcd/presets.json");
        String before = Files.readString(file);
        Path imported = gameDirectory.resolve("import.json");
        var invalidMaterial = new LcdPresets.Preset("Bad material", 4, 4, List.of(),
                new MaterialDesign("{\"Name\":\"minecraft:oak_log\",\"Properties\":{\"axis\":\"invalid\"}}", "minecraft:oak_log"));
        var gson = new com.google.gson.Gson();
        for (String invalid : List.of("{", "[]", "[null]", "[{}]", gson.toJson(existing),
                gson.toJson(List.of(existing, existing)), gson.toJson(List.of(existing, invalidMaterial)))) {
            Files.writeString(imported, invalid);
            assertThrows(IOException.class, () -> LcdPresets.readImport(imported));
            assertEquals(before, Files.readString(file));
        }
        var tooMany = new java.util.ArrayList<LcdPresets.Preset>();
        for (int i = 0; i < 32; i++) tooMany.add(new LcdPresets.Preset("Imported " + i, 4, 4, List.of()));
        assertThrows(IOException.class, () -> store.importPresets(tooMany, false));
        assertEquals(before, Files.readString(file));
    }

    @Test
    void presetsSavedUnderEarlierModIdsKeepTheirScreens() throws IOException {
        var preset = new LcdPresets.Preset("Clock", 4, 4, List.of(new DisplayPanel(new DisplayContent("create_real_trains:clock", "{}"), 0, 8, 14, 7, 0, 0, 0)));
        for (String earlier : List.of("create_frontier_science", "create_train_controlling_systems")) {
            String json = new com.google.gson.Gson().toJson(List.of(preset)).replace("create_real_trains:", earlier + ":");
            Path game = gameDirectory.resolve(earlier + "-game");
            Path old = game.resolve(earlier + "/lcd/presets.json");
            Files.createDirectories(old.getParent());
            Files.writeString(old, json);
            assertEquals(List.of(preset), new LcdPresets(game).list());
            assertEquals(json, Files.readString(old));
            assertEquals(List.of(preset), LcdPresets.readImport(old));
        }
    }

    @Test
    void invalidPresetFileIsNotOverwritten() throws IOException {
        var file = gameDirectory.resolve("create_real_trains/lcd/presets.json");
        Files.createDirectories(file.getParent());
        String invalid = "[{\"name\":\"Broken\",\"top\":0,\"bottom\":0,\"panels\":[]}]";
        Files.writeString(file, invalid);
        var store = new LcdPresets(gameDirectory);
        var preset = new LcdPresets.Preset("Replacement", 2, 2, List.of());

        assertThrows(IOException.class, store::list);
        assertThrows(IOException.class, () -> store.save(preset));
        assertThrows(IOException.class, () -> store.importPresets(List.of(preset), true));
        assertEquals(invalid, Files.readString(file));
    }

    @Test
    void invalidMaterialPropertyDoesNotFallBackToTheDefaultState() {
        var material = new MaterialDesign("{\"Name\":\"minecraft:oak_log\",\"Properties\":{\"axis\":\"invalid\"}}", "minecraft:oak_log");
        assertThrows(IllegalArgumentException.class, material::blockState);
    }
}
