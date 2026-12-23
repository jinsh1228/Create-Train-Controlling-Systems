package net.createtraincontrol.lcd.client;

import net.createtraincontrol.screen.client.ScreenContext;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.screen.client.ScreenCache;
import net.createtraincontrol.lcd.network.StationPayloads;
import net.createtraincontrol.lcd.train.StationTarget;

import java.util.LinkedHashMap;
import java.util.Map;

public final class StationDataClient {
    private static final boolean DOC_SHOTS = System.getProperty("createtraincontrol.docShots") != null;
    private static final Map<String, BoardState> BOARDS = new LinkedHashMap<>();
    private static Object level;
    private static long tick;
    private static int nextRequest;
    private static int catalogRequest;
    private static StationPayloads.Catalog catalog;

    private static final class BoardState {
        long seen;
        long requested = -20;
        long received = -1;
        String json = "null";
    }

    private StationDataClient() {}

    public static int requestCatalog(String filter, boolean byTag) {
        syncLevel();
        if (++nextRequest == 0) nextRequest++;
        catalogRequest = nextRequest;
        catalog = null;
        PacketDistributor.sendToServer(new StationPayloads.CatalogRequest(catalogRequest, filter, byTag));
        return catalogRequest;
    }

    public static StationPayloads.Catalog catalog() {
        return catalog;
    }

    public static void receiveCatalog(StationPayloads.Catalog payload) {
        syncLevel();
        if (catalogRequest != 0 && payload.request() == catalogRequest) catalog = payload;
    }

    public static void receiveBoard(StationPayloads.Board payload) {
        syncLevel();
        var state = BOARDS.get(payload.key());
        if (state == null || state.requested < 0) return;
        state.json = payload.json();
        state.received = tick;
    }

    public static ScreenContext context(DisplayContent content) {
        if (DOC_SHOTS) {
            var data = com.google.gson.JsonParser.parseString(content.data()).getAsJsonObject();
            if (data.has("docTrain") && data.get("docTrain").isJsonObject()) {
                return new ScreenContext("docTrain", data.get("docTrain").toString());
            }
            var sample = data.get("docStation");
            if (sample != null && sample.isJsonObject()) {
                return new ScreenContext("docStation", "null", sample.toString());
            }
        }
        syncLevel();
        if (level == null) return ScreenContext.NONE;
        var target = StationTarget.read(content.data());
        if (target == null || !target.configured()) return ScreenContext.NONE;
        var state = BOARDS.get(target.key());
        if (state == null) {
            if (BOARDS.size() >= ScreenCache.MAX_SCREENS) BOARDS.remove(BOARDS.keySet().iterator().next());
            state = new BoardState();
            BOARDS.put(target.key(), state);
        }
        state.seen = tick;
        String json = state.received < 0 || tick - state.received > 60 ? "null" : state.json;
        return new ScreenContext("station/" + target.key(), "null", json);
    }

    public static void tick() {
        syncLevel();
        if (level == null) return;
        tick++;
        BOARDS.entrySet().removeIf(entry -> tick - entry.getValue().seen > 60);
        for (var entry : BOARDS.entrySet()) {
            var state = entry.getValue();
            if (tick - state.seen > 20 || tick - state.requested < 20) continue;
            state.requested = tick;
            PacketDistributor.sendToServer(new StationPayloads.BoardRequest(entry.getKey()));
        }
    }

    private static void syncLevel() {
        var world = Minecraft.getInstance().level;
        if (level == world) return;
        clear();
        level = world;
    }

    public static void clear() {
        BOARDS.clear();
        catalog = null;
        catalogRequest = 0;
        tick = 0;
        level = null;
    }
}
