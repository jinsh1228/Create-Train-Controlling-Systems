package net.createtraincontrol.lcd.client;

import net.createtraincontrol.screen.client.ScreenContext;

import com.google.gson.JsonParser;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.lcd.network.TrainDataPayload;
import net.createtraincontrol.lcd.train.DisplayMount;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

public final class TrainDataClient {
    /** The context of one display of a train's LCD: the train data with the display's side and direction. */
    public static ScreenContext forDisplay(ScreenContext context, String side) {
        var train = JsonParser.parseString(context.json()).getAsJsonObject();
        train.add("display", DisplayMount.data(side, train.get("signedSpeedMps").getAsDouble()));
        return new ScreenContext(context.scope() + "/" + side, train.toString(), context.station());
    }

    private record Received(ScreenContext context, long tick) {}

    private static final Map<Integer, Received> TRAINS = new HashMap<>();
    private static final Map<LcdBlockEntity, Map<DisplayPanel, ScreenContext>> DISPLAYS = new IdentityHashMap<>();
    private static final Map<LcdBlockEntity, UUID> MOUNTED = new IdentityHashMap<>();
    private static Object level;

    private TrainDataClient() {}

    public static void receive(TrainDataPayload payload) {
        var world = Minecraft.getInstance().level;
        if (world == null) return;
        if (level != world) clear();
        level = world;
        if (!(world.getEntity(payload.entityId()) instanceof CarriageContraptionEntity entity)) return;
        var data = JsonParser.parseString(payload.json()).getAsJsonObject();
        if (entity.trainId == null
                || !entity.trainId.toString().equals(data.get("id").getAsString())) return;
        TRAINS.put(payload.entityId(), new Received(new ScreenContext(entity.getUUID().toString(), payload.json()), world.getGameTime()));
    }

    public static void tick() {
        var world = Minecraft.getInstance().level;
        if (level != world) clear();
        level = world;
        if (world == null || world.getGameTime() % 5 != 0) return;
        DISPLAYS.clear();
        MOUNTED.clear();
        TRAINS.entrySet().removeIf(entry -> world.getEntity(entry.getKey()) == null || world.getGameTime() - entry.getValue().tick > 60);
        for (var received : TRAINS.entrySet()) {
            if (!(world.getEntity(received.getKey()) instanceof CarriageContraptionEntity entity)) continue;
            if (!(entity.getContraption() instanceof CarriageContraption contraption)) continue;
            Map<String, ScreenContext> sides = new HashMap<>();
            for (var block : contraption.getBlocks().values()) {
                if (contraption.getBlockEntityClientSide(block.pos()) instanceof LcdBlockEntity lcd) {
                    Map<DisplayPanel, ScreenContext> panels = new IdentityHashMap<>();
                    for (var panel : lcd.panels()) {
                        Vec3 position = Vec3.atLowerCornerOf(block.pos()).add(LcdRenderer.panelOffset(panel,
                                lcd.getBlockState().getValue(LcdBlock.FACING), lcd.topThickness(), lcd.baseThickness()));
                        String side = DisplayMount.side(contraption.getAssemblyDirection(), position);
                        panels.put(panel, sides.computeIfAbsent(side, key -> forDisplay(received.getValue().context, key)));
                    }
                    DISPLAYS.put(lcd, panels);
                    MOUNTED.put(lcd, entity.trainId);
                }
            }
        }
    }

    public static ScreenContext context(LcdBlockEntity lcd) {
        return lcd.panels().isEmpty() ? ScreenContext.NONE : context(lcd, lcd.panels().getFirst());
    }

    public static ScreenContext context(LcdBlockEntity lcd, DisplayPanel panel) {
        var panels = DISPLAYS.get(lcd);
        ScreenContext train = panels == null ? ScreenContext.NONE : panels.getOrDefault(panel, ScreenContext.NONE);
        ScreenContext station = StationDataClient.context(panel.content());
        if (station.scope().isEmpty()) return train;
        if (train.scope().isEmpty()) return station;
        return new ScreenContext(train.scope() + "/" + station.scope(), train.json(), station.station());
    }

    /**
     * An LCD on a train runs on that train's auxiliaries, as the train monitor does: it is dark without catenary supply,
     * battery charge or a fuelled diesel. Placed LCDs and other contraptions are not metered and stay lit.
     */
    public static boolean powered(LcdBlockEntity lcd) {
        UUID train = MOUNTED.get(lcd);
        if (train == null || !TrainTraction.enabled()) {
            return true;
        }
        var view = TrainTraction.monitorView(train);
        return view != null && view.enabled() && view.powered();
    }

    public static void clear() {
        TRAINS.clear();
        DISPLAYS.clear();
        MOUNTED.clear();
        level = null;
    }
}
