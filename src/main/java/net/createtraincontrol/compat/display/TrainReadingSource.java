package net.createtraincontrol.compat.display;

import java.util.List;
import java.util.Locale;

import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.source.PercentOrProgressBarDisplaySource;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;
import com.simibubi.create.content.trains.display.FlapDisplaySection;
import com.simibubi.create.foundation.gui.ModularGuiLineBuilder;

import net.createtraincontrol.CreateTrainControl;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * One chosen measurement of a train monitor or underfloor unit per display link, as a number, a percentage or a bar.
 */
public class TrainReadingSource extends PercentOrProgressBarDisplaySource {
    // Create stores the chosen index: append new measurements, never reorder.
    public static final List<String> KEYS = List.of("status", "speed", "train_max_speed", "voltage", "power", "train_current", "battery_charge",
        "train_output", "train_regeneration", "train_mass", "train_coaches", "train_design_speed", "train_acceleration", "feed_0");
    private static final String KEY = "display." + CreateTrainControl.MOD_ID + ".";

    public static String metric(DisplayLinkContext context) {
        int index = context.sourceConfig().getInt("Metric");
        return index < 0 || index >= KEYS.size() ? "" : KEYS.get(index);
    }

    private static TrainReadings source(DisplayLinkContext context) {
        return context.getSourceBlockEntity() instanceof TrainReadings readings ? readings : null;
    }

    private static Reading reading(DisplayLinkContext context) {
        var source = source(context);
        return source == null ? null : source.read(metric(context));
    }

    @Override
    protected Float getProgress(DisplayLinkContext context) {
        var reading = reading(context);
        return reading == null || reading.maximum() <= 0 ? null : (float) (reading.value() / reading.maximum());
    }

    @Override
    protected boolean progressBarActive(DisplayLinkContext context) {
        var reading = reading(context);
        return context.sourceConfig().getInt("Mode") == 2 && reading != null && reading.maximum() > 0;
    }

    @Override
    protected MutableComponent provideLine(DisplayLinkContext context, DisplayTargetStats stats) {
        var source = source(context);
        if (source != null && metric(context).equals("status")) {
            return source.statusText().copy();
        }
        var reading = reading(context);
        if (reading == null || !Double.isFinite(reading.value())) {
            return Component.literal("--");
        }
        if (context.sourceConfig().getInt("Mode") != 0) {
            return reading.maximum() > 0 ? super.provideLine(context, stats) : Component.literal("--");
        }
        return Component.literal(String.format(Locale.ROOT, "%.2f", reading.value()).replaceAll("\\.?0+$", ""));
    }

    @Override
    protected String getFlapDisplayLayoutName(DisplayLinkContext context) {
        return metric(context).equals("status") ? "TrainStatus" : super.getFlapDisplayLayoutName(context);
    }

    @Override
    protected FlapDisplaySection createSectionForValue(DisplayLinkContext context, int size) {
        return metric(context).equals("status") ? new FlapDisplaySection(size * FlapDisplaySection.MONOSPACE, "alphabet", false, false)
            : super.createSectionForValue(context, size);
    }

    @Override
    protected boolean allowsLabeling(DisplayLinkContext context) {
        return true;
    }

    @Override
    public int getPassiveRefreshTicks() {
        return 20;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void initConfigurationWidgets(DisplayLinkContext context, ModularGuiLineBuilder builder, boolean first) {
        if (first) {
            var source = source(context);
            builder.addSelectionScrollInput(0, 137, (input, label) -> input.forOptions(KEYS.stream()
                    .map(key -> (Component) Component.translatable(KEY + (source == null ? key : source.metricLabel(key)))).toList())
                .titled(Component.translatable(KEY + "metric")), "Metric");
        } else {
            builder.addSelectionScrollInput(0, 60, (input, label) -> input.forOptions(List.of(Component.translatable(KEY + "number"),
                Component.translatable(KEY + "percent"), Component.translatable(KEY + "bar"))).titled(Component.translatable(KEY + "format")), "Mode");
            builder.addTextInput(64, 73, (input, label) -> label.withTooltip(List.of(Component.translatable("create.display_source.label"))), "Label");
        }
    }
}
