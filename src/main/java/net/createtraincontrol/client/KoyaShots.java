package net.createtraincontrol.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Development helper for the Koya / Semboku world ({@code -PkoyaShots=<shots.json>}): opens the world named by
 * --quickPlaySingleplayer, visits every listed camera position and saves a screenshot, then quits.
 */
public final class KoyaShots {
    private static JsonArray shots;
    private static int ticks, shot, phase;

    private KoyaShots() { }

    private static void command(Minecraft mc, String text) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), text));
    }

    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getOverlay() != null || mc.getSingleplayerServer() == null || mc.screen != null) {
            return;
        }
        var log = LogUtils.getLogger();
        if (shots == null) {
            try {
                shots = JsonParser.parseString(Files.readString(Path.of(System.getProperty("createtraincontrol.koyaShots")), StandardCharsets.UTF_8)).getAsJsonArray();
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            mc.options.hideGui = true;
            mc.options.renderDistance().set(Integer.getInteger("createtraincontrol.koyaShots.distance", 10));
            mc.options.fov().set(70);
            command(mc, "gamemode spectator @a");
            command(mc, "time set noon");
            command(mc, "weather clear");
            ticks = 0;
            return;
        }
        ticks++;
        if (shot >= shots.size()) {
            if (ticks > 20) {
                log.info("KOYA SHOTS DONE {}", shot);
                mc.stop();
            }
            return;
        }
        JsonObject s = shots.get(shot).getAsJsonObject();
        if (phase == 0 && ticks > 20) {
            command(mc, String.format(java.util.Locale.ROOT, "tp @a %f %f %f %f %f", s.get("x").getAsDouble(), s.get("y").getAsDouble(), s.get("z").getAsDouble(),
                s.get("yaw").getAsDouble(), s.get("pitch").getAsDouble()));
            phase = 1;
            ticks = 0;
        } else if (phase == 1 && ticks > Integer.getInteger("createtraincontrol.koyaShots.wait", 200)) {
            Screenshot.grab(mc.gameDirectory, s.get("name").getAsString() + ".png", mc.getMainRenderTarget(), message -> { });
            log.info("KOYA SHOT {}", s.get("name").getAsString());
            shot++;
            phase = 0;
            ticks = 0;
        }
    }
}
