package net.createtraincontrol.displayboard;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.simibubi.create.AllDisplaySources;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.kinetics.gauge.SpeedGaugeBlockEntity;
import com.simibubi.create.content.kinetics.gauge.StressGaugeBlockEntity;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.thresholdSwitch.ThresholdSwitchBlockEntity;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.compat.display.TrainReadingSource;
import net.createtraincontrol.compat.display.TrainReadings;
import net.createtraincontrol.registry.CTDisplays;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class MicroMeasurements {
    static final Set<net.minecraft.resources.ResourceLocation> FAILED_ADAPTERS = ConcurrentHashMap.newKeySet();

    private MicroMeasurements() { }

    static CompoundTag sample(DisplayLinkContext link, List<Component> lines, History history) {
        var source = link.blockEntity().activeSource;
        var sourceBE = link.getSourceBlockEntity();
        var registry = link.level().registryAccess();
        long time = link.level().getGameTime();
        if (source == AllDisplaySources.KINETIC_SPEED.get() && sourceBE instanceof SpeedGaugeBlockEntity gauge) {
            boolean directional = link.sourceConfig().getInt("Directional") != 0;
            double rpm = directional ? gauge.getSpeed() : Math.abs(gauge.getSpeed());
            return trend(registry, source.getName(), value(rpm, "rpm"), rpm, time, "rpm",
                history, directional ? "signed_speed" : "speed");
        }
        if (source == AllDisplaySources.KINETIC_STRESS.get() && sourceBE instanceof StressGaugeBlockEntity gauge) {
            double used = gauge.getNetworkStress(), capacity = gauge.getNetworkCapacity();
            if (!Double.isFinite(used) || !Double.isFinite(capacity) || capacity <= 0) {
                return card(registry, source.getName(), label("no_capacity"), Component.empty());
            }
            return gauge(registry, source.getName(), value(used * 100 / capacity, "%"),
                label("stress_capacity", number(used), number(capacity)), used / capacity,
                used >= capacity ? 0xffeeab65 : 0xff61dac5);
        }
        if (source == AllDisplaySources.FILL_LEVEL.get() && sourceBE instanceof ThresholdSwitchBlockEntity threshold) {
            double span = (double) threshold.getMaxLevel() - threshold.getMinLevel();
            if (span <= 0 || threshold.getStockLevel() < 0) {
                return card(registry, source.getName(), label("no_inventory"), Component.empty());
            }
            double fill = (threshold.getStockLevel() - (double) threshold.getMinLevel()) / span;
            var data = gauge(registry, source.getName(), value(fill * 100, "%"),
                label(threshold.isPowered() ? "output_on" : "output_off"), fill, 0xff61dac5);
            data.putDouble("Low", Math.clamp((threshold.offWhenBelow - (double) threshold.getMinLevel()) / span, 0, 1));
            data.putDouble("High", Math.clamp((threshold.onWhenAbove - (double) threshold.getMinLevel()) / span, 0, 1));
            return data;
        }
        if (source == AllDisplaySources.REDSTONE_POWER.get()) {
            int signal = Math.max(link.level().getDirectSignalTo(link.getSourcePos()),
                link.level().getBlockState(link.getSourcePos()).getOptionalValue(BlockStateProperties.POWER).orElse(0));
            return gauge(registry, source.getName(), Component.literal(signal + " / 15"), Component.empty(), signal / 15d, 0xffef7878);
        }
        if (source == AllDisplaySources.BOILER.get() && sourceBE instanceof FluidTankBlockEntity tank) {
            var controller = tank.getControllerBE();
            if (controller == null || !controller.boiler.isActive()) {
                return card(registry, source.getName(), label("no_boiler"), Component.empty());
            }
            var boiler = controller.boiler;
            int size = boiler.getMaxHeatLevelForBoilerSize(controller.getTotalTankSize());
            int water = boiler.getMaxHeatLevelForWaterSupply();
            int heat = boiler.getTheoreticalHeatLevel();
            int level = Math.min(heat, Math.min(size, water));
            return card(registry, source.getName(),
                boiler.passiveHeat && size > 0 && water > 0 ? label("boiler_passive") : label("boiler_level", level),
                label("boiler_limits", size, water, heat, boiler.attachedEngines));
        }
        if (source == AllDisplaySources.ITEM_THROUGHPUT.get()) {
            int interval = Math.clamp(link.sourceConfig().getInt("Interval"), 0, 2);
            double rate = link.sourceConfig().contains("Inactive") ? 0
                : link.sourceConfig().getFloat("Rate") * 20 * Math.pow(60, interval);
            String unit = switch (interval) {
                case 1 -> "items_minute";
                case 2 -> "items_hour";
                default -> "items_second";
            };
            return trend(registry, source.getName(), label(unit, number(rate)), rate, time, "", history, unit);
        }
        if (source == AllDisplaySources.TIME_OF_DAY.get() || source == AllDisplaySources.STOPWATCH.get()
                || source == AllDisplaySources.CURRENT_FLOOR.get()
                || source == AllDisplaySources.COUNT_ITEMS.get() || source == AllDisplaySources.COUNT_FLUIDS.get()) {
            var primary = source == AllDisplaySources.TIME_OF_DAY.get() && !link.level().dimensionType().natural()
                ? Component.literal("--:--") : lines.isEmpty() ? Component.empty() : lines.getFirst();
            return card(registry, source.getName(), primary, Component.empty());
        }
        if (source != CTDisplays.TRAIN_READINGS.get()) {
            return null;
        }
        if (!(sourceBE instanceof TrainReadings readings)) {
            return null;
        }
        String metric = TrainReadingSource.metric(link);
        var title = Component.translatable("display." + CreateTrainControl.MOD_ID + "." + readings.metricLabel(metric));
        if (metric.equals("status")) {
            return lines.isEmpty() ? null : card(registry, title, lines.getFirst(), Component.empty());
        }
        var reading = readings.read(metric);
        if (reading == null || !Double.isFinite(reading.value())) {
            return null;
        }
        double measured = reading.value();
        return switch (metric) {
            case "power" -> trend(registry, title, value(measured, "kW"), measured, time, "kW", history, metric);
            case "voltage" -> trend(registry, title, value(measured, "V"), measured, time, "V", history, metric);
            case "speed", "battery_charge" -> reading.maximum() > 0
                ? gauge(registry, title, value(measured * 100 / reading.maximum(), "%"), Component.empty(),
                    measured / reading.maximum(), 0xff61dac5) : null;
            default -> null;
        };
    }

    static CompoundTag card(HolderLookup.Provider registry, Component title, Component current, Component detail) {
        var data = new CompoundTag();
        data.putString("Title", Component.Serializer.toJson(title, registry));
        data.putString("Value", Component.Serializer.toJson(current, registry));
        data.putString("Detail", Component.Serializer.toJson(detail, registry));
        return data;
    }

    private static CompoundTag gauge(HolderLookup.Provider registry, Component title, Component current, Component detail,
                                     double amount, int color) {
        var data = card(registry, title, current, detail);
        data.putDouble("Fill", Math.clamp(amount, 0, 1));
        data.putInt("Color", color);
        return data;
    }

    private static CompoundTag trend(HolderLookup.Provider registry, Component title, Component current, double measured,
                                     long time, String unit, History history, String key) {
        if (!Double.isFinite(measured)) {
            return card(registry, title, label("no_data"), Component.empty());
        }
        history.add(key, time, measured);
        var data = card(registry, title, current, Component.empty());
        data.putLongArray("Samples", history.snapshot(time));
        data.putString("Unit", unit);
        return data;
    }

    private static Component value(double number, String unit) {
        return Component.literal(number(number) + " " + unit);
    }

    private static String number(double number) {
        return String.format(Locale.ROOT, "%.1f", number);
    }

    public static Component label(String key, Object... args) {
        return Component.translatable("micro_display." + CreateTrainControl.MOD_ID + "." + key, args);
    }

    static final class History {
        private static final int MAX_SAMPLES = 32;
        private static final long WINDOW = 1_200;
        private record Sample(long tick, double value) { }
        private final ArrayDeque<Sample> samples = new ArrayDeque<>();
        private String key;

        void add(String metric, long tick, double value) {
            if (!metric.equals(key) || !samples.isEmpty() && tick < samples.getLast().tick()) {
                samples.clear();
                key = metric;
            }
            while (!samples.isEmpty() && tick - samples.getFirst().tick() > WINDOW) {
                samples.removeFirst();
            }
            if (samples.isEmpty() || tick - samples.getLast().tick() >= 20) {
                if (samples.size() >= MAX_SAMPLES) {
                    samples.removeFirst();
                }
                samples.addLast(new Sample(tick, value));
            }
        }

        long[] snapshot(long tick) {
            long[] result = new long[samples.size() * 2];
            int i = 0;
            for (var sample : samples) {
                result[i++] = tick - sample.tick();
                result[i++] = Double.doubleToLongBits(sample.value());
            }
            return result;
        }
    }
}
