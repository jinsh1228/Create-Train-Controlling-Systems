package net.createtraincontrol.train;

import net.minecraft.nbt.CompoundTag;

public final class TrainMonitorData {
    private TrainMonitorData() { }

    public static CompoundTag save(TrainTraction.View view) {
        var tag = new CompoundTag();
        tag.putDouble("Max", view.maxSpeed());
        tag.putDouble("Output", view.mechanicalWatts());
        tag.putDouble("Diesel", view.dieselWatts());
        tag.putDouble("Input", view.electricWatts());
        tag.putDouble("Voltage", view.voltage());
        tag.putBoolean("Available", view.enabled());
        tag.putDouble("Mass", view.kilograms());
        tag.putDouble("Design", view.nominalSpeed());
        tag.putDouble("Acceleration", view.secondsTo95());
        tag.putDouble("Speed", view.currentSpeed());
        tag.putDouble("Charge", view.batteryCharge());
        tag.putInt("Batteries", view.batteries());
        tag.putBoolean("Battery", view.usingBattery());
        tag.putBoolean("Auto", view.automatic());
        tag.putInt("Coaches", view.coaches());
        tag.putBoolean("Braking", view.braking());
        tag.putBoolean("Grid", view.gridAvailable());
        tag.putDouble("Regeneration", view.regenerationWatts());
        tag.putDouble("MainReservoir", view.mainReservoirKpa());
        tag.putDouble("BrakeCylinder", view.brakeCylinderKpa());
        tag.putBoolean("Compressor", view.compressorRunning());
        tag.putBoolean("DieselAvailable", view.dieselAvailable());
        tag.putBoolean("Managed", view.managed());
        return tag;
    }

    public static TrainTraction.View load(CompoundTag tag) {
        return new TrainTraction.View(tag.getDouble("Max"), tag.getDouble("Output"), tag.getDouble("Diesel"), tag.getDouble("Input"),
            tag.getDouble("Voltage"), tag.getBoolean("Available"), tag.getDouble("Mass"), tag.getDouble("Design"),
            tag.getDouble("Acceleration"), tag.getDouble("Speed"), tag.getDouble("Charge"), tag.getInt("Batteries"),
            tag.getBoolean("Battery"), tag.getBoolean("Auto"), tag.getInt("Coaches"), tag.getBoolean("Braking"), tag.getBoolean("Grid"), tag.getDouble("Regeneration"),
            tag.contains("MainReservoir") ? tag.getDouble("MainReservoir") : Double.NaN,
            tag.contains("BrakeCylinder") ? tag.getDouble("BrakeCylinder") : Double.NaN, tag.getBoolean("Compressor"),
            tag.getBoolean("DieselAvailable"), tag.getBoolean("Managed"));
    }
}
