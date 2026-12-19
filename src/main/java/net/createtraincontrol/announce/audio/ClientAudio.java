package net.createtraincontrol.announce.audio;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client side of {@link ServerAudio}: keeps a copy of the world's audio files (in {@code ctcs_audio_cache}, named by
 * their SHA-256, so servers share them), plays clips, and takes uploads for screens. Call only on the client.
 */
public final class ClientAudio {
    /** How long a clip waits for its file to arrive before it is dropped (ms). */
    private static final long WAIT_MILLIS = 15_000;
    /** Ticks off every carriage after which a carriage clip stops. */
    private static final int OFF_TICKS = 40;
    private static List<AudioClip> catalog = List.of();
    private static final Map<String, List<byte[]>> PARTS = new HashMap<>();
    private static final Set<String> REQUESTED = new HashSet<>();
    private static final Map<String, Pending> PENDING = new HashMap<>();
    private static final Map<String, ClipSound> PLAYING = new HashMap<>();
    private static Consumer<AudioPackets.UploadResult> uploadListener = result -> {
    };

    private static final List<PendingSequence> SEQUENCES = new ArrayList<>();

    private record PendingSequence(AudioPackets.PlaySequence play, long since) {
    }

    private record Pending(AudioPackets.PlayClip play, long since) {
    }

