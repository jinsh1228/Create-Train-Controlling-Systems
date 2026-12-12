package net.createtraincontrol.train.dispatch;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

final class RailServiceData extends SavedData {
    private static final Factory<RailServiceData> FACTORY = new Factory<>(RailServiceData::new, RailServiceData::load);
    record Request(String pattern, UUID station, UUID player, boolean operator) { }
    record Template(UUID station, CompoundTag schedule) { }

    String configuration = "";
    final Map<String, Template> templates = new HashMap<>();
    final Map<UUID, String> assignments = new HashMap<>();
    final Map<UUID, Request> requests = new HashMap<>();

    static RailServiceData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "cfs_rail_services");
    }

    private static RailServiceData load(CompoundTag root, HolderLookup.Provider lookup) {
        var data = new RailServiceData();
        data.configuration = new String(root.getByteArray("Configuration"), StandardCharsets.UTF_8);
        for (Tag tag : root.getList("Templates", Tag.TAG_COMPOUND)) {
            if (tag instanceof CompoundTag entry && entry.hasUUID("Station")) {
                data.templates.put(entry.getString("Pattern"), new Template(entry.getUUID("Station"), entry.getCompound("Schedule")));
            }
        }
        for (Tag tag : root.getList("Assignments", Tag.TAG_COMPOUND)) {
            if (tag instanceof CompoundTag entry && entry.hasUUID("Train")) {
                data.assignments.put(entry.getUUID("Train"), entry.getString("Pattern"));
            }
        }
        for (Tag tag : root.getList("Requests", Tag.TAG_COMPOUND)) {
            if (tag instanceof CompoundTag entry && entry.hasUUID("Train") && entry.hasUUID("Station") && entry.hasUUID("Player")) {
                data.requests.put(entry.getUUID("Train"), new Request(entry.getString("Pattern"), entry.getUUID("Station"),
                    entry.getUUID("Player"), entry.getBoolean("Operator")));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        root.putByteArray("Configuration", configuration.getBytes(StandardCharsets.UTF_8));
        var savedTemplates = new ListTag();
        templates.forEach((pattern, template) -> {
            var entry = new CompoundTag();
            entry.putString("Pattern", pattern);
            entry.putUUID("Station", template.station());
            entry.put("Schedule", template.schedule());
            savedTemplates.add(entry);
        });
        root.put("Templates", savedTemplates);
        var savedAssignments = new ListTag();
        assignments.forEach((train, pattern) -> {
            var entry = new CompoundTag();
            entry.putUUID("Train", train);
            entry.putString("Pattern", pattern);
            savedAssignments.add(entry);
        });
        root.put("Assignments", savedAssignments);
        var savedRequests = new ListTag();
        requests.forEach((train, request) -> {
            var entry = new CompoundTag();
            entry.putUUID("Train", train);
            entry.putString("Pattern", request.pattern());
            entry.putUUID("Station", request.station());
            entry.putUUID("Player", request.player());
            entry.putBoolean("Operator", request.operator());
            savedRequests.add(entry);
        });
        root.put("Requests", savedRequests);
        return root;
    }
}
