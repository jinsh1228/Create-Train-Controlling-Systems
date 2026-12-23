package net.createtraincontrol.lcd;

import net.createtraincontrol.screen.DisplayContent;

import java.util.stream.Stream;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.lcd.design.DesignLibrary;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * /crtlcd screen &lt;id&gt; shows a bundled, resource pack or uploaded screen on the selected display of the LCD the
 * player looks at; any player who may build there can use it. /crtlcd data and panel_data write a display's JSON
 * and need operator permission.
 */
public final class LcdCommands {
    private LcdCommands() {}

    private static SimpleCommandExceptionType error(String key) {
        return new SimpleCommandExceptionType(Component.translatable("create_real_trains.lcd." + key));
    }

    public static void register(RegisterCommandsEvent event) {
        var command = event.getDispatcher().register(Commands.literal("crtlcd")
                .then(Commands.literal("screen").then(Commands.argument("id", ResourceLocationArgument.id())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(Stream.concat(
                                ScreenCatalog.ENTRIES.stream().map(ScreenCatalog.Entry::id),
                                DesignLibrary.get(context.getSource().getServer()).list().stream().map(DesignLibrary.Design::id)), builder))
                        .executes(context -> {
                            var player = context.getSource().getPlayerOrException();
                            var level = context.getSource().getLevel();
                            if (!(player.pick(player.blockInteractionRange(), 0, false) instanceof BlockHitResult hit)
                                    || !(level.getBlockEntity(hit.getBlockPos()) instanceof LcdBlockEntity lcd)) throw error("not_lcd").create();
                            if (!player.mayBuild() || player.isSpectator() || !level.mayInteract(player, hit.getBlockPos())) throw error("layout_permission").create();
                            if (lcd.selected() < 0) throw error("no_display").create();
                            try {
                                lcd.setScreen(ResourceLocationArgument.getId(context, "id").toString());
                            } catch (IllegalArgumentException exception) {
                                throw new SimpleCommandExceptionType(Component.literal(exception.getMessage())).create();
                            }
                            context.getSource().sendSuccess(() -> Component.translatable("create_real_trains.lcd.screen_updated"), false);
                            return 1;
                        })))
                .then(Commands.literal("data").requires(source -> source.hasPermission(2)).then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .then(Commands.argument("json", StringArgumentType.greedyString()).executes(context -> {
                            var lcd = lcd(context);
                            if (lcd.panels().isEmpty()) throw error("no_display").create();
                            try {
                                lcd.setContent(new DisplayContent(lcd.content().screen(), StringArgumentType.getString(context, "json")));
                            } catch (IllegalArgumentException exception) {
                                throw new SimpleCommandExceptionType(Component.literal(exception.getMessage())).create();
                            }
                            context.getSource().sendSuccess(() -> Component.translatable("create_real_trains.lcd.data_updated"), false);
                            return 1;
                        }))))
                .then(Commands.literal("panel_data").requires(source -> source.hasPermission(2)).then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .then(Commands.argument("index", IntegerArgumentType.integer(1, DisplayPanel.MAX_PANELS))
                                .then(Commands.argument("json", StringArgumentType.greedyString()).executes(context -> {
                                    var lcd = lcd(context);
                                    int index = IntegerArgumentType.getInteger(context, "index") - 1;
                                    if (index >= lcd.panels().size()) throw error("no_display").create();
                                    try {
                                        var panels = new java.util.ArrayList<>(lcd.panels());
                                        var panel = panels.get(index);
                                        panels.set(index, panel.withContent(new DisplayContent(panel.content().screen(),
                                                StringArgumentType.getString(context, "json"))));
                                        lcd.setPanels(panels);
                                    } catch (IllegalArgumentException exception) {
                                        throw new SimpleCommandExceptionType(Component.literal(exception.getMessage())).create();
                                    }
                                    context.getSource().sendSuccess(() -> Component.translatable("create_real_trains.lcd.data_updated"), false);
                                    return 1;
                                }))))));
        net.createtraincontrol.registry.LegacyIds.command(event.getDispatcher(), command, "cfslcd");
    }

    private static LcdBlockEntity lcd(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        if (context.getSource().getLevel().getBlockEntity(BlockPosArgument.getLoadedBlockPos(context, "pos")) instanceof LcdBlockEntity lcd) return lcd;
        throw error("not_lcd").create();
    }
}
