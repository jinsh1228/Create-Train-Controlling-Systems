package net.createtraincontrol;

import net.createtraincontrol.compat.Mods;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTCreativeTab;
import net.createtraincontrol.registry.CTDevices;
import net.createtraincontrol.registry.CTDisplays;
import net.createtraincontrol.registry.CTItems;
import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.registry.CTWires;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Create: Real Trains. Train traction, underfloor equipment, cabs, train LCDs, rail dispatch and railway power,
 * taken over from Create: Frontier Science. It needs Create and Create: Electro Energetics; what works with other mods is behind
 * the flags of {@link Mods}. Rail dispatch runs on this mod's control computers with Railways Navigator's lines.
 */
@Mod(CreateTrainControl.MOD_ID)
public class CreateTrainControl {
    public static final String MOD_ID = "create_real_trains";
    public static final String LEGACY_CONFIG = "create_frontier_science";

    public CreateTrainControl(IEventBus modEventBus, ModContainer container) {
        // These files kept CFS's names when the railway moved here, so worlds and clients keep their settings.
        container.registerConfig(ModConfig.Type.SERVER, net.createtraincontrol.train.TractionConfig.SPEC, LEGACY_CONFIG + "-server.toml");
        container.registerConfig(ModConfig.Type.CLIENT, net.createtraincontrol.train.sound.TrainSoundConfig.SPEC, LEGACY_CONFIG + "-client.toml");
        container.registerConfig(ModConfig.Type.CLIENT, net.createtraincontrol.train.MasconClientConfig.SPEC, LEGACY_CONFIG + "-mascon.toml");
        if (System.getProperty("createtraincontrol.koyaWorld") != null) {
            NeoForge.EVENT_BUS.addListener(net.createtraincontrol.dev.KoyaTestWorld::tick);
        }
        CTBlocks.register(modEventBus);
        CTItems.register(modEventBus);
        net.createtraincontrol.registry.LegacyIds.components(modEventBus);
        modEventBus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, net.createtraincontrol.registry.LegacyIds::renamed);
        CTWires.register(modEventBus);
        NeoForge.EVENT_BUS.addListener(net.createtraincontrol.train.ElectricalContact::finishSimulation);
        NeoForge.EVENT_BUS.register(net.createtraincontrol.item.HighCapacitySpoolItem.class);
        CTDevices.register(modEventBus);
        net.createtraincontrol.registry.CTAnnounce.register(modEventBus);
        net.createtraincontrol.announce.audio.Tts.register(container);
        net.createtraincontrol.announce.audio.ServerAudio.register(modEventBus);
        modEventBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
            net.createtraincontrol.announce.audio.AudioPackets.registerPayloads(event.registrar("2")));
        modEventBus.addListener(net.createtraincontrol.announce.BroadcastRules::register);
        modEventBus.addListener(net.createtraincontrol.announce.PlatformSpeakerBlock::register);
        NeoForge.EVENT_BUS.addListener(net.createtraincontrol.announce.TrainSignals::onServerTick);
        NeoForge.EVENT_BUS.addListener(net.createtraincontrol.announce.TrainBroadcasts::onServerTick);
        NeoForge.EVENT_BUS.addListener(net.createtraincontrol.announce.TrainBroadcasts::started);
        CTDisplays.register(modEventBus);
        CTCreativeTab.register(modEventBus);
        CTTrains.register(modEventBus);
        net.createtraincontrol.lcd.TrainLcd.register(modEventBus);
        net.createtraincontrol.computer.ComputerSounds.register(modEventBus);
        modEventBus.addListener(net.createtraincontrol.computer.RackCoolingPorts::registerCapabilities);
        modEventBus.addListener(net.createtraincontrol.displayboard.MediaUrlPayload::register);
        if (Mods.NAVIGATOR) {
            NeoForge.EVENT_BUS.addListener(net.createtraincontrol.train.dispatch.RailServiceCommands::register);
            NeoForge.EVENT_BUS.addListener(net.createtraincontrol.train.dispatch.LineDispatch::tick);
            NeoForge.EVENT_BUS.addListener(net.createtraincontrol.train.dispatch.LineDispatch::started);
            NeoForge.EVENT_BUS.addListener(net.createtraincontrol.train.dispatch.LineDispatch::stopped);
            net.createtraincontrol.train.dispatch.RailDispatch.register(modEventBus);
        }
    }

    public static ResourceLocation location(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
