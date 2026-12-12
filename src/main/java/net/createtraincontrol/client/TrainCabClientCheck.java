package net.createtraincontrol.client;

import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.LoggerFactory;

/** Opt-in integration scenario with native carriage actors, wire loss and battery-driven navigation. */
public final class TrainCabClientCheck {
    private static int ticks;
    private static double startCharge;
    private static boolean done;
    private static boolean sawBatteryDriving;

    private TrainCabClientCheck() { }

    private static Train train() {
        return Create.RAILWAYS.trains.values().stream().filter(train -> train.name.getString().contains("IGBT")).findFirst().orElse(null);
    }

    private static void sources(ServerLevel level, double voltage) {
        for (var pos : java.util.List.of(new BlockPos(20, -60, 32), new BlockPos(-208, -60, 38))) {
            net.createtraincontrol.train.CeeVoltageSettings.set(level, pos, voltage);
        }
    }

    public static void tick(ServerLevel level) {
        var train = train();
        if (done || train == null || TrainTraction.state(train) == null) {
            return;
        }
        ticks++;
        if (ticks == 60) {
            for (var player : level.getServer().getPlayerList().getPlayers()) {
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
            }
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(),
                "tp @a 5.5 -58 29 0 20");
        }
        if (ticks == 200) {
            sources(level, 0);
        }
        if (ticks == 400) {
            startCharge = TrainTraction.view(train).batteryCharge();
            train.runtime.paused = false;
        }
        if (ticks >= 400 && ticks < 700) {
            var measured = TrainTraction.view(train);
            sawBatteryDriving |= measured.currentSpeed() > .01 && measured.usingBattery() && measured.voltage() == 0;
        }
        if (ticks % 50 == 0) {
            var view = TrainTraction.view(train);
            LoggerFactory.getLogger(TrainCabClientCheck.class).info("CAB CHECK tick {}: speed={}, kV={}, input kW={}, charge={}/{}, battery={}, auto={}",
                ticks, view.currentSpeed() * 72, view.voltage() / 1000, view.electricWatts() / 1000,
                view.batteryCharge(), view.batteries(), view.usingBattery(), view.automatic());
        }
        if (ticks == 700) {
            var view = TrainTraction.view(train);
            boolean pass = sawBatteryDriving && view.voltage() == 0
                && view.batteryCharge() < startCharge && view.batteries() == 2;
            LoggerFactory.getLogger(TrainCabClientCheck.class).info("CAB CHECK {}: actual scheduled train runs from CEE-timed underfloor batteries with no catenary supply",
                pass ? "PASS" : "FAILED");
            sources(level, 3000);
            Create.RAILWAYS.trains.values().forEach(other -> other.runtime.paused = false);
            level.getServer().saveEverything(false, true, true);
            done = true;
        }
    }
}
