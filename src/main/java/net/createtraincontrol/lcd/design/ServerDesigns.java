package net.createtraincontrol.lcd.design;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.createtraincontrol.lcd.network.DesignPayloads;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class ServerDesigns {
    private static final Map<UUID, Upload> UPLOADS = new HashMap<>();
    private static final Map<UUID, DesignPayloads.Fetch> DOWNLOADS = new HashMap<>();
    private static final Map<UUID, Long> MUTATIONS = new HashMap<>();

    private static final class Upload {
        final DesignPayloads.Begin begin;
        final DesignTransfer transfer;
        long touched = System.nanoTime();

        Upload(DesignPayloads.Begin begin) {
            this.begin = begin;
            transfer = new DesignTransfer(begin.size(), begin.hash());
        }
    }

    private ServerDesigns() {}

    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, catalog(player.getServer()));
    }

    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID player = event.getEntity().getUUID();
        UPLOADS.remove(player);
        DOWNLOADS.remove(player);
        MUTATIONS.remove(player);
    }

    private static DesignPayloads.Catalog catalog(MinecraftServer server) {
        return new DesignPayloads.Catalog(DesignLibrary.get(server).list().stream().map(DesignPayloads.Info::from).toList());
    }

    private static void changed(MinecraftServer server) {
        PacketDistributor.sendToAllPlayers(catalog(server));
    }

    private static void mayChange(ServerPlayer player) {
        if (player.isSpectator() || !player.mayBuild()) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.permission");
        long now = System.nanoTime();
        Long previous = MUTATIONS.get(player.getUUID());
        if (previous != null && now - previous < TimeUnit.SECONDS.toNanos(1)) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.busy");
        MUTATIONS.put(player.getUUID(), now);
    }

    private static void fail(ServerPlayer player, int request, IllegalArgumentException exception) {
        PacketDistributor.sendToPlayer(player, new DesignPayloads.Ack(request, -1, "", exception.getMessage()));
    }

    public static void begin(ServerPlayer player, DesignPayloads.Begin begin) {
        try {
            mayChange(player);
            if (UPLOADS.containsKey(player.getUUID()) || UPLOADS.size() >= 4) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.busy");
            DesignLibrary.get(player.getServer()).checkUpload(player.getUUID(), begin.source(), begin.target(), begin.expected(), begin.size(), player.hasPermissions(2));
            UPLOADS.put(player.getUUID(), new Upload(begin));
            PacketDistributor.sendToPlayer(player, new DesignPayloads.Ack(begin.request(), 0, "", ""));
        } catch (IllegalArgumentException exception) {
            fail(player, begin.request(), exception);
        }
    }

    public static void chunk(ServerPlayer player, DesignPayloads.Chunk chunk) {
        Upload upload = UPLOADS.get(player.getUUID());
        if (upload == null || upload.begin.request() != chunk.request()) return;
        try {
            if (player.isSpectator() || !player.mayBuild()) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.permission");
            upload.transfer.append(chunk.offset(), chunk.bytes());
            upload.touched = System.nanoTime();
            String id = "";
            if (upload.transfer.complete()) {
                var begin = upload.begin;
                var design = DesignLibrary.get(player.getServer()).publish(player.getUUID(), player.getGameProfile().getName(),
                        begin.source(), begin.target(), begin.expected(), upload.transfer.finish(), player.hasPermissions(2));
                id = design.id();
                UPLOADS.remove(player.getUUID());
                changed(player.getServer());
            }
            PacketDistributor.sendToPlayer(player, new DesignPayloads.Ack(chunk.request(), upload.transfer.offset(), id, ""));
        } catch (IllegalArgumentException exception) {
            UPLOADS.remove(player.getUUID());
            fail(player, chunk.request(), exception);
        }
    }

    public static void delete(ServerPlayer player, DesignPayloads.Delete delete) {
        try {
            mayChange(player);
            DesignLibrary.get(player.getServer()).delete(player.getUUID(), delete.id(), delete.expected(), player.hasPermissions(2));
            changed(player.getServer());
            PacketDistributor.sendToPlayer(player, new DesignPayloads.Ack(delete.request(), 0, delete.id(), ""));
        } catch (IllegalArgumentException exception) {
            fail(player, delete.request(), exception);
        }
    }

    public static void fetch(ServerPlayer player, DesignPayloads.Fetch fetch) {
        DOWNLOADS.put(player.getUUID(), fetch);
    }

    public static void tick(ServerTickEvent.Post event) {
        long now = System.nanoTime();
        UPLOADS.entrySet().removeIf(entry -> now - entry.getValue().touched > TimeUnit.SECONDS.toNanos(30));
        for (var request : DOWNLOADS.entrySet()) {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(request.getKey());
            if (player == null) continue;
            var fetch = request.getValue();
            var design = DesignLibrary.get(event.getServer()).find(fetch.id());
            if (design == null || !design.document().hash().equals(fetch.hash()) || fetch.offset() < 0 || fetch.offset() >= design.document().size()) {
                PacketDistributor.sendToPlayer(player, new DesignPayloads.Data(fetch.request(), fetch.id(), fetch.hash(), 0, -1, new byte[0]));
                continue;
            }
            PacketDistributor.sendToPlayer(player, new DesignPayloads.Data(fetch.request(), design.id(), design.document().hash(), design.document().size(),
                    fetch.offset(), design.document().chunk(fetch.offset())));
        }
        DOWNLOADS.clear();
    }

    public static void stopped(ServerStoppedEvent event) {
        UPLOADS.clear();
        DOWNLOADS.clear();
        MUTATIONS.clear();
    }
}
