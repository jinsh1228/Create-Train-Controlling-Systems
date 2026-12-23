package net.createtraincontrol.displayboard.client;

import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.computer.client.ComputerFrontRenderer;
import net.createtraincontrol.computer.client.RackSounds;
import net.createtraincontrol.displayboard.BoardMedia;
import net.createtraincontrol.displayboard.ComputerApp;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.displayboard.MediaUrlPayload;
import net.createtraincontrol.item.client.InfoLinkToolClient;
import net.createtraincontrol.registry.CTBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client side of the control computers and display boards: renderers, fan sounds, clipboard paste and picture caches. */
public final class BoardClient {
    private BoardClient() { }

    public static void register(IEventBus modEventBus) {
        DisplayBoardBlockEntity.pasteHandler = BoardClient::pasteMediaUrl;
        ControlComputerEntity.fanSounds = RackSounds::tick;
        DesktopAppClient.register();
        InfoLinkToolClient.register();
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> {
            event.registerBlockEntityRenderer(CTBlocks.DISPLAY_BOARD_ENTITY.get(), BoardRenderer::new);
            event.registerBlockEntityRenderer(CTBlocks.CONTROL_COMPUTER_ENTITY.get(), ComputerFrontRenderer::new);
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            BoardImages.sweep();
            if (BoardMedia.available()) {
                net.createtraincontrol.compat.media.client.BoardVideo.sweep();
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            BoardImages.clear();
            if (BoardMedia.available()) {
                net.createtraincontrol.compat.media.client.BoardVideo.clear();
            }
        });
    }

    private static void pasteMediaUrl(DisplayBoardBlockEntity board, BlockPos panel) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        String url = minecraft.keyboardHandler.getClipboard().strip();
        if (url.isEmpty()) {
            minecraft.player.displayClientMessage(ComputerApp.label("clipboard_empty"), true);
        } else if (!BoardMedia.validAddress(url)) {
            minecraft.player.displayClientMessage(ComputerApp.label("clipboard_invalid", DisplayBoardBlockEntity.MAX_URL), true);
        } else {
            PacketDistributor.sendToServer(new MediaUrlPayload(panel, board.activeMedia(), url));
        }
    }
}
