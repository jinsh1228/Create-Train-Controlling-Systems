package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import com.google.gson.JsonParser;
import io.netty.buffer.ByteBuf;
import net.createfrontier.CreateFrontier;
import net.createfrontier.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ByIdMap;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class DispatchPlanPayload {
    public static final int PASS_ONLY = 4;
    public static final int MAX_TRACK_PLATFORMS = 8;
    /** Every start-end pair is searched on the server thread, so the combinations are limited as well. */
    public static final int MAX_TRACK_PAIRS = 32;
    public static Consumer<View> receiver = view -> { };
    /** The codec's own limit for the settings text. */
    static final int VIEW_CHARACTERS = 131072;
    /** Ticks between two requests from one player; a section save runs path searches on the server thread. */
    static final int REQUEST_TICKS = 4;
    private static final Map<UUID, Long> LAST_REQUEST = new ConcurrentHashMap<>();

    private DispatchPlanPayload() {}

    public enum Status {
        INVALID, OPEN, QUERY, SAVED, CONFLICT, BUSY, TOO_LARGE, LIMIT, STOPS, TURNBACKS, ASSIGNED,
        TRACK_UNREACHABLE, TRACK_DUPLICATE, TRACK_CONFLICT, TRACK_ENDPOINTS, TRACK_APPROACH, TRACK_VIA, TRACK_PREVIEW, TRACK_PASSING, THROUGH_ROUTE,
        SHORT_PARENT, SHORT_DUPLICATE, SHORT_TURNBACKS, SHORT_UNREACHABLE, SHORT_PARENT_IN_USE, PASS_ONLY_STOP, PASS_ONLY_IN_USE,
        REVERSE_ROUTE, SIDING_STOPS, SIDING_ROUTE, TRACK_ENDPOINT_GROUP, TRACK_ENDPOINT_UNCONNECTED;

        // Keep the existing order when adding statuses since their ordinals are sent over the network.
        private static final StreamCodec<ByteBuf, Status> CODEC = ByteBufCodecs.idMapper(
            ByIdMap.continuous(Status::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO), Status::ordinal);

        private final String translationSuffix = name().toLowerCase(Locale.ROOT);

        public String translationSuffix() {
            return translationSuffix;
        }
    }

    public record View(BlockPos panel, String json, Status status) implements CustomPacketPayload {
        private static final Type<View> TYPE = new Type<>(CreateTrainControl.location("dispatch_plan_view"));
        static final StreamCodec<ByteBuf, View> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, View::panel,
            ByteBufCodecs.stringUtf8(VIEW_CHARACTERS), View::json, Status.CODEC, View::status, View::new);

        @Override
        public Type<View> type() {
            return TYPE;
        }
    }

    public record Edit(BlockPos panel, long revision, String action, String json) implements CustomPacketPayload {
        private static final Type<Edit> TYPE = new Type<>(CreateTrainControl.location("dispatch_plan_edit"));
        private static final StreamCodec<ByteBuf, Edit> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Edit::panel,
            ByteBufCodecs.VAR_LONG, Edit::revision, ByteBufCodecs.stringUtf8(16), Edit::action,
            ByteBufCodecs.stringUtf8(8192), Edit::json, Edit::new);

        @Override
        public Type<Edit> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("8");
        registrar.playToClient(View.TYPE, View.CODEC, (payload, context) -> receiver.accept(payload));
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (payload, context) -> apply((ServerPlayer) context.player(), payload));
    }

    public static void open(ServerPlayer player, BlockPos panel, DisplayBoardBlockEntity board) {
        var computer = RailDesktopApps.editable(board, player, panel);
        var snapshot = computer == null ? null : DispatchConsole.of(computer).display(board.getBlockPos(), DispatchLayout.View.OPERATION).serviceSettings(player, "", "");
        if (snapshot != null) {
            send(player, panel, snapshot.toString(), Status.OPEN);
        }
    }

    /** Never hands the codec more text than it can encode, which would disconnect the player. */
    private static void send(ServerPlayer player, BlockPos panel, String json, Status status) {
        if (json.length() > VIEW_CHARACTERS) {
            PacketDistributor.sendToPlayer(player, new View(panel, "{}", Status.TOO_LARGE));
            return;
        }
        PacketDistributor.sendToPlayer(player, new View(panel, json, status));
    }

    private static boolean throttled(ServerPlayer player) {
        long now = player.serverLevel().getGameTime();
        var last = LAST_REQUEST.put(player.getUUID(), now);
        if (LAST_REQUEST.size() > 256) {
            LAST_REQUEST.values().removeIf(tick -> now - tick > 200);
        }
        return last != null && now >= last && now - last < REQUEST_TICKS;
    }

    private static void apply(ServerPlayer player, Edit edit) {
        if (throttled(player)) {
            PacketDistributor.sendToPlayer(player, new View(edit.panel(), "{}", Status.BUSY));
            return;
        }
        var level = player.serverLevel();
        if (!level.hasChunkAt(edit.panel()) || !(level.getBlockEntity(edit.panel()) instanceof DisplayBoardBlockEntity part)) {
            PacketDistributor.sendToPlayer(player, new View(edit.panel(), "{}", Status.INVALID));
            return;
        }
        var board = part.controller();
        var computer = board == null ? null : RailDesktopApps.editable(board, player, edit.panel());
        if (computer == null) {
            PacketDistributor.sendToPlayer(player, new View(edit.panel(), "{}", Status.INVALID));
            return;
        }
        var console = DispatchConsole.of(computer).display(board.getBlockPos(), DispatchLayout.View.OPERATION);
        Status result;
        String stations = "", trains = "";
        try {
            var input = JsonParser.parseString(edit.json()).getAsJsonObject();
            if (edit.action().equals("track_preview")) {
                send(player, edit.panel(), console.trackPreview(player, input).toString(), Status.TRACK_PREVIEW);
                return;
            }
            stations = text(input, "stationQuery");
            trains = text(input, "trainQuery");
            // A search changes nothing; it only narrows the lists of a long network.
            result = edit.action().equals("query") ? Status.QUERY : console.editService(player, edit.revision(), edit.action(), input);
        } catch (RuntimeException invalid) {
            result = Status.INVALID;
        }
        var snapshot = console.serviceSettings(player, stations, trains);
        send(player, edit.panel(), snapshot == null ? "{}" : snapshot.toString(), result);
    }

    private static String text(com.google.gson.JsonObject input, String key) {
        var value = input.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
