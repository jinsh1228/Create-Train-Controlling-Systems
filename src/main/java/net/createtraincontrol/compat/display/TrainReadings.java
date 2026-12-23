package net.createtraincontrol.compat.display;

import net.minecraft.network.chat.Component;

/** A block entity whose measurements a display link can show. */
public interface TrainReadings {
    /** The reading for a display metric key, or null when this block has none. */
    Reading read(String metric);

    Component statusText();

    /** The translation suffix shown for a metric key in the link settings. */
    default String metricLabel(String key) {
        return key;
    }

}
