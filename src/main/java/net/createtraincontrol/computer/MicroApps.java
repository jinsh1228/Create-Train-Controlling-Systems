package net.createtraincontrol.computer;

import java.util.ArrayList;
import java.util.List;

import net.createtraincontrol.displayboard.ComputerApp;
import net.minecraft.network.chat.Component;

/**
 * The apps a microcomputer can run: every app except those that need the control computer. A choice is saved as a key:
 * {@link #INFO} or the key of a desktop app.
 */
public final class MicroApps {
    /** The information display of the inputs registered with the info link tool. */
    public static final String INFO = "info";

    private MicroApps() { }

    /** The choices in the order a right-click on the microcomputer steps through them. */
    public static List<String> choices() {
        var choices = new ArrayList<String>();
        choices.add(INFO);
        for (var app : ComputerApp.values()) {
            if (app == ComputerApp.HOME) {
                continue;
            }
            if (standalone(app)) {
                choices.add(app.key());
            }
        }
        return choices;
    }

    /** Whether a desktop app runs on a microcomputer: the media apps, and added apps that say so. */
    public static boolean standalone(ComputerApp app) {
        if (app == null || app == ComputerApp.HOME) {
            return false;
        }
        var addon = DesktopApps.get(app);
        if (addon != null) {
            return addon.standalone();
        }
        return true;
    }

    /** The desktop app of a choice, or null for {@link #INFO} or an unknown key. */
    public static ComputerApp desktop(String key) {
        if (key == null || INFO.equals(key)) {
            return null;
        }
        var app = ComputerApp.byKey(key);
        return app == ComputerApp.HOME || !standalone(app) ? null : app;
    }

    /** Whether a saved choice still names an app a microcomputer runs. */
    public static boolean valid(String key) {
        return INFO.equals(key) || desktop(key) != null;
    }

    public static Component title(String key) {
        if (INFO.equals(key)) {
            return ComputerApp.label("info");
        }
        var desktop = desktop(key);
        if (desktop != null) {
            return desktop.title();
        }
        return ComputerApp.label("micro.no_app");
    }
}
