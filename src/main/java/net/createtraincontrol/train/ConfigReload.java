package net.createtraincontrol.train;

import java.io.IOException;
import java.nio.file.Files;
import net.createtraincontrol.CreateTrainControl;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.network.ConfigSync;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * NeoForge reloads a config file edited while the game runs; this applies what CTCS keeps from it. Mass settings measure
 * the running trains again, and the server config goes to the players, since NeoForge sends it only when they join.
 */
public final class ConfigReload {
    private ConfigReload() { }

    public static void reloading(ModConfigEvent.Reloading event) {
        ModConfig config = event.getConfig();
        if (config.getSpec() == net.createtraincontrol.announce.audio.Tts.spec()) {
            net.createtraincontrol.announce.audio.Tts.reloaded();
        }
        var server = ServerLifecycleHooks.getCurrentServer();
        if (config.getSpec() != TractionConfig.SPEC || server == null) {
            return;
        }
        byte[] contents;
        try {
            contents = Files.readAllBytes(config.getFullPath());
        } catch (IOException | RuntimeException e) {
            contents = null;
        }
        byte[] file = contents;
        // The watcher thread reports the change; the trains and players belong to the server thread.
        server.execute(() -> {
            int trains = TrainTraction.remeasure(server.overworld());
            com.mojang.logging.LogUtils.getLogger().info("Reloaded {}; measured {} trains again", config.getFileName(), trains);
            if (file != null) {
                PacketDistributor.sendToAllPlayers(new Packet(config.getFileName(), file));
            }
        });
    }

    /** A server config file the server reloaded, for the clients to take like the copy they got when joining. */
    public record Packet(String fileName, byte[] contents) implements CustomPacketPayload {
        public static final Type<Packet> TYPE = new Type<>(CreateTrainControl.location("config_reload"));
        public static final StreamCodec<FriendlyByteBuf, Packet> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Packet::fileName, ByteBufCodecs.byteArray(1 << 20), Packet::contents, Packet::new);

        @Override
        public Type<Packet> type() {
            return TYPE;
        }

        public static void handle(Packet packet, IPayloadContext context) {
            // ConfigSync leaves a singleplayer host alone, whose server shares its config.
            context.enqueueWork(() -> ConfigSync.receiveSyncedConfig(packet.contents, packet.fileName));
        }
    }
}
