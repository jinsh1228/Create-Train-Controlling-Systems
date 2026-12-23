package net.createtraincontrol.train.dispatch.client;

import net.createtraincontrol.client.DispatchTestWorldClient;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload;
import net.createtraincontrol.train.dispatch.DispatchTestWorld;
import net.neoforged.neoforge.common.NeoForge;

/** Client side of rail dispatch. Loaded only with Railways Navigator. */
public final class RailDispatchClient {
    private RailDispatchClient() { }

    public static void register() {
        RailDesktopRenderers.register();
        DispatchPlanPayload.receiver = DispatchPlanScreen::accept;
        if (DispatchTestWorld.enabled()) {
            NeoForge.EVENT_BUS.addListener(DispatchTestWorldClient::tick);
        }
        if (Boolean.getBoolean("createtraincontrol.dispatchTestWorldShot")) {
            NeoForge.EVENT_BUS.addListener(DispatchTestWorldClient::shot);
        }
        if (Boolean.getBoolean("createtraincontrol.dispatchBoardCheck")) {
            NeoForge.EVENT_BUS.addListener(DispatchBoardCheck::tick);
        }
    }
}
