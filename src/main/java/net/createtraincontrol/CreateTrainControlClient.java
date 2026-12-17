package net.createtraincontrol;

import net.createtraincontrol.client.DispatchTestWorldClient;
import net.createtraincontrol.client.KoyaShots;
import net.createtraincontrol.client.LcdClientCheck;
import net.createtraincontrol.client.MaintenanceClientCheck;
import net.createtraincontrol.client.MasconHudCheck;
import net.createtraincontrol.client.RailwayClientCheck;
import net.createtraincontrol.client.SpeedLimitSignRenderer;
import net.createtraincontrol.client.TrainMonitorRenderer;
import net.createtraincontrol.client.TrainRegenerationCheck;
import net.createtraincontrol.client.UnderfloorModel;
import net.createtraincontrol.registry.CTBlocks;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = CreateTrainControl.MOD_ID, dist = Dist.CLIENT)
public class CreateTrainControlClient {
    public CreateTrainControlClient(IEventBus modEventBus) {
        net.createtraincontrol.client.mascon.MasconClient.register(modEventBus);
        net.createtraincontrol.train.dispatch.client.RailDesktopRenderers.register();
        if (Boolean.getBoolean("createtraincontrol.hudCheck")) {
            modEventBus.addListener((net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) ->
                event.registerAboveAll(CreateTrainControl.location("mascon_check"), MasconHudCheck::render));
            NeoForge.EVENT_BUS.addListener(MasconHudCheck::tick);
        }
        if (net.createtraincontrol.train.dispatch.DispatchTestWorld.enabled()) {
            NeoForge.EVENT_BUS.addListener(DispatchTestWorldClient::tick);
        }
        if (Boolean.getBoolean("createtraincontrol.dispatchTestWorldShot")) {
            NeoForge.EVENT_BUS.addListener(DispatchTestWorldClient::shot);
        }
        if (Boolean.getBoolean("createtraincontrol.dispatchBoardCheck")) {
            NeoForge.EVENT_BUS.addListener(net.createtraincontrol.train.dispatch.client.DispatchBoardCheck::tick);
        }
        net.createtraincontrol.lcd.client.TrainLcdClient.register(modEventBus);
        net.createtraincontrol.announce.client.TrainDetectorRenderer.register(modEventBus);
        net.createtraincontrol.announce.BroadcastRules.opener = net.createtraincontrol.announce.client.BroadcastScreen::open;
        net.createtraincontrol.announce.PlatformSpeakerBlock.opener = net.createtraincontrol.announce.client.SpeakerScreen::open;
        net.createtraincontrol.train.dispatch.DispatchPlanPayload.receiver = net.createtraincontrol.train.dispatch.client.DispatchPlanScreen::accept;
        if (Boolean.getBoolean("createtraincontrol.lcdCheck")) {
            NeoForge.EVENT_BUS.addListener(LcdClientCheck::tick);
        }
        if (System.getProperty("createtraincontrol.koyaShots") != null) {
            NeoForge.EVENT_BUS.addListener(KoyaShots::tick);
        }
        if (Boolean.getBoolean("createtraincontrol.stationNamesCheck")) {
            NeoForge.EVENT_BUS.addListener(net.createtraincontrol.lcd.client.StationNamesClientCheck::tick);
        }
        if (Boolean.getBoolean("createtraincontrol.regenCheck")) {
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) ->
                TrainRegenerationCheck.tick(event.getServer().overworld()));
        }
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> {
            event.registerBlockEntityRenderer(CTBlocks.TRAIN_MONITOR_ENTITY.get(), TrainMonitorRenderer::new);
            event.registerBlockEntityRenderer(CTBlocks.SPEED_LIMIT_SIGN_ENTITY.get(), SpeedLimitSignRenderer::new);
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
            net.createtraincontrol.train.TrainTraction.clearClient());
        if (Boolean.getBoolean("createtraincontrol.soundCheck")) {
            NeoForge.EVENT_BUS.addListener(net.createtraincontrol.client.sound.SoundClientCheck::tick);
        }
        NeoForge.EVENT_BUS.addListener(net.createtraincontrol.client.sound.VvvfAudio::tick);
        net.createtraincontrol.announce.audio.ClientAudio.register();
        NeoForge.EVENT_BUS.addListener(net.createtraincontrol.client.sound.ExteriorRunningSound::tick);
        NeoForge.EVENT_BUS.addListener(net.createtraincontrol.client.sound.RailSounds::frame);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
            net.createtraincontrol.client.sound.VvvfAudio.disconnect());
        modEventBus.addListener((net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) ->
            event.registerReloadListener(new net.createtraincontrol.client.sound.VvvfProfiles()));
        modEventBus.addListener(CreateTrainControlClient::wrapModels);
        modEventBus.addListener((net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Block event) ->
            event.register(com.simibubi.create.content.decoration.copycat.CopycatBlock.wrappedColor(), underfloor()));
        if (Boolean.getBoolean("createtraincontrol.maintenanceCheck")) {
            NeoForge.EVENT_BUS.addListener(MaintenanceClientCheck::tick);
            NeoForge.EVENT_BUS.addListener(MaintenanceClientCheck::key);
            modEventBus.addListener((net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent event) -> event.register(MaintenanceClientCheck.COLLISION));
        }
        if (Boolean.getBoolean("createtraincontrol.clientCheck")) {
            NeoForge.EVENT_BUS.addListener(RailwayClientCheck::tick);
            NeoForge.EVENT_BUS.addListener(RailwayClientCheck::key);
        }
        modEventBus.addListener((net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) ->
            event.enqueueWork(() -> net.createmod.ponder.foundation.PonderIndex.addPlugin(new net.createtraincontrol.ponder.RailwayPonderPlugin())));
    }

    private static Block[] underfloor() {
        return new Block[] {CTBlocks.UNDERFLOOR_DIESEL.get(), CTBlocks.UNDERFLOOR_GTO.get(), CTBlocks.UNDERFLOOR_IGBT.get(), CTBlocks.UNDERFLOOR_SIC.get(),
            CTBlocks.UNDERFLOOR_RESISTOR.get(), CTBlocks.UNDERFLOOR_COMPRESSOR.get(), CTBlocks.UNDERFLOOR_TANK.get(), CTBlocks.UNDERFLOOR_BATTERY.get(),
            CTBlocks.UNDERFLOOR_MOTOR.get(), CTBlocks.UNDERFLOOR_ATS.get()};
    }

    /** Underfloor equipment takes the look of copycat-style casings fitted to it. */
    private static void wrapModels(ModelEvent.ModifyBakingResult event) {
        for (Block block : underfloor()) {
            for (var state : block.getStateDefinition().getPossibleStates()) {
                event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state), (location, model) -> new UnderfloorModel(model));
            }
        }
    }
}
