package net.createtraincontrol.announce.audio;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Create: Media Systems' audio API, for other mods. Players put audio files (16-bit PCM WAV or Ogg Vorbis, up to
 * {@link AudioStore#MAX_FILE_BYTES}) into the world; CTCS keeps them, hands every client a copy, and plays them as
 * <em>clips</em> where a mod says: at a point, all around the listener, or inside moving carriages.
 *
 * <p>Text to speech: {@link Tts}. Sequences of files played without a gap: {@link #playSequence}.
 *
 * <p>Server side: {@link #clips}, {@link #play}, {@link #playAt}, {@link #stop}. Client side (screens): see
 * {@link ClientAudio}. A clip is named by its {@code key}; playing a key again replaces the clip of that key.
 */
public final class ServerAudio {
    private ServerAudio() {
    }

    public static void register(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                PacketDistributor.sendToPlayer(player, new AudioPackets.Catalog(AudioStore.list(player.server)));
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                AudioPackets.left(player);
            }
        });
    }

    /** The audio files of the world. */
    public static List<AudioClip> clips(MinecraftServer server) {
        return AudioStore.list(server);
    }

    public static Optional<AudioClip> clip(MinecraftServer server, String id) {
        return AudioStore.find(server, id);
    }

    /** Tells every player the world's files, which their clients then fetch. */
    public static void sendCatalog(MinecraftServer server) {
        PacketDistributor.sendToAllPlayers(new AudioPackets.Catalog(AudioStore.list(server)));
    }

    /**
     * Plays the file {@code fileId} to {@code players} as the clip {@code key}. {@code volume} is 0 to 1;
     * {@code range} (blocks) matters to a {@link Anchor.Fixed} anchor, whose sound fades out towards it.
     * Does nothing if the file isn't stored.
     */
    public static void play(Collection<ServerPlayer> players, String key, String fileId, float volume, float range,
                            Anchor anchor) {
        if (players.isEmpty() || !AudioStore.isId(fileId)) {
            return;
        }
        var packet = new AudioPackets.PlayClip(key, fileId, Math.max(0, Math.min(1, volume)), Math.max(1, range), anchor);
        players.forEach(player -> PacketDistributor.sendToPlayer(player, packet));
    }

    /** Plays the file at {@code at} to the players of {@code level} within {@code range} blocks of it. */
    public static void playAt(ServerLevel level, Vec3 at, String key, String fileId, float volume, float range) {
        List<ServerPlayer> near = level.players().stream()
                .filter(player -> player.position().distanceToSqr(at) <= (double) range * range).toList();
        play(near, key, fileId, volume, range, new Anchor.Fixed(at));
    }

    /** The prefix of a part of a sequence that is silence: {@code pause:<milliseconds>}. */
    public static final String PAUSE_PREFIX = "pause:";
    /** A sequence part: what follows loops until the clip is stopped. */
    public static final String LOOP = "loop:";

    /** A sequence part that is {@code millis} of silence. */
    public static String pause(int millis) {
        return PAUSE_PREFIX + Math.max(0, Math.min(10_000, millis));
    }

    /** The milliseconds of a {@link #pause} part, or -1 if {@code part} is not one. */
    public static int pauseMillis(String part) {
        if (part == null || !part.startsWith(PAUSE_PREFIX)) {
            return -1;
        }
        try {
            return Math.max(0, Math.min(10_000, Integer.parseInt(part.substring(PAUSE_PREFIX.length()))));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Plays {@code parts} (file ids and {@link #pause}s) one after the other, without a gap, as the clip {@code key}.
     * The clients first fetch what they lack; the whole sequence then starts together, so no part arrives late.
     */
    public static void playSequence(Collection<ServerPlayer> players, String key, List<String> parts, float volume,
                                    float range, Anchor anchor) {
        playSequence(players, key, parts, volume, range, anchor, 0);
    }

    /** {@link #playSequence} starting {@code startMillis} into it (a looping melody wraps round). */
    public static void playSequence(Collection<ServerPlayer> players, String key, List<String> parts, float volume,
                                    float range, Anchor anchor, int startMillis) {
        List<String> valid = parts.stream().filter(part -> AudioStore.isId(part) || pauseMillis(part) >= 0 || LOOP.equals(part))
                .limit(AudioPackets.PlaySequence.MAX_PARTS).toList();
        if (players.isEmpty() || valid.isEmpty()) {
            return;
        }
        var packet = new AudioPackets.PlaySequence(key, valid, Math.max(0, Math.min(1, volume)), Math.max(1, range), anchor,
                Math.max(0, startMillis));
        players.forEach(player -> PacketDistributor.sendToPlayer(player, packet));
    }

    /** {@link #playSequence} at {@code at}, for the players of {@code level} within {@code range} blocks of it. */
    public static void playSequenceAt(ServerLevel level, Vec3 at, String key, List<String> parts, float volume, float range) {
        playSequenceAt(level, at, key, parts, volume, range, 0);
    }

    /** {@link #playSequenceAt} starting {@code startMillis} into it. */
    public static void playSequenceAt(ServerLevel level, Vec3 at, String key, List<String> parts, float volume, float range,
                                      int startMillis) {
        List<ServerPlayer> near = level.players().stream()
                .filter(player -> player.position().distanceToSqr(at) <= (double) range * range).toList();
        playSequence(near, key, parts, volume, range, new Anchor.Fixed(at), startMillis);
    }

    /** Stops the clip {@code key} for {@code players}. */
    public static void stop(Collection<ServerPlayer> players, String key) {
        var packet = new AudioPackets.StopClip(key);
        players.forEach(player -> PacketDistributor.sendToPlayer(player, packet));
    }
}