    private ClientAudio() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> PLAYING.values().removeIf(
                sound -> sound.isStopped() || !Minecraft.getInstance().getSoundManager().isActive(sound) && ageOf(sound) > 40));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> pumpSequences());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            SEQUENCES.clear();
            catalog = List.of();
            PARTS.clear();
            REQUESTED.clear();
            PENDING.clear();
            stopAll();
        });
    }

    private static final Map<ClipSound, Long> STARTED = new HashMap<>();

    private static long ageOf(ClipSound sound) {
        return (System.nanoTime() - STARTED.getOrDefault(sound, 0L)) / 50_000_000L;
    }

    /** The world's audio files, as the server last said. */
    public static List<AudioClip> clips() {
        return catalog;
    }

    /** Whether this client holds a copy of the file {@code id}. */
    public static boolean has(String id) {
        return AudioStore.isId(id) && file(id) != null;
    }

    private static Path folder() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("ctcs_audio_cache");
    }

    private static Path file(String id) {
        for (String ext : List.of("wav", "ogg")) {
            Path file = folder().resolve(id + "." + ext);
            if (Files.isRegularFile(file)) {
                return file;
            }
        }
        return null;
    }

    /** Sends the file at {@code path} to the server as {@code name}; {@link #onUploaded} hears how it went. */
    public static void upload(Path path, String name) {
        Util.backgroundExecutor().execute(() -> {
            try {
                byte[] bytes = Mp3.storable(path);
                Minecraft.getInstance().execute(() -> upload(bytes, name));
            } catch (IOException e) {
                String reason = "size".equals(e.getMessage()) || "format".equals(e.getMessage()) ? e.getMessage() : "io";
                Minecraft.getInstance().execute(() -> uploadListener.accept(new AudioPackets.UploadResult("", reason)));
            }
        });
    }

    /** Sends {@code bytes} (a WAV or Ogg) to the server as {@code name}; {@link #onUploaded} hears how it went. Client thread. */
    public static void upload(byte[] bytes, String name) {
        PacketDistributor.sendToServer(new AudioPackets.UploadStart(name, bytes.length));
        for (int at = 0; at < bytes.length; at += AudioPackets.CHUNK) {
            PacketDistributor.sendToServer(new AudioPackets.UploadChunk(
                    java.util.Arrays.copyOfRange(bytes, at, Math.min(bytes.length, at + AudioPackets.CHUNK))));
        }
    }

    /** Removes the file {@code id} from the world (needs the player to be allowed to). */
    public static void delete(String id) {
        PacketDistributor.sendToServer(new AudioPackets.DeleteFile(id));
    }

    /** Where the end of an upload is told: its file id, or an error key (see the {@code create_train_controlling_systems.audio.error} texts). */
    public static void onUploaded(Consumer<AudioPackets.UploadResult> listener) {
        uploadListener = listener;
    }

    static void uploaded(AudioPackets.UploadResult result) {
        uploadListener.accept(result);
    }

    static void catalog(AudioPackets.Catalog payload) {
        catalog = List.copyOf(payload.clips());
        for (AudioClip clip : catalog) {
            if (file(clip.id()) == null && REQUESTED.add(clip.id())) {
                PacketDistributor.sendToServer(new AudioPackets.RequestFile(clip.id()));
            }
        }
    }

    static void chunk(AudioPackets.FileChunk chunk) {
        List<byte[]> parts = PARTS.computeIfAbsent(chunk.id(), id -> new ArrayList<>());
        parts.add(chunk.data());
        if (parts.size() < chunk.total()) {
            return;
        }
        PARTS.remove(chunk.id());
        REQUESTED.remove(chunk.id());
        java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
        parts.forEach(all::writeBytes);
        byte[] bytes = all.toByteArray();
        String format = AudioStore.format(bytes);
        if (format == null || !AudioStore.sha256(bytes).equals(chunk.id())) {
            LogUtils.getLogger().warn("Audio file {} arrived damaged", chunk.id());
            return;
        }
        try {
            Files.createDirectories(folder());
            Files.write(folder().resolve(chunk.id() + "." + format), bytes);
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not keep audio file {}", chunk.id(), e);
            return;
        }
        Pending waiting = PENDING.get(chunk.id());
        if (waiting != null) {
            PENDING.remove(chunk.id());
            if (System.currentTimeMillis() - waiting.since() < WAIT_MILLIS) {
                start(waiting.play());
            }
        }
    }

    static void play(AudioPackets.PlayClip play) {
        if (file(play.fileId()) != null) {
            start(play);
            return;
        }
        PENDING.put(play.fileId(), new Pending(play, System.currentTimeMillis()));
        if (REQUESTED.add(play.fileId())) {
            PacketDistributor.sendToServer(new AudioPackets.RequestFile(play.fileId()));
        }
    }

    static void playSequence(AudioPackets.PlaySequence play) {
        SEQUENCES.removeIf(pending -> pending.play().key().equals(play.key()));
        SEQUENCES.add(new PendingSequence(play, System.currentTimeMillis()));
        pumpSequences();
    }

    /** Starts each waiting sequence whose files have all arrived; drops those that waited too long. */
    private static void pumpSequences() {
        if (SEQUENCES.isEmpty()) {
            return;
        }
        for (var it = SEQUENCES.iterator(); it.hasNext();) {
            PendingSequence pending = it.next();
            if (System.currentTimeMillis() - pending.since() > WAIT_MILLIS) {
                it.remove();
                // let the files that never came be asked for again by the next play
                pending.play().parts().forEach(REQUESTED::remove);
                previewFailed(pending.play().key(), "not_received");
                continue;
            }
            boolean ready = true;
            for (String part : pending.play().parts()) {
                if (ServerAudio.pauseMillis(part) < 0 && !ServerAudio.LOOP.equals(part) && file(part) == null) {
                    ready = false;
                    if (REQUESTED.add(part)) {
                        PacketDistributor.sendToServer(new AudioPackets.RequestFile(part));
                    }
                }
            }
            if (ready) {
                it.remove();
                startSequence(pending.play(), pending.since());
            }
        }
    }

    private static void startSequence(AudioPackets.PlaySequence play, long since) {
        Util.backgroundExecutor().execute(() -> {
            try {
                List<ClipDecoder.Pcm> pcm = new ArrayList<>();
                int loop = -1;
                for (String part : play.parts()) {
                    if (ServerAudio.LOOP.equals(part)) {
                        loop = pcm.size();
                        continue;
                    }
                    int pause = ServerAudio.pauseMillis(part);
                    Path file = pause < 0 ? file(part) : null;
                    if (pause >= 0) {
                        pcm.add(ClipDecoder.silence(pause, 8000));
                    } else if (file != null) {
                        pcm.add(ClipDecoder.decode(file));
                    }
                }
                ClipDecoder.Pcm joined = ClipDecoder.join(pcm);
                int loopFrom = loop < 0 || loop >= pcm.size() ? -1 : ClipDecoder.offset(pcm, loop);
                // joined late: also skip the time spent fetching and decoding here
                ClipDecoder.Cut cut = play.startMillis() <= 0 ? new ClipDecoder.Cut(joined, loopFrom)
                    : ClipDecoder.from(joined, loopFrom, play.startMillis() + System.currentTimeMillis() - since);
                if (cut == null) {
                    return;
                }
                Minecraft.getInstance().execute(() -> begin(
                        new AudioPackets.PlayClip(play.key(), "", play.volume(), play.range(), play.anchor()), cut.pcm(), cut.loopFrom()));
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("Could not play audio sequence {}", play.key(), e);
                Minecraft.getInstance().execute(() -> previewFailed(play.key(), "undecodable"));
            }
        });
    }

    static void stop(AudioPackets.StopClip stop) {
        SEQUENCES.removeIf(pending -> pending.play().key().equals(stop.key()));
        ClipSound sound = PLAYING.remove(stop.key());
        if (sound != null) {
            Minecraft.getInstance().getSoundManager().stop(sound);
        }
    }

    /** Tells the player why the broadcast console's preview ({@code key}) did not play; other clips fail quietly. */
    private static void previewFailed(String key, String reason) {
        var player = Minecraft.getInstance().player;
        if (player != null && net.createtraincontrol.announce.BroadcastRules.PREVIEW_KEY.equals(key)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "create_train_controlling_systems.broadcast.preview." + reason).withStyle(net.minecraft.ChatFormatting.RED), false);
        }
    }

    /** Stops the clip {@code key} here, as the server's stop would. */
    public static void stopLocal(String key) {
        stop(new AudioPackets.StopClip(key));
    }

    private static void stopAll() {
        PLAYING.values().forEach(sound -> Minecraft.getInstance().getSoundManager().stop(sound));
        PLAYING.clear();
    }

    private static void start(AudioPackets.PlayClip play) {
        Path file = file(play.fileId());
        if (file == null) {
            return;
        }
        Util.backgroundExecutor().execute(() -> {
            try {
                ClipDecoder.Pcm pcm = ClipDecoder.decode(file);
                Minecraft.getInstance().execute(() -> begin(play, pcm));
            } catch (IOException e) {
                LogUtils.getLogger().warn("Could not play audio file {}", play.fileId(), e);
            }
        });
    }

    private static void begin(AudioPackets.PlayClip play, ClipDecoder.Pcm pcm) {
        begin(play, pcm, -1);
    }

    /** Plays {@code pcm}; from byte {@code loopFrom} on (-1: none) it repeats until stopped. */
    private static void begin(AudioPackets.PlayClip play, ClipDecoder.Pcm pcm, int loopFrom) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        ClipSound sound = switch (play.anchor()) {
            case Anchor.Listener listener -> new ClipSound(pcm, SoundSource.VOICE, null, () -> play.volume(), () -> true);
            case Anchor.Fixed fixed -> new ClipSound(pcm, SoundSource.VOICE, () -> fixed.at(), () -> {
                double d = fixed.at().distanceTo(mc.gameRenderer.getMainCamera().getPosition());
                return play.volume() * Mth.clamp(1 - d / play.range(), 0, 1);
            }, () -> true);
            case Anchor.Carriages carriages -> carriageSound(play, carriages, pcm);
        };
        ClipSound was = PLAYING.put(play.key(), sound);
        if (was != null) {
            mc.getSoundManager().stop(was);
        }
        sound.loopFrom(loopFrom);
        STARTED.put(sound, System.nanoTime());
        mc.getSoundManager().play(sound);
    }

    private static ClipSound carriageSound(AudioPackets.PlayClip play, Anchor.Carriages carriages, ClipDecoder.Pcm pcm) {
        var mc = Minecraft.getInstance();
        Vec3[] last = {mc.gameRenderer.getMainCamera().getPosition()};
        int[] off = {0};
        java.util.function.Supplier<Vec3> mouth = () -> {
            Vec3 ear = mc.gameRenderer.getMainCamera().getPosition();
            for (Anchor.Carriage carriage : carriages.carriages()) {
                if (mc.level != null && mc.player != null && mc.level.getEntity(carriage.entityId()) instanceof AbstractContraptionEntity entity
                        && Boarding.aboard(entity, mc.player)) {
                    Vec3 nearest = carriage.mouths().stream().map(local -> entity.toGlobalVector(local, 1))
                            .min(java.util.Comparator.comparingDouble(at -> at.distanceToSqr(ear))).orElse(null);
                    return nearest == null ? null : nearest;
                }
            }
            return null;
        };
        return new ClipSound(pcm, SoundSource.VOICE, () -> {
            Vec3 at = mouth.get();
            return at == null ? last[0] : (last[0] = at);
        }, () -> mouth.get() == null ? 0 : play.volume(), () -> {
            boolean aboard = false;
            for (Anchor.Carriage carriage : carriages.carriages()) {
                aboard |= mc.level != null && mc.player != null && mc.level.getEntity(carriage.entityId()) instanceof AbstractContraptionEntity entity
                        && Boarding.aboard(entity, mc.player);
            }
            off[0] = aboard ? 0 : off[0] + 1;
            return off[0] <= OFF_TICKS;
        });
    }
}
