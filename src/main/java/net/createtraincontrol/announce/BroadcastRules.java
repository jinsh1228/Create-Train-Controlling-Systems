package net.createtraincontrol.announce;

import java.util.ArrayList;
import java.util.List;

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
import io.netty.buffer.ByteBuf;
import org.haruyq.createmediasystems.api.AudioPackets;

/**
 * Every broadcast rule of the world, saved with it. Players with operator rights or in creative mode edit them
 * with the broadcast console; the list is copied to {@link #snapshot()} so the train tick, which may run on another
 * thread, reads it without locking.
 */
public final class BroadcastRules extends SavedData {
    private static final String NAME = "create_train_controlling_systems_broadcasts";
    private static volatile List<BroadcastRule> snapshot = List.of();
    private List<BroadcastRule> rules = new ArrayList<>();

    public static BroadcastRules get(MinecraftServer server) {
        BroadcastRules data = server.overworld().getDataStorage().computeIfAbsent(new Factory<>(BroadcastRules::new, BroadcastRules::load), NAME);
        snapshot = List.copyOf(data.rules);
        return data;
    }

    /** The rules as last saved; safe to read from any thread. */
    public static List<BroadcastRule> snapshot() {
        return snapshot;
    }

    public List<BroadcastRule> rules() {
        return List.copyOf(rules);
    }

    public void replace(List<BroadcastRule> next) {
        rules = new ArrayList<>(next.stream().limit(BroadcastRule.MAX_RULES).map(BroadcastRule::clean).toList());
        snapshot = List.copyOf(rules);
        setDirty();
    }

    private static BroadcastRules load(CompoundTag tag, HolderLookup.Provider registries) {
        BroadcastRules data = new BroadcastRules();
        for (Tag entry : tag.getList("Rules", Tag.TAG_COMPOUND)) {
            data.rules.add(BroadcastRule.load((CompoundTag) entry));
        }
        snapshot = List.copyOf(data.rules);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        rules.forEach(rule -> list.add(rule.save()));
        tag.put("Rules", list);
        return tag;
    }

    private static final StreamCodec<ByteBuf, List<BroadcastRule>> LIST = BroadcastRule.CODEC.apply(ByteBufCodecs.list(BroadcastRule.MAX_RULES));

    /** Client → server: send me the rules, to edit. */
    public record Request() implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(CreateTrainControl.location("broadcast_request"));
        public static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.unit(new Request());

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    /** Server → client: the rules, which open the broadcast console. */
    public record Open(List<BroadcastRule> rules) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(CreateTrainControl.location("broadcast_open"));
        public static final StreamCodec<ByteBuf, Open> CODEC = LIST.map(Open::new, Open::rules);

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    /** Client → server: these are the rules now. */
    public record Save(List<BroadcastRule> rules) implements CustomPacketPayload {
        public static final Type<Save> TYPE = new Type<>(CreateTrainControl.location("broadcast_save"));
        public static final StreamCodec<ByteBuf, Save> CODEC = LIST.map(Save::new, Save::rules);

        @Override
        public Type<Save> type() {
            return TYPE;
        }
    }

    /** Set by the client side: shows the console. */
    public static java.util.function.Consumer<List<BroadcastRule>> opener = rules -> { };

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(Open.TYPE, Open.CODEC, (payload, context) -> opener.accept(payload.rules()));
        registrar.playToServer(Request.TYPE, Request.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (AudioPackets.mayEdit(player)) {
                PacketDistributor.sendToPlayer(player, new Open(get(player.server).rules()));
            } else {
                player.displayClientMessage(Component.translatable("create_train_controlling_systems.broadcast.permission"), true);
            }
        });
        registrar.playToServer(Save.TYPE, Save.CODEC, (payload, context) -> {
            ServerPlayer player = (ServerPlayer) context.player();
            if (AudioPackets.mayEdit(player)) {
                get(player.server).replace(payload.rules());
                TrainBroadcasts.rulesChanged(player.server);
            }
        });
    }
}
