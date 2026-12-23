package net.createtraincontrol.lcd;

import net.createtraincontrol.lcd.design.ServerDesigns;
import net.createtraincontrol.lcd.network.DesignPayloads;
import net.createtraincontrol.lcd.network.StationPayloads;
import net.createtraincontrol.lcd.network.TrainDataPayload;
import net.createtraincontrol.lcd.train.StationBoards;
import net.createtraincontrol.lcd.train.TrainDataServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;

/** Common wiring of the train LCD: layout edits, train data, station boards and uploaded screens. */
public final class TrainLcd {
    private TrainLcd() { }

    public static void register(IEventBus bus) {
        // Ordinary players write the signage of these boards; their boarding positions need operator permission.
        ScreenSettings.SIGNED_BOARDS.forEach(screen -> net.createtraincontrol.screen.DisplayContent.sanitize(screen, json -> json.remove("boarding")));
        bus.addListener(net.createtraincontrol.lcd.network.SetLayoutPayload::register);
        bus.addListener(TrainDataPayload::register);
        bus.addListener(StationPayloads::register);
        bus.addListener(DesignPayloads::register);
        bus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            net.createtraincontrol.lcd.train.DirectionInstruction.register();
            if (net.createtraincontrol.compat.Mods.NAVIGATOR) {
                net.createtraincontrol.train.dispatch.RailServiceInstruction.register();
                net.createtraincontrol.train.dispatch.DispatchFollowInstruction.register();
            }
        }));
        NeoForge.EVENT_BUS.addListener(LcdCommands::register);
        NeoForge.EVENT_BUS.addListener(TrainDataServer::tick);
        NeoForge.EVENT_BUS.addListener(TrainDataServer::stopped);
        NeoForge.EVENT_BUS.addListener(StationBoards::tick);
        NeoForge.EVENT_BUS.addListener(StationBoards::stopped);
        NeoForge.EVENT_BUS.addListener(ServerDesigns::login);
        NeoForge.EVENT_BUS.addListener(ServerDesigns::logout);
        NeoForge.EVENT_BUS.addListener(ServerDesigns::tick);
        NeoForge.EVENT_BUS.addListener(ServerDesigns::stopped);
    }
}
