package net.createtraincontrol.lcd.client;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.station.StationScreen;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.createtraincontrol.lcd.train.StationNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Developer check, active only with -Dcreatetraincontrol.stationNamesCheck=true (Gradle: -PstationNamesCheck). It makes a flat
 * world with one Create station, opens the station screen, renames the station and types its spellings, closes the screen,
 * opens it again and logs what the server kept, photographing both screens. It quits by itself. The text is set on the
 * edit boxes directly; the only key sent is the inventory key, which must type a letter into a focused spelling rather than close
 * the screen. An IME is not exercised.
 */
public final class StationNamesClientCheck {
    private static final Logger LOGGER = LoggerFactory.getLogger(StationNamesClientCheck.class);
    private static final String[] TYPED = {"Tokyo", "東京", "とうきょう", "Tōkyō"};
    private static int ticks;
    private static BlockPos station;

    private StationNamesClientCheck() { }

    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            if (mc.screen instanceof TitleScreen && ticks++ == 0) {
                mc.createWorldOpenFlows().createFreshLevel("station-names-check-" + System.currentTimeMillis(),
                    new LevelSettings("Station names check", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(42L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            }
            return;
        }
        if (mc.player == null || mc.getOverlay() != null || mc.getSingleplayerServer() == null) {
            return;
        }
        int step = ++ticks - 200;
        if (step == 0) {
            GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), 1280, 720);
            mc.options.guiScale().set(3);
            mc.resizeDisplay();
            station = mc.player.blockPosition().offset(3, 1, 2);
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                for (int x = 1; x <= 5; x++) {
                    level.setBlockAndUpdate(station.offset(x - 3, -1, 2), AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
                }
                level.setBlockAndUpdate(station, AllBlocks.TRACK_STATION.getDefaultState());
                var block = (StationBlockEntity) level.getBlockEntity(station);
                var tag = block.saveWithoutMetadata(level.registryAccess());
                tag.put("TargetTrack", NbtUtils.writeBlockPos(new BlockPos(0, -1, 2)));
                tag.putBoolean("TargetDirection", false);
                block.loadWithComponents(tag, level.registryAccess());
                block.notifyUpdate();
            });
        } else if (step == 100 || step == 200) {
            if (!(mc.level.getBlockEntity(station) instanceof StationBlockEntity block) || block.getStation() == null) {
                LOGGER.error("STATION NAMES CHECK: the client has no station at {}", station);
                mc.stop();
                return;
            }
            mc.setScreen(new StationScreen(block, block.getStation()));
        } else if (step == 130) {
            List<EditBox> boxes = boxes(mc);
            LOGGER.info("STATION NAMES CHECK: {} fields before typing: {}", boxes.size(), boxes.stream().map(EditBox::getValue).toList());
            // The station's own name box comes first; the three spellings were added last.
            boxes.get(0).setValue(TYPED[0]);
            for (int i = 1; i < TYPED.length; i++) {
                boxes.get(boxes.size() - TYPED.length + i).setValue(TYPED[i]);
            }
        } else if (step == 140) {
            // The inventory key closes Create's screens; it must reach a focused spelling as a letter instead.
            List<EditBox> boxes = boxes(mc);
            EditBox english = boxes.get(boxes.size() - 1);
            mc.screen.setFocused(english);
            mc.screen.keyPressed(GLFW.GLFW_KEY_E, GLFW.glfwGetKeyScancode(GLFW.GLFW_KEY_E), 0);
            if (mc.screen != null) {
                mc.screen.charTyped('e', 0);
            }
            LOGGER.info("STATION NAMES CHECK: after the E key the screen is {} and the English field holds {}",
                mc.screen == null ? "closed" : mc.screen.getClass().getSimpleName(), english.getValue());
            english.setValue(TYPED[TYPED.length - 1]);
            if (mc.screen != null) {
                mc.screen.setFocused(null);
            }
        } else if (step == 150) {
            Screenshot.grab(mc.gameDirectory, "station-names-typed.png", mc.getMainRenderTarget(), message -> { });
        } else if (step == 160) {
            mc.setScreen(null);
        } else if (step == 240) {
            var server = mc.getSingleplayerServer();
            var kept = server.submit(() -> StationNames.get(server).of(TYPED[0])).join();
            LOGGER.info("STATION NAMES CHECK: reopened with {}, the server keeps {} for {}",
                boxes(mc).stream().map(EditBox::getValue).toList(), kept, TYPED[0]);
            Screenshot.grab(mc.gameDirectory, "station-names.png", mc.getMainRenderTarget(), message -> { });
        } else if (step == 260) {
            mc.stop();
        }
    }

    private static List<EditBox> boxes(Minecraft mc) {
        return mc.screen == null ? List.of() : mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
    }
}
