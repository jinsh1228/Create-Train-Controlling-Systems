package net.createtraincontrol.lcd.client;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;

import net.createtraincontrol.lcd.compat.RailwaysNavigator;
import net.createtraincontrol.lcd.design.DesignLibrary;
import net.createtraincontrol.compat.Mods;
import net.createtraincontrol.screen.ClockSnapshot;
import net.createtraincontrol.screen.client.DevScreens;
import net.createtraincontrol.screen.client.ScreenClient;
import net.createtraincontrol.lcd.client.web.ServerScreens;
import net.createtraincontrol.lcd.network.DesignPayloads;
import net.createtraincontrol.lcd.network.StationPayloads;
import net.createtraincontrol.lcd.network.SignCatalog;
import net.createtraincontrol.lcd.network.TrainDataPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client wiring of the train LCD; called once from CreateTrainControlClient. */
public final class TrainLcdClient {
    public static final ServerScreens DESIGNS = new ServerScreens(PacketDistributor::sendToServer);

    private TrainLcdClient() {}

    /** Navigator's clock, or the time of day in the world: a departure board without Navigator lists its trains by that. */
    private static ClockSnapshot clock() {
        var level = Minecraft.getInstance().level;
        return Mods.NAVIGATOR || level == null ? RailwaysNavigator.clock() : ClockSnapshot.world(level.getDayTime());
    }

    public static void register(IEventBus bus) {
        ScreenClient.remotePages = new ScreenClient.RemotePages() {
            @Override
            public boolean owns(String screen) {
                return DesignLibrary.isServerId(screen);
            }

            @Override
            public DevScreens.Page get(String screen) {
                return DESIGNS.get(screen);
            }

            @Override
            public String error(String screen) {
                return DESIGNS.error(screen);
            }
        };
        ScreenClient.clock = TrainLcdClient::clock;
        net.createtraincontrol.lcd.network.SetLayoutResultPayload.receiver = LcdScreen::receive;
        SignCatalog.receiver = StationSignPickerScreen::receive;
        StationPayloads.catalogReceiver = StationDataClient::receiveCatalog;
        if (Boolean.getBoolean("createtraincontrol.lcdUiCheck")) {
            NeoForge.EVENT_BUS.addListener(LcdDesignerClientCheck::server);
            NeoForge.EVENT_BUS.addListener(LcdDesignerClientCheck::tick);
            NeoForge.EVENT_BUS.addListener(LcdDesignerClientCheck::key);
        }
        TrainDataPayload.receiver = TrainDataClient::receive;
        StationPayloads.boardReceiver = StationDataClient::receiveBoard;
        StationPayloads.namesReceiver = StationNameFields::receive;
        DesignPayloads.catalogReceiver = DESIGNS::catalog;
        DesignPayloads.ackReceiver = DESIGNS::ack;
        DesignPayloads.dataReceiver = DESIGNS::data;
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(CTBlocks.TRAIN_LCD_ENTITY.get(), LcdRenderer::new));
        bus.addListener(
                (ModelEvent.ModifyBakingResult event) ->
                        event.getModels()
                                .replaceAll(
                                        (id, model) ->
                                                id.id().equals(CreateTrainControl.location("station_sign"))
                                                        || id.id().equals(CreateTrainControl.location("train_lcd"))
                                                                || id.id()
                                                                        .equals(
                                                                                CreateTrainControl.location("train_lcd_base"))
                                                        ? new LcdModel(model)
                                                        : model));
        bus.addListener((RegisterColorHandlersEvent.Block event) -> event.register((state, level, pos, tint) -> {
            if (level != null && pos != null && level.getBlockEntity(pos) instanceof CopycatBlockEntity lcd) {
                return Minecraft.getInstance().getBlockColors().getColor(lcd.getMaterial(), level, pos, tint);
            }
            return -1;
        }, CTBlocks.TRAIN_LCD.get(), CTBlocks.TRAIN_LCD_BASE.get(), CTBlocks.STATION_SIGN.get()));
        bus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener(
                (ResourceManagerReloadListener) manager -> {
                    StationDataClient.clear();
                    LedGlyphs.clear();
                    DESIGNS.reload();
                }));
        NeoForge.EVENT_BUS.addListener(
                (ClientTickEvent.Post event) -> {
                    TrainDataClient.tick();
                    StationDataClient.tick();
                    DESIGNS.tick();
                });
        NeoForge.EVENT_BUS.addListener(
                (ClientPlayerNetworkEvent.LoggingOut event) -> {
                    TrainDataClient.clear();
                    StationDataClient.clear();
                    LedGlyphs.clear();
                    DESIGNS.clear();
                });
        NeoForge.EVENT_BUS.addListener(LcdClientCommands::register);
        NeoForge.EVENT_BUS.addListener(TrainLcdClient::openScreen);
    }

    private static void openScreen(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide()
                || event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || event.getEntity().isShiftKeyDown()
                || !event.getItemStack().isEmpty()
                || !event.getEntity().mayBuild()
                || event.getEntity().isSpectator()) {
            return;
        }
        if (event.getLevel().getBlockEntity(event.getPos()) instanceof net.createtraincontrol.lcd.block.LcdBlockEntity lcd) {
            Minecraft.getInstance().setScreen(new LcdScreen(lcd));
            event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }
}
