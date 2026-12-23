package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.computer.RackFan;
import net.createtraincontrol.computer.RackSoundMix;
import net.createtraincontrol.computer.RackSoundMix.Layer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The fan sounds of server racks: the level follows the temperature and changes crossfade over 0.75 s (the numbers behind {@code client.RackSounds}). */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RackSoundGameTests {
    private RackSoundGameTests() { }

    @GameTest(template = "test_computer")
    public static void cpuUsageWandersWithOneAppAndAFullRackRunsHard(GameTestHelper h) {
        var random = net.minecraft.util.RandomSource.create(42);
        var idle = new net.createtraincontrol.computer.RackUsage();
        for (int i = 0; i < 60; i++) {
            idle.second(0, random);
            h.assertTrue(idle.usage() > 0 && idle.usage() < .05, "An idle rack does only its own background work: " + idle.usage());
        }
        var app = new net.createtraincontrol.computer.RackUsage();
        double low = 1, high = 0, fanHigh = 0;
        for (int i = 0; i < 600; i++) {
            app.second(.1, random);
            low = Math.min(low, app.usage());
            high = Math.max(high, app.usage());
            fanHigh = Math.max(fanHigh, app.fan());
            h.assertTrue(app.usage() >= 0 && app.usage() <= 1 && app.fan() <= high + 1e-9, "Usage stays within 0 to 100 %");
        }
        h.assertTrue(low < .1 && high >= .5 && fanHigh >= RackFan.MEDIUM_LOAD,
            "One app's usage wanders and bursts, and the fans speed up with it: " + low + " to " + high + ", fans up to " + fanHigh);
        var full = new net.createtraincontrol.computer.RackUsage();
        for (int i = 0; i < 30; i++) {
            full.second(1, random);
            h.assertTrue(full.usage() > .3 && full.usage() <= 1, "With every app slot taken the rack stays busy: " + full.usage());
        }
        h.assertTrue(full.fan() > RackFan.MEDIUM_LOAD, "A full rack's fans run above idle: " + full.fan());
        h.succeed();
    }

    @GameTest(template = "test_computer")
    public static void fansSpeedUpWithTheTemperatureAndSlowDownLater(GameTestHelper h) {
        h.assertTrue(RackFan.level(30, 0, RackFan.Level.IDLE) == RackFan.Level.IDLE
                && RackFan.level(46, 0, RackFan.Level.IDLE) == RackFan.Level.MEDIUM
                && RackFan.level(61, 0, RackFan.Level.IDLE) == RackFan.Level.HIGH,
            "The fans speed up at 45 °C and at 60 °C");
        h.assertTrue(RackFan.level(58, 0, RackFan.Level.HIGH) == RackFan.Level.HIGH
                && RackFan.level(56, 0, RackFan.Level.HIGH) == RackFan.Level.MEDIUM
                && RackFan.level(43, 0, RackFan.Level.MEDIUM) == RackFan.Level.MEDIUM
                && RackFan.level(41, 0, RackFan.Level.MEDIUM) == RackFan.Level.IDLE,
            "The fans slow down only 3 °C below the temperature that raised them");
        h.assertTrue(RackFan.level(30, .2, RackFan.Level.IDLE) == RackFan.Level.IDLE
                && RackFan.level(30, .3, RackFan.Level.IDLE) == RackFan.Level.MEDIUM
                && RackFan.level(30, .7, RackFan.Level.IDLE) == RackFan.Level.HIGH
                && RackFan.level(61, .1, RackFan.Level.IDLE) == RackFan.Level.HIGH,
            "A cool rack's fans speed up with the load at 30 % and 70 %; the higher of load and temperature wins");
        h.assertTrue(RackFan.level(30, .6, RackFan.Level.HIGH) == RackFan.Level.HIGH
                && RackFan.level(30, .5, RackFan.Level.HIGH) == RackFan.Level.MEDIUM
                && RackFan.level(30, .2, RackFan.Level.MEDIUM) == RackFan.Level.MEDIUM
                && RackFan.level(30, .1, RackFan.Level.MEDIUM) == RackFan.Level.IDLE
                && RackFan.level(50, .1, RackFan.Level.HIGH) == RackFan.Level.MEDIUM,
            "The fans slow down only once the load is 10 % below what raised them, and not below what the temperature asks for");
        h.succeed();
    }

    private static RackSoundMix running() {
        var mix = new RackSoundMix();
        mix.update(true, RackFan.Level.IDLE);
        for (int i = 0; i < RackSoundMix.FADE_TICKS; i++) {
            mix.update(true, RackFan.Level.IDLE);
        }
        return mix;
    }

    @GameTest(template = "test_computer")
    public static void aLevelChangePlaysItsRecordingBetweenTwoCrossfades(GameTestHelper h) {
        var mix = running();
        h.assertTrue(mix.share(Layer.IDLE) == 1 && mix.share(Layer.HIGH) == 0 && !mix.takeBegin(Layer.STARTUP),
            "A rack that was already running is at its fan level at once, without a start-up sound");
        int length = Layer.IDLE_TO_HIGH.ticks;
        for (int tick = 1; tick <= length; tick++) {
            mix.update(true, RackFan.Level.HIGH);
            if (tick == 1) {
                h.assertTrue(mix.takeBegin(Layer.IDLE_TO_HIGH) && !mix.takeBegin(Layer.IDLE_TO_MEDIUM),
                    "Going from idle to high plays the idle-to-high recording, once");
            }
            float sum = 0;
            for (var layer : Layer.values()) {
                sum += layer == Layer.STARTUP || layer == Layer.SHUTDOWN ? 0 : mix.share(layer);
            }
            h.assertTrue(Math.abs(sum - 1) < 1e-4, "The loops and the recording add up to one sound at tick " + tick + ": " + sum);
            if (tick == RackSoundMix.FADE_TICKS / 2) {
                h.assertTrue(mix.volume(Layer.IDLE) > .6f && mix.volume(Layer.IDLE_TO_HIGH) > .6f,
                    "Halfway through the first fade both are heard at equal power: " + mix.volume(Layer.IDLE) + " / " + mix.volume(Layer.IDLE_TO_HIGH));
            }
            if (tick == RackSoundMix.FADE_TICKS + 5) {
                h.assertTrue(mix.share(Layer.IDLE_TO_HIGH) == 1 && mix.share(Layer.IDLE) == 0, "The recording plays on its own in between");
            }
        }
        h.assertTrue(mix.share(Layer.IDLE) == 0 && mix.share(Layer.IDLE_TO_HIGH) == 0 && mix.share(Layer.HIGH) == 1,
            "At the end of the recording only the high loop is left");
        h.succeed();
    }

    @GameTest(template = "test_computer")
    public static void aChangeDuringARecordingWaitsForItsEnd(GameTestHelper h) {
        var mix = running();
        mix.update(true, RackFan.Level.HIGH);
        mix.takeBegin(Layer.IDLE_TO_HIGH);
        for (int tick = 2; tick <= Layer.IDLE_TO_HIGH.ticks; tick++) {
            mix.update(true, RackFan.Level.MEDIUM);
            h.assertTrue(!mix.takeBegin(Layer.IDLE_TO_MEDIUM) && !mix.takeBegin(Layer.HIGH_TO_MEDIUM),
                "The running recording is not cut off at tick " + tick);
        }
        mix.update(true, RackFan.Level.MEDIUM);
        h.assertTrue(mix.takeBegin(Layer.HIGH_TO_MEDIUM), "When it ends, the fans go on from high to medium");
        h.succeed();
    }

    @GameTest(template = "test_computer")
    public static void startUpFadesIntoTheIdleFansAndShutDownFadesThemOut(GameTestHelper h) {
        var mix = new RackSoundMix();
        mix.update(false, RackFan.Level.IDLE);
        mix.update(true, RackFan.Level.IDLE);
        h.assertTrue(mix.takeBegin(Layer.STARTUP) && !mix.takeBegin(Layer.STARTUP) && mix.share(Layer.STARTUP) == 1
                && mix.share(Layer.IDLE) == 0,
            "Starting plays the start-up sound once, without the fans");
        for (int tick = 2; tick < RackSoundMix.STARTUP_TICKS - RackSoundMix.FADE_TICKS; tick++) {
            mix.update(true, RackFan.Level.IDLE);
        }
        h.assertTrue(mix.share(Layer.STARTUP) == 1 && mix.share(Layer.IDLE) == 0, "The start-up sound plays on its own to its end");
        for (int tick = 0; tick < RackSoundMix.FADE_TICKS; tick++) {
            mix.update(true, RackFan.Level.IDLE);
        }
        h.assertTrue(mix.share(Layer.STARTUP) == 0 && mix.share(Layer.IDLE) == 1, "In the last 0.75 s the idle fans take over");
        mix.update(false, RackFan.Level.IDLE);
        h.assertTrue(mix.takeBegin(Layer.SHUTDOWN) && mix.share(Layer.SHUTDOWN) == 1 && mix.share(Layer.IDLE) < 1,
            "Stopping plays the shut-down sound and starts to fade the fans");
        for (int tick = 0; tick < RackSoundMix.FADE_TICKS; tick++) {
            mix.update(false, RackFan.Level.IDLE);
        }
        h.assertTrue(mix.share(Layer.IDLE) == 0 && mix.share(Layer.MEDIUM) == 0 && mix.share(Layer.HIGH) == 0, "The fans are out");
        h.succeed();
    }
}
