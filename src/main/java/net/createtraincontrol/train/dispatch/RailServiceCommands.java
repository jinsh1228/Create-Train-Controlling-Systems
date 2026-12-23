package net.createtraincontrol.train.dispatch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Comparator;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.track.ITrackBlock;
import de.mrjulsen.crn.api.core.RailwayBackendApi;
import de.mrjulsen.crn.api.core.snapshot.CategorySnapshot;
import de.mrjulsen.crn.api.core.snapshot.LineSnapshot;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class RailServiceCommands {
    private RailServiceCommands() { }

    public static void register(RegisterCommandsEvent event) {
        var command = event.getDispatcher().register(Commands.literal("crtdispatch").requires(source -> source.hasPermission(2))
            .then(Commands.literal("validate").executes(context -> config(context, false)))
            .then(Commands.literal("reload").executes(context -> config(context, true)))
            .then(Commands.literal("anchor").executes(context -> {
                var source = context.getSource();
                var player = source.getPlayerOrException();
                if (!(player.pick(player.blockInteractionRange(), 0, false) instanceof BlockHitResult hit)
                        || hit.getType() != HitResult.Type.BLOCK
                        || !(source.getLevel().getBlockState(hit.getBlockPos()).getBlock() instanceof ITrackBlock)) {
                    return fail(source, "anchor_missing");
                }
                var pos = hit.getBlockPos();
                source.sendSuccess(() -> Component.literal("[%d,%d,%d,\"%s\"]".formatted(pos.getX(), pos.getY(), pos.getZ(),
                    player.getDirection().getName())), false);
                return 1;
            }))
            .then(Commands.literal("status").executes(context -> {
                context.getSource().sendSuccess(() -> DispatchPanel.label("config_resolved", RailServices.resolvedSections()), false);
                return 1;
            }))
            .then(Commands.literal("groups").executes(context -> {
                var source = context.getSource();
                RailwayBackendApi.getAllLines().stream().filter(line -> line.line().isKnown())
                    .sorted(Comparator.comparing(LineSnapshot::name)).limit(128).forEach(line ->
                        source.sendSuccess(() -> Component.literal("Train Line  " + line.name() + "  " + line.id()), false));
                RailwayBackendApi.getAllCategories().stream().filter(category -> category.category().isKnown())
                    .sorted(Comparator.comparing(CategorySnapshot::name)).limit(128).forEach(category ->
                        source.sendSuccess(() -> Component.literal("Train Category  " + category.name() + "  " + category.id()), false));
                return 1;
            }))
            .then(Commands.literal("stations").executes(context -> {
                Create.RAILWAYS.trackNetworks.values().stream().flatMap(graph -> graph.getPoints(EdgePointType.STATION).stream())
                    .sorted(Comparator.comparing(station -> station.name)).limit(128).forEach(station ->
                        context.getSource().sendSuccess(() -> Component.literal(station.name + "  " + station.id), false));
                return 1;
            }))
            .then(Commands.literal("trains").executes(context -> {
                Create.RAILWAYS.trains.values().stream().sorted(Comparator.comparing(train -> train.name.getString())).limit(128).forEach(train ->
                    context.getSource().sendSuccess(() -> Component.literal(train.name.getString() + "  " + train.id), false));
                return 1;
            }))
            .then(Commands.literal("template").then(Commands.argument("pattern", StringArgumentType.word())
                .then(Commands.argument("train", UuidArgument.uuid()).executes(context -> {
                    var source = context.getSource();
                    if (!RailServices.capture(source.getServer(), StringArgumentType.getString(context, "pattern"), UuidArgument.getUuid(context, "train"))) {
                        return fail(source, "template_invalid");
                    }
                    source.sendSuccess(() -> DispatchPanel.label("template_saved"), false);
                    return 1;
                })))));
        net.createtraincontrol.registry.LegacyIds.command(event.getDispatcher(), command, "cfsdispatch");
    }

    private static int config(CommandContext<CommandSourceStack> context, boolean save) {
        var source = context.getSource();
        var server = source.getServer();
        Path path = server.getWorldPath(LevelResource.ROOT).resolve("serverconfig/cfs-rail-services.json");
        try (var file = Files.newInputStream(path)) {
            String json = new String(file.readNBytes(RailServiceConfig.MAX_BYTES + 1), StandardCharsets.UTF_8);
            var compiled = RailServiceConfig.read(json);
            compiled.validateDepartureOrders();
            var resolved = RailSectionGraph.resolve(compiled.sections().values());
            var incompatible = compiled.patterns().values().stream().filter(pattern -> pattern.calls().stream().anyMatch(call ->
                !call.sections().isEmpty() && !RailServices.connected(resolved, call.sections()))).toList();
            if (save) {
                var data = RailServiceData.get(server);
                data.configuration = json;
                data.setDirty();
            }
            source.sendSuccess(() -> DispatchPanel.label(save ? "config_reloaded" : "config_validated",
                compiled.routes().size(), resolved.size(), compiled.sections().size()), false);
            for (var section : compiled.sections().values()) {
                if (!resolved.containsKey(section.key())) {
                    source.sendSuccess(() -> DispatchPanel.label("config_unresolved", section.key()), false);
                }
            }
            for (var pattern : incompatible) {
                source.sendSuccess(() -> DispatchPanel.label("config_disconnected", pattern.key()), false);
            }
            var single = SingleTrackDispatch.resolve(compiled, resolved, RailServices.stationIndex());
            for (String key : compiled.singleTracks().keySet()) {
                if (!single.resolved().contains(key)) {
                    source.sendSuccess(() -> DispatchPanel.label("single_config_check", key), false);
                }
            }
            return 1;
        } catch (IOException | RuntimeException exception) {
            source.sendFailure(DispatchPanel.label("config_error", path.toString(), String.valueOf(exception.getMessage())));
            return 0;
        }
    }

    private static int fail(CommandSourceStack source, String key) {
        source.sendFailure(DispatchPanel.label(key));
        return 0;
    }
}
