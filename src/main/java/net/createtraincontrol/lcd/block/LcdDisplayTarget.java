package net.createtraincontrol.lcd.block;

import java.util.List;

import com.simibubi.create.api.behaviour.display.DisplayTarget;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * A Display Link placed on a Create station and aimed at a train LCD binds the chosen display to that station, so a
 * departure board needs no station picker. The link's text is not shown: the LCD draws its own screens.
 */
public class LcdDisplayTarget extends DisplayTarget {
    @Override
    public void acceptText(int line, List<MutableComponent> text, DisplayLinkContext context) {
        if (context.getTargetBlockEntity() instanceof LcdBlockEntity lcd && context.getSourceBlockEntity() instanceof StationBlockEntity source
            && source.getStation() != null) {
            lcd.setStation(line, source.getStation().name);
        }
    }

    @Override
    public DisplayTargetStats provideStats(DisplayLinkContext context) {
        int displays = context.getTargetBlockEntity() instanceof LcdBlockEntity lcd ? lcd.panels().size() : 1;
        return new DisplayTargetStats(Math.max(1, displays), 32, this);
    }

    @Override
    public Component getLineOptionText(int line) {
        return Component.translatable("create_train_controlling_systems.lcd.layout.panel", Character.toString('A' + line));
    }
}
