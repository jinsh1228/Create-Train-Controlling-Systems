package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.computer.ControlComputerEntity;
import java.util.List;

import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.source.SingleLineDisplaySource;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;
import com.simibubi.create.foundation.gui.ModularGuiLineBuilder;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The rail dispatch source. On an LCD board it shows the line monitor or the control panel, chosen in the Display
 * Link's settings when it is connected; on other targets it shows the operating status.
 */
public final class DispatchDisplaySource extends SingleLineDisplaySource {
    /** Source setting holding the {@link DispatchLayout.View} ordinal. */
    public static final String VIEW = "View";

    @Override
    protected MutableComponent provideLine(DisplayLinkContext context, DisplayTargetStats stats) {
        return context.getSourceBlockEntity() instanceof ControlComputerEntity computer
            ? DispatchPanel.label(net.createtraincontrol.train.dispatch.DispatchConsole.of(computer).panel().status()).copy()
            : DispatchPanel.label("offline").copy();
    }

    @Override
    protected boolean allowsLabeling(DisplayLinkContext context) {
        return false;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void initConfigurationWidgets(DisplayLinkContext context, ModularGuiLineBuilder builder, boolean first) {
        if (first) {
            builder.addSelectionScrollInput(0, 137, (input, label) -> input.forOptions(List.<Component>of(
                    DispatchPanel.label("view.monitor"), DispatchPanel.label("view.operation")))
                .titled(DispatchPanel.label("view").copy()), VIEW);
        }
    }
}
