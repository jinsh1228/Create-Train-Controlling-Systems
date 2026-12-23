package net.createtraincontrol.lcd.design;

import net.createtraincontrol.screen.ScreenDocument;

import com.mojang.logging.LogUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.createtraincontrol.screen.DisplayContent;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class DesignLibrary extends SavedData {
    public static final String NAMESPACE = "cfs_lcd_server";
    public static final int MAX_DESIGNS = 128;
    public static final int MAX_OWNER_DESIGNS = 16;
    public static final int MAX_OWNER_BYTES = 16 * 1024 * 1024;
    public static final int MAX_TOTAL_BYTES = 64 * 1024 * 1024;
    private final Map<String, Design> designs = new LinkedHashMap<>();

    public record Design(String id, UUID owner, String ownerName, String source, ScreenDocument document) {}

    public static DesignLibrary get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(DesignLibrary::new, DesignLibrary::load), "create_frontier_science_lcd_designs");
    }

    public static boolean isServerId(String id) {
        return id.startsWith(NAMESPACE + ":");
    }

    public static String id(UUID owner, String source) {
        String canonical;
        try {
            canonical = new DisplayContent(source, "{}").screen();
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.invalid_source");
        }
        if (!canonical.equals(source) || isServerId(canonical)) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.invalid_source");
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, owner.toString().replace("-", "") + "/"
                + ScreenDocument.hash(canonical.getBytes(StandardCharsets.UTF_8)).substring(0, 32)).toString();
    }

    public List<Design> list() { return List.copyOf(designs.values()); }
    public Design find(String id) { return designs.get(id); }

    public String checkUpload(UUID player, String source, String target, String expected, int size, boolean operator) {
        String ownId = id(player, source);
        String resolved = target.isEmpty() ? ownId : target;
        Design previous = designs.get(resolved);
        if (previous == null) {
            if (!resolved.equals(ownId) || !expected.isEmpty()) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.conflict");
        } else {
            if (!previous.owner().equals(player) && !operator) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.permission");
            if (!previous.source().equals(source) || !previous.document().hash().equals(expected)) {
                throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.conflict");
            }
        }
        if (size <= 0 || size > ScreenDocument.MAX_BYTES) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.size");
        UUID owner = previous == null ? player : previous.owner();
        long ownerCount = designs.values().stream().filter(design -> design.owner().equals(owner)).count();
        long total = designs.values().stream().mapToLong(design -> design.document().size()).sum();
        long ownerBytes = designs.values().stream().filter(design -> design.owner().equals(owner))
                .mapToLong(design -> design.document().size()).sum();
        int oldSize = previous == null ? 0 : previous.document().size();
        if ((previous == null && (designs.size() >= MAX_DESIGNS || ownerCount >= MAX_OWNER_DESIGNS))
                || total - oldSize + size > MAX_TOTAL_BYTES || ownerBytes - oldSize + size > MAX_OWNER_BYTES) {
            throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.quota");
        }
        return resolved;
    }

    public Design publish(UUID player, String playerName, String source, String target, String expected,
                          ScreenDocument document, boolean operator) {
        String resolved = checkUpload(player, source, target, expected, document.size(), operator);
        Design previous = designs.get(resolved);
        var design = new Design(resolved, previous == null ? player : previous.owner(),
                previous == null ? playerName : previous.ownerName(), source, document);
        designs.put(resolved, design);
        setDirty();
        return design;
    }

    public void delete(UUID player, String id, String expected, boolean operator) {
        Design previous = designs.get(id);
        if (previous == null || !previous.document().hash().equals(expected)) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.conflict");
        if (!previous.owner().equals(player) && !operator) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.permission");
        designs.remove(id);
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var entries = new ListTag();
        for (Design design : designs.values()) {
            var entry = new CompoundTag();
            entry.putUUID("Owner", design.owner());
            entry.putString("OwnerName", design.ownerName());
            entry.putString("Source", design.source());
            entry.putByteArray("Html", design.document().bytes());
            entries.add(entry);
        }
        tag.put("Designs", entries);
        return tag;
    }

    public static DesignLibrary load(CompoundTag tag, HolderLookup.Provider registries) {
        var library = new DesignLibrary();
        var entries = tag.getList("Designs", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            try {
                var entry = entries.getCompound(i);
                library.publish(entry.getUUID("Owner"), entry.getString("OwnerName"), entry.getString("Source"), "", "",
                        new ScreenDocument(entry.getByteArray("Html")), false);
            } catch (IllegalArgumentException exception) {
                LogUtils.getLogger().warn("Ignoring invalid saved CTCS LCD design: {}", exception.getMessage());
            }
        }
        library.setDirty(false);
        return library;
    }
}
