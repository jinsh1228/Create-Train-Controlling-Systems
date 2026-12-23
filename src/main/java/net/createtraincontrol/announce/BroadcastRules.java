package net.createtraincontrol.announce;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.createtraincontrol.announce.audio.AudioPackets;
import net.createtraincontrol.announce.audio.Tts;

import io.netty.buffer.ByteBuf;
import net.createtraincontrol.CreateTrainControl;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Every broadcast rule and every recorded word of the world, saved with it. Players with operator rights or in
 * creative mode edit them with the broadcast console; the lists are copied to {@link #snapshot()} and
 * {@link #wordSnapshot()} so the train tick, which may run on another thread, reads them without locking.
 */
public final class BroadcastRules extends SavedData {
    private static final String NAME = net.createtraincontrol.registry.LegacyIds.PREVIOUS + "_broadcasts";
    private static volatile List<BroadcastRule> snapshot = List.of();
    private static volatile List<Word> wordSnapshot = List.of();
    private List<BroadcastRule> rules = new ArrayList<>();
    private List<Word> words = new ArrayList<>();

    public static BroadcastRules get(MinecraftServer server) {
        BroadcastRules data = server.overworld().getDataStorage().computeIfAbsent(new Factory<>(BroadcastRules::new, BroadcastRules::load), NAME);
        snapshot = List.copyOf(data.rules);
        wordSnapshot = List.copyOf(data.words);
        return data;
    }

    /** The rules as last saved; safe to read from any thread. */
    public static List<BroadcastRule> snapshot() {
        return snapshot;
    }

    /** The recorded words as last saved; safe to read from any thread. */
    public static List<Word> wordSnapshot() {
        return wordSnapshot;
    }

    public List<BroadcastRule> rules() {
        return List.copyOf(rules);
    }

    public List<Word> words() {
        return List.copyOf(words);
    }

    public void replace(List<BroadcastRule> nextRules, List<Word> nextWords) {
        rules = new ArrayList<>(nextRules.stream().limit(BroadcastRule.MAX_RULES).map(BroadcastRule::clean).toList());
        words = new ArrayList<>(nextWords.stream().limit(Word.MAX_WORDS).map(Word::clean).toList());
        snapshot = List.copyOf(rules);
        wordSnapshot = List.copyOf(words);
        setDirty();
    }

    /**
     * Reads the rules. A rule of version 0.1.36 and earlier (one audio file, a melody or an announcement) becomes
     * one with that file as its only part; the melody and the announcements of one station, line, category and
     * trigger become one rule, melody first, which is how they used to play. The order across other rules is not kept.
     */
    static List<BroadcastRule> loadRules(ListTag list) {
        List<BroadcastRule> rules = new ArrayList<>();
        Map<String, BroadcastRule> merged = new LinkedHashMap<>();
        Map<String, List<Part>> melodies = new LinkedHashMap<>();
        Map<String, List<Part>> others = new LinkedHashMap<>();
        for (Tag entry : list) {
            CompoundTag tag = (CompoundTag) entry;
            BroadcastRule rule = BroadcastRule.load(tag);
            if (!BroadcastRule.isLegacy(tag) || !rule.kind().platform) {
                rules.add(rule);
                continue;
            }
            String key = rule.kind() + "\n" + rule.station() + "\n" + rule.line() + "\n" + rule.category() + "\n" + rule.value()
                + "\n" + rule.range() + "\n" + rule.volume();
            merged.putIfAbsent(key, rule);
            (BroadcastRule.legacyMelody(tag) ? melodies : others).computeIfAbsent(key, k -> new ArrayList<>()).addAll(rule.parts());
        }
        merged.forEach((key, rule) -> {
            List<Part> parts = new ArrayList<>(melodies.getOrDefault(key, List.of()));
            parts.addAll(others.getOrDefault(key, List.of()));
            rules.add(new BroadcastRule(rule.id(), rule.kind(), rule.station(), rule.line(), rule.category(), parts, rule.volume(),
                rule.range(), rule.trigger(), rule.value(), rule.synth()).clean());
        });
        return rules;
    }

    private static BroadcastRules load(CompoundTag tag, HolderLookup.Provider registries) {
        BroadcastRules data = new BroadcastRules();
        data.rules = loadRules(tag.getList("Rules", Tag.TAG_COMPOUND));
        for (Tag entry : tag.getList("Words", Tag.TAG_COMPOUND)) {
            data.words.add(Word.load((CompoundTag) entry));
        }
        snapshot = List.copyOf(data.rules);
        wordSnapshot = List.copyOf(data.words);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        rules.forEach(rule -> list.add(rule.save()));
        tag.put("Rules", list);
        ListTag wordList = new ListTag();
        words.forEach(word -> wordList.add(word.save()));
        tag.put("Words", wordList);
        return tag;
    }

    private static final StreamCodec<ByteBuf, List<BroadcastRule>> RULES = BroadcastRule.CODEC.apply(ByteBufCodecs.list(BroadcastRule.MAX_RULES));
    private static final StreamCodec<ByteBuf, List<Word>> WORDS = Word.CODEC.apply(ByteBufCodecs.list(Word.MAX_WORDS));

    /** Client → server: send me the rules, to edit. */
    public record Request() implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(CreateTrainControl.location("broadcast_request"));
        public static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.unit(new Request());

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    /** Server → client: the rules and words, which open the broadcast console; {@code speech} whether text to speech works. */
    public record Open(List<BroadcastRule> rules, List<Word> words, boolean speech, List<String> speakers) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(CreateTrainControl.location("broadcast_open"));
        public static final StreamCodec<ByteBuf, Open> CODEC = StreamCodec.composite(
            RULES, Open::rules, WORDS, Open::words, ByteBufCodecs.BOOL, Open::speech,
            ByteBufCodecs.stringUtf8(512).apply(ByteBufCodecs.list(512)), Open::speakers, Open::new);

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    /** Client → server: these are the rules and words now. */
    public record Save(List<BroadcastRule> rules, List<Word> words) implements CustomPacketPayload {
        public static final Type<Save> TYPE = new Type<>(CreateTrainControl.location("broadcast_save"));
        public static final StreamCodec<ByteBuf, Save> CODEC = StreamCodec.composite(RULES, Save::rules, WORDS, Save::words, Save::new);

        @Override
        public Type<Save> type() {
            return TYPE;
        }
    }

    /** The clip key of {@link Preview}. */
    public static final String PREVIEW_KEY = "crt/preview";

    /** Client → server: play this rule (as edited, saved or not) to me alone, as it would sound. */
    public record Preview(BroadcastRule rule) implements CustomPacketPayload {
        public static final Type<Preview> TYPE = new Type<>(CreateTrainControl.location("broadcast_preview"));
        public static final StreamCodec<ByteBuf, Preview> CODEC = BroadcastRule.CODEC.map(Preview::new, Preview::rule);

        @Override
        public Type<Preview> type() {
            return TYPE;
        }
    }

    /**
     * Client → server: the broadcast the console was put away on (none: no rule shown). The console in the player's hand
     * keeps it, and a right-click on a platform speaker with it sets that broadcast there.
     */
    public record Select(java.util.Optional<java.util.UUID> rule) implements CustomPacketPayload {
        public static final Type<Select> TYPE = new Type<>(CreateTrainControl.location("broadcast_select"));
        public static final StreamCodec<ByteBuf, Select> CODEC = net.minecraft.network.codec.ByteBufCodecs.optional(net.minecraft.core.UUIDUtil.STREAM_CODEC)
            .map(Select::new, Select::rule);

        @Override
        public Type<Select> type() {
            return TYPE;
        }
    }

    /** Set by the client side: shows the console. */
    @FunctionalInterface
    public interface Opener {
        void open(List<BroadcastRule> rules, List<Word> words, boolean speech, List<String> speakers);
    }

    public static Opener opener = (rules, words, speech, speakers) -> { };

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToClient(Open.TYPE, Open.CODEC, (payload, context) -> opener.open(payload.rules(), payload.words(), payload.speech(), payload.speakers()));
        registrar.playToServer(Request.TYPE, Request.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (AudioPackets.mayEdit(player)) {
                BroadcastRules data = get(player.server);
                PacketDistributor.sendToPlayer(player, new Open(data.rules(), data.words(), Tts.enabled(), TrainBroadcasts.speakerList(player.server)));
            } else {
                player.displayClientMessage(Component.translatable("create_real_trains.broadcast.permission"), true);
            }
        });
        registrar.playToServer(Preview.TYPE, Preview.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (AudioPackets.mayEdit(player)) {
                TrainBroadcasts.preview(player, payload.rule());
            }
        });
        registrar.playToServer(Select.TYPE, Select.CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player && AudioPackets.mayEdit(player)) {
                BroadcastConsoleItem.select(player, payload.rule().orElse(null));
            }
        });
        registrar.playToServer(Save.TYPE, Save.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (AudioPackets.mayEdit(player)) {
                get(player.server).replace(payload.rules(), payload.words());
                TrainBroadcasts.rulesChanged(player.server);
            }
        });
    }
}
