package net.createtraincontrol.screen.client;

import java.util.function.Supplier;

import net.createtraincontrol.screen.ClockSnapshot;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The HTML screens drawn by the native renderer: the display lists of boards, and the screens of
 * add-ons. Add-ons may supply screens kept on the server ({@link #remotePages}) and the clock the screens show ({@link #clock}).
 */
public final class ScreenClient {
    /** Screens an add-on keeps elsewhere than in resources, such as designs uploaded to the server. */
    public interface RemotePages {
        boolean owns(String screen);

        /** The page, or null while it is not available. */
        DevScreens.Page get(String screen);

        /** Why the page is not available, or a revision that changes when it may have become available. */
        String error(String screen);
    }

    public static final RemotePages NO_REMOTE_PAGES = new RemotePages() {
        @Override
        public boolean owns(String screen) {
            return false;
        }

        @Override
        public DevScreens.Page get(String screen) {
            return null;
        }

        @Override
        public String error(String screen) {
            return "";
        }
    };

    /** Set once by an add-on during client setup. */
    public static volatile RemotePages remotePages = NO_REMOTE_PAGES;
    /** The time the screens show while in a world; null for the computer's clock. Set once by an add-on during client setup. */
    public static volatile Supplier<ClockSnapshot> clock = () -> null;
    public static final ScreenCache SCREENS = new ScreenCache();

    private ScreenClient() { }

    public static void register(IEventBus bus) {
        bus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener(
            (ResourceManagerReloadListener) manager -> SCREENS.clear()));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> SCREENS.tick());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> SCREENS.clear());
    }
}
