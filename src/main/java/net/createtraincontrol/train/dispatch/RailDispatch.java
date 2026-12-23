package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.computer.ControlComputerEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;

/** Registers rail dispatch on the control computers and boards. Loaded only with Railways Navigator, whose lines it works from. */
public final class RailDispatch {
    private RailDispatch() { }

    public static void register(IEventBus bus) {
        bus.addListener(DispatchDestinationPayload::register);
        bus.addListener(DispatchPlanPayload::register);
        ControlComputerEntity.addExtension(DispatchConsole.EXTENSION);
        RailDesktopApps.register();
        if (DispatchTestWorld.enabled()) {
            NeoForge.EVENT_BUS.addListener(DispatchTestWorld::tick);
        }
        if (DispatchProvingLine.enabled()) {
            NeoForge.EVENT_BUS.addListener(DispatchProvingLine::tick);
        }
        if (DispatchPlanProving.enabled()) {
            NeoForge.EVENT_BUS.addListener(DispatchPlanProving::tick);
        }
    }
}
