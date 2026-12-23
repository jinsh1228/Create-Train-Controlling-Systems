package net.createtraincontrol.client;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.Locale;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.createtraincontrol.lcd.LcdMountBounds;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.lcd.client.LcdScreen;
import net.createtraincontrol.lcd.client.TrainDataClient;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.LoggerFactory;

/**
 * Developer check, active only with -Dcreatetraincontrol.lcdCheck=true (Gradle: -PlcdCheck). It makes a flat world, places train
 * LCDs, builds the four test trains with one LCD each and photographs the screens, mounts against a wall from the side, the designer and the Ponder scene with the
 * real renderer. In the designer it drags a display wider and turns the view with the real mouse handlers, sets the brightness and applies the draft through the
 * real payload. It copies an LCD with Create's clipboard, binds one to a station with a Display Link, and checks that each
 * train's LCD is lit exactly when that train has CEE auxiliary power. Then it quits.
 */
public final class LcdClientCheck {
    private static final String LCD = CreateTrainControl.MOD_ID + ":train_lcd";
    /** Settings of the printed JR West header: the header part, a station and the signage of the line. */
    private static final String PRINTED_SIGN = "{\"part\":\"sign\",\"station\":{\"kind\":\"name\",\"value\":\"GTO HOME\"},"
            + "\"line\":{\"name\":\"大阪環状線(内回り)\",\"en\":\"Osaka Loop Line\",\"letter\":\"O\",\"color\":\"#e60012\"},"
            + "\"direction\":\"西九条・新今宮・天王寺方面\",\"directionEn\":\"for Nishikujo, Shin-Imamiya & Tennoji\","
            + "\"through\":[{\"letter\":\"P\",\"color\":\"#e4007f\"},{\"letter\":\"Q\",\"color\":\"#00a0de\"}]}";
    /** The JR East board with a printed platform number, after the photo of platform 10 at Tokyo station. */
    private static final String PLATFORM_SIGN = "{\"part\":\"sign\",\"station\":{\"kind\":\"name\",\"value\":\"GTO HOME\"},\"platform\":\"10\","
            + "\"line\":{\"name\":\"東海道線\",\"en\":\"Tōkaidō Line\",\"letter\":\"JT\",\"color\":\"#f68b1e\"},"
            + "\"direction\":\"横浜・小田原・熱海・伊東方面／踊り子\",\"directionEn\":\"for Yokohama, Odawara, Atami & Itō / Limited Express Odoriko\"}";
    private static final BlockPos DESIGNED = new BlockPos(2, -59, -40);
    private static final BlockPos PASTED = new BlockPos(10, -59, -40);
    /** The widened mount on the wall: three blocks of wall are behind its display. */
    private static final BlockPos WIDE = new BlockPos(-5, -55, -51);
    /** With -PlcdCheckScreen the test trains show this screen, photographed three times four seconds apart. */
    private static final String SCREEN = System.getProperty("createtraincontrol.lcdCheck.screen");
    /** Faces east with a wall behind it: gold is at the viewer's right of the mount, diamond above it. */
    private static final BlockPos EAST = new BlockPos(-20, -58, -50);
    private static volatile boolean clipboard;
    private static volatile boolean designed;
    private static volatile boolean linked;
    private static int phase;
    private static int ticks;

