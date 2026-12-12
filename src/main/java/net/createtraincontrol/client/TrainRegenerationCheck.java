package net.createtraincontrol.client;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.createtraincontrol.train.TrainTraction;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.LoggerFactory;

/** Opt-in native-world regression scenario. Never registered in ordinary play. */
public final class TrainRegenerationCheck {
    private static final Map<UUID, Observation> RESULTS = new HashMap<>();
    private static int ticks;
    private static int parkedAt = -1;
    private static boolean done;

    private static class Observation {
        boolean recovery;
        boolean chargeRise;
        boolean brakeMode;
        boolean visitedFar;
        boolean home;
        double previousCharge = 1.25;
        double joules;
    }

    private TrainRegenerationCheck() { }

    private static void sources(ServerLevel level, double voltage) {
        for (var pos : java.util.List.of(new BlockPos(20, -60, 32), new BlockPos(-208, -60, 38))) {
            net.createtraincontrol.train.CeeVoltageSettings.set(level, pos, voltage);
        }
    }

    public static void tick(ServerLevel level) {
        if (done || !level.getServer().getWorldData().getLevelName().equals("CFS Railway Test 0.15.0")) {
            return;
        }
        var trains = Create.RAILWAYS.trains.values().stream().filter(t -> !t.name.getString().contains("Diesel")).toList();
        if (trains.size() != 3 || trains.stream().anyMatch(t -> TrainTraction.state(t) == null)) {
            return;
        }
        ticks++;
        if (ticks == 100) {
            sources(level, 0);
            for (Train train : trains) {
                ((ICEETrainExtension)train).getElectricTrainData().accumulatorCharge = 1.25;
                RESULTS.put(train.id, new Observation());
                train.runtime.paused = false;
            }
        }
        for (Train train : trains) {
            var result = RESULTS.get(train.id);
            if (result == null || result.home) {
                continue;
            }
            var view = TrainTraction.view(train);
            boolean recovery = view.regenerationWatts() > 1 && view.voltage() == 0;
            result.recovery |= recovery;
            result.chargeRise |= recovery && view.batteryCharge() > result.previousCharge + 1e-9;
            result.brakeMode |= DriveSoundState.decode(TrainTraction.state(train).soundCode).mode() == DriveSoundState.BRAKE;
            result.joules += view.regenerationWatts() / 20;
            result.previousCharge = view.batteryCharge();
            var station = train.getCurrentStation();
            result.visitedFar |= station != null && station.name.endsWith("FAR");
            if (recovery && train.name.getString().contains("IGBT") && ticks % 10 == 0) {
                var anchor = train.carriages.getFirst().getDimensional(level).positionAnchor;
                if (anchor != null) {
                    for (var player : level.getServer().getPlayerList().getPlayers()) {
                        player.getAbilities().flying = true;
                        player.onUpdateAbilities();
                    }
                    String command = String.format(java.util.Locale.ROOT, "tp @a %.3f -58.5 30 0 15", anchor.x + 4);
                    level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(), command);
                }
            }
            if (result.visitedFar && station != null && station.name.endsWith("HOME") && Math.abs(train.speed) < 1e-6) {
                train.runtime.paused = true;
                result.home = true;
            }
            if (ticks % 20 == 0) {
                LoggerFactory.getLogger(TrainRegenerationCheck.class).info("REGEN CHECK {} tick {}: speed={} km/h, voltage={}, charge={}, recovered={} W",
                    train.name.getString(), ticks, view.currentSpeed() * 72, view.voltage(), view.batteryCharge(), view.regenerationWatts());
            }
        }
        if (parkedAt < 0 && RESULTS.size() == 3 && RESULTS.values().stream().allMatch(r -> r.home)) {
            parkedAt = ticks;
            sources(level, 3000);
        }
        if (parkedAt >= 0 && ticks >= parkedAt + 100 || ticks > 1800) {
            sources(level, 3000);
            boolean pass = parkedAt >= 0 && RESULTS.values().stream().allMatch(r -> r.home && r.recovery && r.chargeRise && r.brakeMode);
            LoggerFactory.getLogger(TrainRegenerationCheck.class).info("REGEN CHECK {}: all GTO/IGBT/SiC native scheduled round trips, battery SOC rises during braking; recovered={} J; client brake PCM frames={}",
                pass ? "PASS" : "FAILED", RESULTS.values().stream().mapToDouble(r -> r.joules).sum(), net.createtraincontrol.client.sound.VvvfAudio.BRAKE_FRAMES.get());
            level.getServer().saveEverything(false, true, true);
            done = true;
        }
    }
}
