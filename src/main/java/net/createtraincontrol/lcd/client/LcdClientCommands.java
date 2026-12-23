package net.createtraincontrol.lcd.client;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import com.mojang.logging.LogUtils;
import net.createtraincontrol.lcd.design.DesignLibrary;
import net.createtraincontrol.lcd.design.DesignPackage;
import net.createtraincontrol.screen.ScreenDocument;
import net.createtraincontrol.lcd.network.DesignPayloads;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

/**
 * /crtlcdscreens: share screens with the server without a screen of its own. "upload" opens the operating system's
 * file picker, "upload folder" its folder picker; "list" and "delete" manage what is registered.
 */
public final class LcdClientCommands {
    private static boolean choosing;

    private LcdClientCommands() { }

    private static MutableComponent text(String key, Object... arguments) {
        return Component.translatable("create_real_trains.lcd.designs." + key, arguments);
    }

    private static void say(Component message) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(message, false);
        }
    }

    public static void register(RegisterClientCommandsEvent event) {
        var command = event.getDispatcher().register(Commands.literal("crtlcdscreens")
            .then(Commands.literal("upload").executes(context -> choose(false))
                .then(Commands.literal("folder").executes(context -> choose(true))))
            .then(Commands.literal("list").executes(context -> {
                var designs = TrainLcdClient.DESIGNS.list();
                if (designs.isEmpty()) {
                    say(text("empty"));
                }
                for (var design : designs) {
                    say(use(design.id()).append(Component.literal("  " + design.source() + "  " + design.ownerName()).withStyle(ChatFormatting.GRAY)));
                }
                return designs.size();
            }))
            .then(Commands.literal("delete").then(Commands.argument("id", ResourceLocationArgument.id())
                .suggests((context, builder) -> SharedSuggestionProvider.suggest(TrainLcdClient.DESIGNS.list().stream().map(DesignPayloads.Info::id), builder))
                .executes(context -> {
                    var info = TrainLcdClient.DESIGNS.info(context.getArgument("id", net.minecraft.resources.ResourceLocation.class).toString());
                    if (info == null || TrainLcdClient.DESIGNS.busy()) {
                        say(text(info == null ? "empty" : "busy"));
                        return 0;
                    }
                    TrainLcdClient.DESIGNS.delete(info, result -> say(result.error().isEmpty() ? text("deleted") : Component.translatable(result.error())));
                    return 1;
                }))));
        net.createtraincontrol.registry.LegacyIds.command(event.getDispatcher(), command, "cfslcdscreens");
    }

    /** The ID as a link that fills in the command which shows that screen on the LCD being looked at. */
    private static MutableComponent use(String id) {
        return Component.literal(id).withStyle(style -> style.withColor(ChatFormatting.AQUA)
            .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/crtlcd screen " + id)));
    }

    /** Opens the OS file or folder picker off the render thread. */
    private static int choose(boolean directory) {
        if (choosing || TrainLcdClient.DESIGNS.busy()) {
            say(text("busy"));
            return 0;
        }
        choosing = true;
        CompletableFuture.supplyAsync(() -> {
            String title = text(directory ? "folder" : "file").getString();
            // tinyfd rejects a null default path; start in the home folder.
            String start = System.getProperty("user.home") + java.io.File.separator;
            if (directory) {
                return TinyFileDialogs.tinyfd_selectFolderDialog(title, start);
            }
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(3);
                filters.put(stack.UTF8("*.html")).put(stack.UTF8("*.htm")).put(stack.UTF8("*.zip")).flip();
                return TinyFileDialogs.tinyfd_openFileDialog(title, start, filters, "HTML / ZIP", false);
            }
        }).whenComplete((path, error) -> Minecraft.getInstance().execute(() -> {
            choosing = false;
            if (error != null) {
                LogUtils.getLogger().warn("Cannot open file picker", error);
            }
            if (path != null && Minecraft.getInstance().player != null) {
                upload(Path.of(path));
            }
        }));
        return 1;
    }

    private static void upload(Path path) {
        try {
            var document = new ScreenDocument(DesignPackage.bundle(path));
            String source = DesignPackage.source(path);
            String id = DesignLibrary.id(Minecraft.getInstance().player.getUUID(), source);
            var previous = TrainLcdClient.DESIGNS.info(id);
            TrainLcdClient.DESIGNS.upload(source, id, previous == null ? "" : previous.hash(), document, result ->
                say(result.error().isEmpty() ? text("uploaded", use(result.id())) : Component.translatable(result.error())));
        } catch (DesignPackage.Problem problem) {
            say(Component.translatable(problem.getMessage(), problem.detail));
        } catch (IllegalArgumentException exception) {
            say(Component.translatable(exception.getMessage()));
        } catch (IOException exception) {
            LogUtils.getLogger().warn("Cannot read LCD package {}", path, exception);
            say(text("package_read", String.valueOf(path.getFileName())));
        }
    }
}