    private LcdClientCheck() { }

    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        try {
            step(mc);
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger(LcdClientCheck.class).error("LCD CHECK FAILED", failure);
            phase = -1;
            mc.stop();
        }
    }

    private static void command(Minecraft mc, String... commands) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            for (String command : commands) {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
            }
        });
    }

    /** A mount whose single display shows a bundled screen at this size in 1/16 block. */
    private static String shaped(int x, int y, String screen, int width, int height) {
        return "setblock " + x + " " + y + " -40 " + LCD + "_base[facing=north]{Panels:[{Screen:\"" + CreateTrainControl.MOD_ID + ":" + screen
            + "\",Data:\"{}\",X:8f,Y:8f,Width:" + width + "f,Height:" + height + "f}]}";
    }

    private static void shoot(Minecraft mc, String name) {
        mc.getToasts().clear();
        Screenshot.grab(mc.gameDirectory, "train-lcd-" + name + ".png", mc.getMainRenderTarget(), message -> { });
    }

    private static boolean next(int wait) {
        if (++ticks <= wait) {
            return false;
        }
        ticks = 0;
        phase++;
        return true;
    }

    private static void step(Minecraft mc) {
        if (phase < 0) {
            return;
        }
        if (phase >= 2 && mc.getSingleplayerServer() != null) {
            var server = mc.getSingleplayerServer();
            server.execute(() -> RailwayTestWorld.tick(server.overworld()));
        }
        if (phase == 0) {
            if (mc.screen instanceof TitleScreen && mc.level == null && mc.getOverlay() == null && next(100)) {
                mc.createWorldOpenFlows().createFreshLevel("lcd-check-" + System.currentTimeMillis(),
                    new LevelSettings("LCD check", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(42L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            }
        } else if (phase == 1) {
            if (mc.level != null && mc.player != null && mc.getOverlay() == null && next(100)) {
                String id = CreateTrainControl.MOD_ID + ":";
                command(mc, "time set noon", "gamerule doDaylightCycle false", "fill -2 -60 -39 10 -55 -39 create:railway_casing",
                    "setblock 0 -59 -40 " + LCD + "[facing=north]{Screen:\"" + id + "welcome\",Data:'{\"destination\":\"Central\",\"nextStation\":\"Foundry\"}'}",
                    "setblock 2 -59 -40 " + LCD + "[facing=north]{Screen:\"" + id + "clock\",Material:{Name:\"minecraft:oak_planks\"},Item:{id:\"minecraft:oak_planks\",count:1}}",
                    "setblock 4 -59 -40 " + LCD + "[facing=north]{Screen:\"" + id + "keihin_tohoku\",Material:{Name:\"minecraft:copper_block\"},Item:{id:\"minecraft:copper_block\",count:1}}",
                    "setblock 6 -59 -40 " + LCD + "[facing=north]{Screen:\"" + id + "telemetry\"}",
                    "setblock 8 -59 -40 " + LCD + "[facing=north]{Screen:\"" + id + "images\"}",
                    "setblock 4 -57 -40 " + LCD + "_base[facing=north]{Panels:[{Screen:\"" + id + "departures\",Data:\"{}\",X:8f,Y:8f,Width:46f,Height:11.5f,Thickness:1f}]}",
                    // Side view of mounts against a wall: default depth, a wedge and a widened mount.
                    "fill -5 -60 -50 -5 -54 -50 minecraft:oak_planks", "fill -9 -60 -51 -9 -59 -50 minecraft:glass",
                    "setblock -5 -59 -51 " + LCD + "[facing=north]",
                    "fill -21 -60 -52 -21 -56 -48 minecraft:stone_bricks", "setblock -21 -58 -51 minecraft:gold_block",
                    "setblock -21 -57 -50 minecraft:diamond_block", "setblock -20 -58 -50 " + LCD + "[facing=east]",
                    "setblock -5 -57 -51 " + LCD + "[facing=north,thickness=4,top_thickness=11]",
                    "setblock -5 -55 -51 " + LCD + "_base[facing=north,thickness=8]{Panels:[{Screen:\"" + id + "clock\",Data:\"{}\",X:8f,Y:8f,Width:46f,Height:7f}]}",
                    // Displays that are not 2:1: wide ones in one column, square and upright ones beside them.
                    "fill 17 -60 -39 32 -52 -39 create:railway_casing",
                    shaped(20, -59, "keihin_tohoku", 46, 7), shaped(20, -58, "west_vision", 46, 7), shaped(20, -57, "welcome", 46, 7),
                    shaped(20, -56, "images", 46, 7), shaped(24, -58, "welcome", 24, 24), shaped(26, -58, "clock", 12, 24),
                    shaped(28, -58, "departures", 24, 24), shaped(24, -55, "keihin_tohoku", 24, 24),
                    shaped(26, -55, "telemetry", 12, 24), shaped(28, -55, "west_vision", 24, 24),
                    // The JR West board with its header printed on a black mount above a display of the LED rows.
                    "fill 37 -60 -39 48 -54 -39 minecraft:white_concrete",
                    // Invisible blocks to stand on, so the camera looks at the printed boards level.
                    "fill 40 -60 -41 44 -59 -41 minecraft:barrier",
                    "setblock 40 -57 -40 " + LCD + "_base[facing=north]{Material:{Name:\"minecraft:black_concrete\"},"
                            + "Item:{id:\"minecraft:black_concrete\",count:1},Panels:["
                            + "{Screen:\"" + id + "jrw_led_departures\",Data:'" + PRINTED_SIGN + "',X:8f,Y:13.875f,Width:46f,Height:5.75f,Printed:1b},"
                            + "{Screen:\"" + id + "jrw_led_departures\",Data:'{\"part\":\"led\",\"station\":{\"kind\":\"name\",\"value\":\"GTO HOME\"}}',"
                            + "X:8f,Y:5.5f,Width:46f,Height:10f}]}",
                    "setblock 44 -57 -40 " + LCD + "_base[facing=north]{Material:{Name:\"minecraft:gray_concrete\"},"
                            + "Item:{id:\"minecraft:gray_concrete\",count:1},Panels:["
                            + "{Screen:\"" + id + "jre_led_platform_departures\",Data:'" + PLATFORM_SIGN + "',X:8f,Y:13.5f,Width:48f,Height:6f,Printed:1b},"
                            + "{Screen:\"" + id + "jre_led_platform_departures\",Data:'{\"part\":\"led\",\"station\":{\"kind\":\"name\",\"value\":\"GTO HOME\"}}',"
                            + "X:9.25f,Y:7.375f,Width:40f,Height:6.25f}]}");
                var server = mc.getSingleplayerServer();
                server.execute(() -> RailwayTestWorld.build(server.overworld()));
                // The railway build moves the player to its own spawn, so the camera is placed afterwards.
                command(mc, "tp @a 4.5 -60 -43.4 0 -4");
                mc.options.hideGui = true;
            }
        } else if (phase == 2) {
            if (next(200)) {
                shoot(mc, "screens");
                command(mc, "tp @a 40.5 -58.0 -40.9 0 0");
                phase = 18;
            }
        } else if (phase == 18) {
            if (next(60)) {
                shoot(mc, "printed");
                command(mc, "tp @a 44.5 -58.0 -40.9 0 0");
                phase = 19;
            }
        } else if (phase == 19) {
            if (next(60)) {
                shoot(mc, "printed-jre");
                phase = 20;
            }
        } else if (phase == 20) {
            if (next(5)) {
                command(mc, "tp @a -8.5 -58 -50.0 -90 0");
            }
        } else if (phase == 21) {
            if (next(60)) {
                shoot(mc, "wall");
                mc.player.getAbilities().flying = true;
                mc.player.onUpdateAbilities();
                command(mc, "tp @a 25.1 -58.2 -43.8 0 0");
                phase = 70;
            }
        } else if (phase == 70) {
            if (next(100)) {
                // Every bundled screen fills a display that is wider, squarer or more upright than 2:1.
                shoot(mc, "aspect");
                command(mc, "tp @a 25.5 -59.1 -42.5 0 0");
            }
        } else if (phase == 71) {
            if (next(40)) {
                shoot(mc, "aspect-tall");
                command(mc, "tp @a 25.5 -59.1 -41.3 0 0");
            }
        } else if (phase == 72) {
            if (next(40)) {
                // Close to the square and the upright display, where a taller viewport leaves fewer pixels per CSS px.
                shoot(mc, "aspect-near");
                command(mc, "tp @a 20.5 -59.6 -42.3 0 0");
            }
        } else if (phase == 73) {
            if (next(40)) {
                shoot(mc, "aspect-wide");
                mc.player.getAbilities().flying = false;
                mc.player.onUpdateAbilities();
                phase = 3;
            }
        } else if (phase == 3) {
            if (next(20)) {
                mc.options.hideGui = false;
                // Create's clipboard: right-click copies the designed LCD, left-click pastes it onto an empty mount.
                command(mc, "tp @a 2.5 -60 -41.5 0 0", "setblock 10 -59 -40 " + LCD + "_base[facing=north]",
                    "item replace entity @a weapon.mainhand with create:clipboard");
                phase = 41;
            }
        } else if (phase == 41) {
            if (next(20)) {
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(DESIGNED).add(0, 0, -.2), Direction.NORTH, DESIGNED, false));
            }
        } else if (phase == 42) {
            if (next(10)) {
                command(mc, "tp @a 10.5 -60 -41.5 0 0");
            }
        } else if (phase == 43) {
            if (next(20)) {
                mc.gameMode.startDestroyBlock(PASTED, Direction.NORTH);
            }
        } else if (phase == 44) {
            if (next(20)) {
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    var level = server.overworld();
                    clipboard = level.getBlockEntity(DESIGNED) instanceof LcdBlockEntity source && level.getBlockEntity(PASTED) instanceof LcdBlockEntity copy
                        && !source.panels().isEmpty() && copy.panels().equals(source.panels());
                    LoggerFactory.getLogger(LcdClientCheck.class).info("LCD CHECK clipboard: pasted={}", clipboard);
                });
                phase = 45;
            }
        } else if (phase == 45) {
            if (next(10)) {
                // Within reach of the widened mount on the wall, so the server accepts the designer's draft.
                // The wall is widened only now: the side view above needs the single column.
                command(mc, "fill -8 -57 -50 -2 -53 -50 minecraft:oak_planks", "tp @a -4.5 -60 -53.5 0 -40");
            }
        } else if (phase == 46) {
            if (next(20)) {
                if (!(mc.level.getBlockEntity(WIDE) instanceof LcdBlockEntity lcd)) {
                    throw new IllegalStateException("No LCD at " + WIDE);
                }
                mc.setScreen(new LcdScreen(lcd));
            }
        } else if (phase == 47) {
            if (next(20)) {
                // The display's own +x edge is at the viewer's left: pulling it left widens the display.
                var designer = (LcdScreen) mc.screen;
                var grip = designer.handle(1, 0);
                designer.mouseClicked(grip.x, grip.y, 0);
                designer.mouseDragged(grip.x - 12, grip.y, 0, -12, 0);
                float width = designer.panels().getFirst().width();
                if (!(width > 46)) {
                    throw new IllegalStateException("Dragging a handle did not widen the display: " + width);
                }
            }
        } else if (phase == 48) {
            if (next(10)) {
                // Photographed while the handle is still held: the selection outline and the eight handles are drawn.
                shoot(mc, "designer");
                var designer = (LcdScreen) mc.screen;
                var grip = designer.handle(1, 0);
                designer.mouseReleased(grip.x, grip.y, 0);
                var center = designer.handle(0, 0);
                designer.mouseClicked(center.x, center.y, 1);
                designer.mouseDragged(center.x + 70, center.y - 30, 1, 70, -30);
                designer.mouseReleased(center.x + 70, center.y - 30, 1);
                if (Math.abs(designer.handle(0, 1).x - designer.handle(0, 0).x) < 0.01f && Math.abs(designer.handle(1, 0).y - designer.handle(0, 0).y) < 0.01f) {
                    throw new IllegalStateException("Dragging with the right button did not turn the view");
                }
            }
        } else if (phase == 49) {
            if (next(10)) {
                shoot(mc, "designer-3d");
                ((LcdScreen) mc.screen).orbit(2.5f, 0.3f);
            }
        } else if (phase == 50) {
            if (next(10)) {
                // From behind: the wall hides the mount and the displays.
                shoot(mc, "designer-back");
                var designer = (LcdScreen) mc.screen;
                designer.orbit(0, 0);
                // From the front: click the mount just below its upper edge, then pull its upper depth handle. Depth cannot be
                // followed from the front, so pressing the handle turns the view and the same drag then deepens the mount.
                var upper = designer.mountHandle(1);
                var lower = designer.mountHandle(-1);
                double frameX = upper.x + (lower.x - upper.x) * 0.05;
                double frameY = upper.y + (lower.y - upper.y) * 0.05;
                designer.mouseClicked(frameX, frameY, 0);
                designer.mouseReleased(frameX, frameY, 0);
                designer.mouseClicked(upper.x, upper.y, 0);
                designer.mouseDragged(upper.x + 40, upper.y - 17, 0, 40, -17);
            }
        } else if (phase == 51) {
            if (next(10)) {
                // Photographed while the handle is still held: the mount's outline and its two depth handles are drawn.
                shoot(mc, "designer-mount");
                var designer = (LcdScreen) mc.screen;
                designer.mouseReleased(0, 0, 0);
                // From the front again, with the mount still selected: its edge at the viewer's right is pulled outward and
                // its upper edge upward.
                designer.orbit(0, 0);
                var right = designer.frameHandle(-1, 0);
                designer.mouseClicked(right.x, right.y, 0);
                designer.mouseDragged(right.x + 25, right.y, 0, 25, 0);
                designer.mouseReleased(right.x + 25, right.y, 0);
                // A drag leaves the view where it is; the front button centres it on the wider mount.
                designer.orbit(0, 0);
                var upper = designer.frameHandle(0, 1);
                designer.mouseClicked(upper.x, upper.y, 0);
                designer.mouseDragged(upper.x, upper.y - 20, 0, 0, -20);
                phase = 60;
            }
        } else if (phase == 60) {
            if (next(10)) {
                // Photographed while the handle is still held: the eight handles of the frame and the two of its depth.
                shoot(mc, "designer-frame");
                var designer = (LcdScreen) mc.screen;
                designer.mouseReleased(0, 0, 0);
                phase = 52;
                // The brightness slider in the header of the view, then the Done button.
                designer.mouseClicked(54 + 50 + 30, 33, 0);
                designer.mouseReleased(54 + 50 + 30, 33, 0);
                designer.mouseClicked(designer.width - 40, designer.height - 14, 0);
                designer.mouseReleased(designer.width - 40, designer.height - 14, 0);
            }
        } else if (phase == 52) {
            if (next(40)) {
                if (mc.screen != null) {
                    throw new IllegalStateException("The server did not accept the designer's draft");
                }
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    designed = server.overworld().getBlockEntity(WIDE) instanceof LcdBlockEntity saved
                        && saved.panels().getFirst().width() > 46 && saved.brightness() < 100 && saved.topThickness() > 8 && saved.baseThickness() == 8
                        && saved.frame() != null && saved.frame().maxY() > 13 && saved.frame().minY() == 3
                        && saved.frame().maxX() > LcdMountBounds.of(saved.panels()).maxX() + 1;
                    LoggerFactory.getLogger(LcdClientCheck.class).info("LCD CHECK designer: applied={}, mount depth top {} bottom {}, frame {}", designed,
                        server.overworld().getBlockEntity(WIDE) instanceof LcdBlockEntity mount ? mount.topThickness() : -1,
                        server.overworld().getBlockEntity(WIDE) instanceof LcdBlockEntity mount ? mount.baseThickness() : -1,
                        server.overworld().getBlockEntity(WIDE) instanceof LcdBlockEntity mount ? mount.frame() : null);
                });
                // Level with the mount and five blocks in front of it, for the mount as the chunk draws it.
                mc.player.getAbilities().flying = true;
                mc.player.onUpdateAbilities();
                command(mc, "tp @a -4.5 -56 -55.5 0 0");
                phase = 61;
            }
        } else if (phase == 61) {
            if (next(20)) {
                // The mount in the world after the frame was applied: the chunk is meshed again with the new extent.
                shoot(mc, "frame-world");
                // Only the frame changes now and the block state stays: the client has to mesh the chunk again from the
                // block entity's update alone.
                var server = mc.getSingleplayerServer();
                server.execute(() -> ((LcdBlockEntity) server.overworld().getBlockEntity(WIDE)).setFrame(new LcdMountBounds(-17, 35, -6, 16)));
                phase = 62;
            }
        } else if (phase == 62) {
            if (next(20)) {
                shoot(mc, "frame-world-lower");
                // Back to the automatic extent with one display far larger than the block: the mount follows it.
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    var lcd = (LcdBlockEntity) server.overworld().getBlockEntity(WIDE);
                    lcd.setFrame(null);
                    lcd.setPanels(java.util.List.of(new net.createtraincontrol.lcd.DisplayPanel(
                            net.createtraincontrol.lcd.DisplayPanel.DEFAULT_CONTENT, 8, 10, 40, 24, 0, 0, 0)));
                });
                // From the front right, so the mount's depth shows behind the whole display.
                command(mc, "tp @a -1.5 -55.5 -54.5 40 10");
                phase = 63;
            }
        } else if (phase == 63) {
            if (next(20)) {
                shoot(mc, "mount-follows-display");
                phase = 53;
                // A mount that does not face north: the wall and the mount are turned into the mount's own frame.
                if (!(mc.level.getBlockEntity(EAST) instanceof LcdBlockEntity lcd)) {
                    throw new IllegalStateException("No LCD at " + EAST);
                }
                mc.setScreen(new LcdScreen(lcd));
            }
        } else if (phase == 53) {
            if (next(20)) {
                var designer = (LcdScreen) mc.screen;
                var grip = designer.handle(1, 0);
                designer.mouseClicked(grip.x, grip.y, 0);
                designer.mouseDragged(grip.x - 30, grip.y, 0, -30, 0);
                float width = designer.panels().getFirst().width();
                if (!(width > 14)) {
                    throw new IllegalStateException("Dragging a handle on the east-facing LCD did not widen the display: " + width);
                }
                designer.mouseReleased(grip.x - 30, grip.y, 0);
                // The mount of an LCD that does not face north: select it just below its upper edge and raise that edge.
                var depth = designer.mountHandle(1);
                var below = designer.mountHandle(-1);
                designer.mouseClicked(depth.x + (below.x - depth.x) * 0.05, depth.y + (below.y - depth.y) * 0.05, 0);
                designer.mouseReleased(depth.x, depth.y, 0);
                var upper = designer.frameHandle(0, 1);
                designer.mouseClicked(upper.x, upper.y, 0);
                designer.mouseDragged(upper.x, upper.y - 25, 0, 0, -25);
            }
        } else if (phase == 54) {
            if (next(10)) {
                shoot(mc, "designer-east");
                mc.setScreen(null);
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    // The JR West LED board with the platform signage a player writes in the designer.
                    if (server.overworld().getBlockEntity(EAST) instanceof LcdBlockEntity lcd) {
                        lcd.setContent(new net.createtraincontrol.screen.DisplayContent(CreateTrainControl.MOD_ID + ":jrw_led_departures",
                                "{\"line\":{\"name\":\"京浜東北線・根岸線\",\"en\":\"Keihin-Tōhoku・Negishi Line\",\"letter\":\"JK\",\"color\":\"#00b2e5\"},"
                                        + "\"direction\":\"川崎・横浜・大船方面\",\"directionEn\":\"for Kawasaki, Yokohama & Ōfuna\","
                                        + "\"stations\":[{\"name\":\"GTO FAR\",\"en\":\"GTO Far\",\"number\":\"02\"},"
                                        + "{\"name\":\"GTO HOME\",\"en\":\"GTO Home\",\"number\":\"01\"}],"
                                        + "\"services\":[{\"name\":\"普通\",\"en\":\"Local\"}],"
                                        + "\"through\":[{\"letter\":\"P\",\"color\":\"#1d4fa0\"},{\"letter\":\"Q\",\"color\":\"#00a050\"}]}"));
                    }
                });
            }
        } else if (phase == 55) {
            if (next(20)) {
                if (!(mc.level.getBlockEntity(EAST) instanceof LcdBlockEntity lcd)) {
                    throw new IllegalStateException("No LCD at " + EAST);
                }
                mc.setScreen(new LcdScreen(lcd));
            }
        } else if (phase == 56) {
            if (next(20)) {
                try {
                    // One saved signage preset, so the presets tab has something to list.
                    new net.createtraincontrol.lcd.client.BoardSignPresets(mc.gameDirectory.toPath()).save(
                            new net.createtraincontrol.lcd.client.BoardSignPresets.Preset("大宮 高崎線", com.google.gson.JsonParser.parseString(
                                    "{\"line\":{\"name\":\"高崎線\",\"en\":\"Takasaki Line\",\"color\":\"#f68b1e\"},"
                                            + "\"direction\":\"大宮・東京・新宿・横浜方面\"}").getAsJsonObject()));
                } catch (java.io.IOException exception) {
                    throw new IllegalStateException("Could not save a signage preset", exception);
                }
                mc.setScreen(new net.createtraincontrol.lcd.client.BoardSignScreen((LcdScreen) mc.screen));
            }
        } else if (phase == 57) {
            // Each tab of the signage screen: line, stations, train types, through lines, display and presets.
            String[][] steps = {{"board-sign", "stations"}, {"board-sign-stations", "services"}, {"board-sign-services", "through"},
                {"board-sign-through", "display"}, {"board-sign-display", "presets"}};
            if (ticks > 0 && ticks % 20 == 0 && ticks / 20 <= steps.length) {
                var step = steps[ticks / 20 - 1];
                shoot(mc, step[0]);
                ((net.createtraincontrol.lcd.client.BoardSignScreen) mc.screen).showTab(step[1]);
            }
            if (next(120)) {
                shoot(mc, "board-sign-presets");
                mc.setScreen(null);
                phase = 5;
            }
        } else if (phase == 5) {
            if (next(20)) {
                // The LCD display item has only the LCD scene; the LCD block opens the board tutorial first.
                PonderUI ui = PonderUI.of(CreateTrainControl.location("train_lcd_screen"));
                mc.setScreen(ui);
                ui.seekToTime(260);
            }
        } else if (phase == 6) {
            if (mc.getOverlay() == null && next(80)) {
                shoot(mc, "ponder");
                // An open Ponder screen pauses the integrated server, and the trains must finish their round trip.
                mc.setScreen(null);
                mc.options.hideGui = true;
            }
        } else if (phase == 7) {
            // RailwayTestWorld parks every train at its home station with a paused schedule after one round trip.
            var trains = Create.RAILWAYS.trains.values();
            boolean parked = trains.size() == 4 && trains.stream().allMatch(train -> train.runtime.paused && Math.abs(train.speed) < 1e-4);
            if (++ticks > 6000) {
                throw new IllegalStateException("The test trains did not return: " + trains.size());
            }
            if (parked) {
                ticks = 0;
                phase++;
                var server = mc.getSingleplayerServer();
                server.execute(() -> link(server.overworld()));
                mc.player.getAbilities().flying = true;
                command(mc, "tp @a 3.5 -59.2 12.2 0 2");
            }
        } else if (phase == 8) {
            // The carriages are only tracked once the player is near the stations.
            if (next(60)) {
                look(mc, false);
            }
        } else if (phase == 9) {
            if (SCREEN != null && ticks >= 100 && ticks <= 260 && (ticks - 100) % 80 == 0) {
                shoot(mc, "train-cycle-" + (ticks - 100) / 80);
            }
            if (next(SCREEN == null ? 100 : 260)) {
                shoot(mc, "train-powered");
                lit(mc, true);
                // Out of fuel, the diesel train has nothing left to light its LCD with.
                var server = mc.getSingleplayerServer();
                server.execute(() -> Create.RAILWAYS.trains.values().forEach(train -> train.carriages.forEach(carriage ->
                    carriage.storage.getFluids().drain(Integer.MAX_VALUE, net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE))));
                look(mc, true);
            }
        } else if (phase == 10) {
            if (next(100)) {
                shoot(mc, "train-diesel");
                lit(mc, false);
                if (!clipboard || !linked || !designed) {
                    throw new IllegalStateException("Clipboard paste: " + clipboard + ", station Display Link: " + linked + ", designer: " + designed);
                }
                LoggerFactory.getLogger(LcdClientCheck.class).info("LCD CHECK PASSED: three electric trains lit, the diesel train lit with fuel and dark without");
                mc.stop();
            }
        }
    }

    /** The LCDs of the three electric trains are lit, and that of the diesel train as long as it has fuel. */
    private static void lit(Minecraft mc, boolean fuelled) {
        int seen = 0;
        for (var entity : mc.level.entitiesForRendering()) {
            if (entity instanceof CarriageContraptionEntity carriage && lcd(carriage) != null) {
                boolean lit = TrainDataClient.powered((LcdBlockEntity) carriage.getContraption().getBlockEntityClientSide(lcd(carriage)));
                seen++;
                LoggerFactory.getLogger(LcdClientCheck.class).info("LCD CHECK {}: lit={}", diesel(carriage) ? "diesel train" : "electric train", lit);
                if (lit != (fuelled || !diesel(carriage))) {
                    throw new IllegalStateException("Train LCD power does not follow the train's electricity and fuel");
                }
            }
        }
        if (seen != 4) {
            throw new IllegalStateException("Expected four train LCDs, saw " + seen);
        }
    }

    /** A real Display Link on a station of the test railway, aimed at a new LCD, must bind that LCD to the station. */
    private static void link(ServerLevel level) {
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var station : graph.getPoints(EdgePointType.STATION)) {
                if (station.blockEntityPos == null || !(level.getBlockEntity(station.blockEntityPos) instanceof StationBlockEntity)) {
                    continue;
                }
                BlockPos source = station.blockEntityPos;
                BlockPos target = source.above(3);
                level.setBlock(target, CTBlocks.TRAIN_LCD.get().defaultBlockState(), 3);
                level.setBlock(source.above(), AllBlocks.DISPLAY_LINK.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP), 3);
                if (level.getBlockEntity(source.above()) instanceof DisplayLinkBlockEntity link) {
                    link.target(target);
                    link.targetLine = 0;
                    link.activeSource = DisplaySource.getAll(level, source).getFirst();
                    link.updateGatheredData();
                }
                linked = level.getBlockEntity(target) instanceof LcdBlockEntity lcd
                    && lcd.panels().getFirst().content().data().equals("{\"station\":{\"kind\":\"name\",\"value\":\"" + station.name + "\"}}");
                LoggerFactory.getLogger(LcdClientCheck.class).info("LCD CHECK display link from station {}: bound={}", station.name, linked);
                return;
            }
        }
    }

    private static boolean diesel(CarriageContraptionEntity carriage) {
        return carriage.getContraption().getBlocks().values().stream().anyMatch(block -> block.state().is(CTBlocks.UNDERFLOOR_DIESEL.get()));
    }

    private static BlockPos lcd(CarriageContraptionEntity carriage) {
        if (carriage.getContraption() == null) {
            return null;
        }
        for (var block : carriage.getContraption().getBlocks().values()) {
            if (block.state().is(CTBlocks.TRAIN_LCD.get())) {
                return block.pos();
            }
        }
        return null;
    }

    /** Stands in front of the LCD of the diesel train, or of the first electric train. */
    private static void look(Minecraft mc, boolean diesel) {
        for (var entity : mc.level.entitiesForRendering()) {
            if (entity instanceof CarriageContraptionEntity carriage && lcd(carriage) != null && diesel(carriage) == diesel) {
                Vec3 target = carriage.toGlobalVector(Vec3.atCenterOf(lcd(carriage)), 1);
                Vec3 eye = target.add(carriage.applyRotation(new Vec3(0, 0, -1), 1).scale(2.4));
                double yaw = Math.toDegrees(Math.atan2(eye.x - target.x, target.z - eye.z));
                command(mc, String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f %.1f 4", eye.x, eye.y - 1.5, eye.z, yaw));
                return;
            }
        }
        throw new IllegalStateException("No train LCD in view: diesel=" + diesel);
    }
}
