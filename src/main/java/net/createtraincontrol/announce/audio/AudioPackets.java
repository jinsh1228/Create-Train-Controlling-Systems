package net.createtraincontrol.announce.audio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.createtraincontrol.CreateTrainControl;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** What the audio files and clips say between server and client. */
public final class AudioPackets {
    /** Bytes of a file per packet. */
    public static final int CHUNK = 30_000;
    private static final Map<UUID, Upload> UPLOADS = new HashMap<>();

    private AudioPackets() {
    }

    private static final class Upload {
        final String name;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final int size;

        Upload(String name, int size) {
            this.name = name;
            this.size = size;
        }
    }

    /** Server → client: every file of the world (sent on joining and whenever one is added or removed). */
    public record Catalog(List<AudioClip> clips) implements CustomPacketPayload {
        public static final Type<Catalog> TYPE = new Type<>(CreateTrainControl.location("audio_catalog"));
        public static final StreamCodec<ByteBuf, Catalog> CODEC =
                AudioClip.CODEC.apply(ByteBufCodecs.list(4096)).map(Catalog::new, Catalog::clips);

        @Override
        public Type<Catalog> type() {
            return TYPE;
        }
    }

    /** Client → server: send me the file {@code id}. */
    public record RequestFile(String id) implements CustomPacketPayload {
        public static final Type<RequestFile> TYPE = new Type<>(CreateTrainControl.location("audio_request"));
        public static final StreamCodec<ByteBuf, RequestFile> CODEC =
                ByteBufCodecs.stringUtf8(64).map(RequestFile::new, RequestFile::id);

        @Override
        public Type<RequestFile> type() {
            return TYPE;
        }
    }

    /** Server → client: part {@code index} of {@code total} of the file {@code id}. */
    public record FileChunk(String id, int index, int total, byte[] data) implements CustomPacketPayload {
        public static final Type<FileChunk> TYPE = new Type<>(CreateTrainControl.location("audio_chunk"));
        public static final StreamCodec<ByteBuf, FileChunk> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), FileChunk::id,
                ByteBufCodecs.VAR_INT, FileChunk::index,
                ByteBufCodecs.VAR_INT, FileChunk::total,
                ByteBufCodecs.byteArray(CHUNK), FileChunk::data,
                FileChunk::new);

        @Override
        public Type<FileChunk> type() {
            return TYPE;
        }
    }

    /** Client → server: a file of {@code size} bytes named {@code name} follows in chunks. */
    public record UploadStart(String name, int size) implements CustomPacketPayload {
        public static final Type<UploadStart> TYPE = new Type<>(CreateTrainControl.location("audio_upload_start"));
        public static final StreamCodec<ByteBuf, UploadStart> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(512), UploadStart::name,
                ByteBufCodecs.VAR_INT, UploadStart::size,
                UploadStart::new);

        @Override
        public Type<UploadStart> type() {
            return TYPE;
        }
    }

    /** Client → server: the next part of the upload. */
    public record UploadChunk(byte[] data) implements CustomPacketPayload {
        public static final Type<UploadChunk> TYPE = new Type<>(CreateTrainControl.location("audio_upload_chunk"));
        public static final StreamCodec<ByteBuf, UploadChunk> CODEC =
                ByteBufCodecs.byteArray(CHUNK).map(UploadChunk::new, UploadChunk::data);

        @Override
        public Type<UploadChunk> type() {
            return TYPE;
        }
    }

    /** Client → server: remove the file {@code id}. */
    public record DeleteFile(String id) implements CustomPacketPayload {
        public static final Type<DeleteFile> TYPE = new Type<>(CreateTrainControl.location("audio_delete"));
        public static final StreamCodec<ByteBuf, DeleteFile> CODEC =
                ByteBufCodecs.stringUtf8(64).map(DeleteFile::new, DeleteFile::id);

        @Override
        public Type<DeleteFile> type() {
            return TYPE;
        }
    }

    /** Server → client: how an upload ended. {@code error} is a key of {@code create_train_controlling_systems.audio.error.*}, or empty. */
    public record UploadResult(String id, String error) implements CustomPacketPayload {
        public static final Type<UploadResult> TYPE = new Type<>(CreateTrainControl.location("audio_upload_result"));
        public static final StreamCodec<ByteBuf, UploadResult> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), UploadResult::id,
                ByteBufCodecs.stringUtf8(32), UploadResult::error,
                UploadResult::new);

        @Override
        public Type<UploadResult> type() {
            return TYPE;
        }
    }

    /** Server → client: play the file {@code fileId} as the clip {@code key}, replacing a clip of that key. */
    public record PlayClip(String key, String fileId, float volume, float range, Anchor anchor)
            implements CustomPacketPayload {
        public static final Type<PlayClip> TYPE = new Type<>(CreateTrainControl.location("audio_play"));
        public static final StreamCodec<ByteBuf, PlayClip> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(128), PlayClip::key,
                ByteBufCodecs.stringUtf8(64), PlayClip::fileId,
                ByteBufCodecs.FLOAT, PlayClip::volume,
                ByteBufCodecs.FLOAT, PlayClip::range,
                Anchor.CODEC, PlayClip::anchor,
                PlayClip::new);

        @Override
        public Type<PlayClip> type() {
            return TYPE;
        }
    }

    /**
     * Server → client: play the files {@code parts} one after the other, without a gap, as the clip {@code key}. A part
     * is a file id, or {@code pause:<milliseconds>} (see {@link ServerAudio#pause}). The client waits until it holds every file.
     */
    /** {@code startMillis}: how far into the sequence it starts (a broadcast joined late), the loop wrapping round. */
    public record PlaySequence(String key, java.util.List<String> parts, float volume, float range, Anchor anchor, int startMillis)
            implements CustomPacketPayload {
        public PlaySequence(String key, java.util.List<String> parts, float volume, float range, Anchor anchor) {
            this(key, parts, volume, range, anchor, 0);
        }

        public static final int MAX_PARTS = 64;
        public static final Type<PlaySequence> TYPE = new Type<>(CreateTrainControl.location("audio_play_sequence"));
        public static final StreamCodec<ByteBuf, PlaySequence> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(128), PlaySequence::key,
                ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list(MAX_PARTS)), PlaySequence::parts,
                ByteBufCodecs.FLOAT, PlaySequence::volume,
                ByteBufCodecs.FLOAT, PlaySequence::range,
                Anchor.CODEC, PlaySequence::anchor,
                ByteBufCodecs.VAR_INT, PlaySequence::startMillis,
                PlaySequence::new);

        @Override
        public Type<PlaySequence> type() {
            return TYPE;
        }
    }

    /** Server → client: stop the clip {@code key}. */
    public record StopClip(String key) implements CustomPacketPayload {
        public static final Type<StopClip> TYPE = new Type<>(CreateTrainControl.location("audio_stop"));
        public static final StreamCodec<ByteBuf, StopClip> CODEC =
                ByteBufCodecs.stringUtf8(128).map(StopClip::new, StopClip::key);

        @Override
        public Type<StopClip> type() {
            return TYPE;
        }
    }

    /** Whether {@code player} may add and remove the world's audio files. */
    public static boolean mayEdit(ServerPlayer player) {
        return player.hasPermissions(2) || player.isCreative();
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToClient(Catalog.TYPE, Catalog.CODEC, (payload, context) -> ClientAudio.catalog(payload));
        registrar.playToClient(FileChunk.TYPE, FileChunk.CODEC, (payload, context) -> ClientAudio.chunk(payload));
        registrar.playToClient(UploadResult.TYPE, UploadResult.CODEC, (payload, context) -> ClientAudio.uploaded(payload));
        registrar.playToClient(PlayClip.TYPE, PlayClip.CODEC, (payload, context) -> ClientAudio.play(payload));
        registrar.playToClient(PlaySequence.TYPE, PlaySequence.CODEC, (payload, context) -> ClientAudio.playSequence(payload));
        registrar.playToClient(StopClip.TYPE, StopClip.CODEC, (payload, context) -> ClientAudio.stop(payload));
        registrar.playToServer(RequestFile.TYPE, RequestFile.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            AudioStore.file(player.server, payload.id()).ifPresent(file -> send(player, payload.id(), file));
        });
        registrar.playToServer(UploadStart.TYPE, UploadStart.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (!mayEdit(player)) {
                PacketDistributor.sendToPlayer(player, new UploadResult("", "permission"));
            } else if (payload.size() <= 0 || payload.size() > AudioStore.MAX_FILE_BYTES) {
                PacketDistributor.sendToPlayer(player, new UploadResult("", "size"));
            } else {
                UPLOADS.put(player.getUUID(), new Upload(payload.name(), payload.size()));
            }
        });
        registrar.playToServer(UploadChunk.TYPE, UploadChunk.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            Upload upload = UPLOADS.get(player.getUUID());
            if (upload == null) {
                return;
            }
            upload.bytes.writeBytes(payload.data());
            if (upload.bytes.size() > upload.size) {
                UPLOADS.remove(player.getUUID());
                PacketDistributor.sendToPlayer(player, new UploadResult("", "size"));
            } else if (upload.bytes.size() == upload.size) {
                UPLOADS.remove(player.getUUID());
                try {
                    AudioClip clip = AudioStore.put(player.server, upload.name, upload.bytes.toByteArray());
                    PacketDistributor.sendToPlayer(player, new UploadResult(clip.id(), ""));
                    ServerAudio.sendCatalog(player.server);
                } catch (IOException e) {
                    String error = List.of("size", "format", "full").contains(e.getMessage()) ? e.getMessage() : "io";
                    PacketDistributor.sendToPlayer(player, new UploadResult("", error));
                }
            }
        });
        registrar.playToServer(DeleteFile.TYPE, DeleteFile.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (mayEdit(player) && AudioStore.delete(player.server, payload.id())) {
                ServerAudio.sendCatalog(player.server);
            }
        });
    }

    private static void send(ServerPlayer player, String id, Path file) {
        try {
            byte[] bytes = Files.readAllBytes(file);
            int total = Math.max(1, (bytes.length + CHUNK - 1) / CHUNK);
            for (int i = 0; i < total; i++) {
                PacketDistributor.sendToPlayer(player, new FileChunk(id, i, total,
                        Arrays.copyOfRange(bytes, i * CHUNK, Math.min(bytes.length, (i + 1) * CHUNK))));
            }
        } catch (IOException ignored) {
            // unreadable now: the client asks again at its next catalog
        }
    }

    /** Forgets what {@code player} was uploading (they left). */
    public static void left(ServerPlayer player) {
        UPLOADS.remove(player.getUUID());
    }
}
