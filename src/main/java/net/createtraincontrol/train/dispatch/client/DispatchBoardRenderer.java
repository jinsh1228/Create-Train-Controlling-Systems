package net.createtraincontrol.train.dispatch.client;

import net.createtraincontrol.screen.client.ScreenClient;
import net.createtraincontrol.screen.client.ScreenContext;

import net.createtraincontrol.displayboard.client.BoardCanvas;

import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.lcd.client.TrainDataClient;
import net.createtraincontrol.lcd.client.TrainLcdClient;
import net.createtraincontrol.screen.client.NativeRenderer;
import net.createtraincontrol.screen.client.ScreenCache;
import net.createtraincontrol.train.dispatch.DispatchLayout;
import net.createtraincontrol.train.dispatch.DispatchPanel;
import net.createtraincontrol.train.dispatch.RailDesktopApps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;

/**
 * Shows the dispatch screen on a board. The painting is sent as a display list to the train LCD's HTML renderer, which
 * draws it with the same smooth Noto Sans JP text as the train LCDs; until that frame is ready, or where the renderer
 * is unavailable, the same painting is drawn directly with Minecraft's font. The pose has its origin at the
 * bottom-left corner of the board, Y up.
 */
final class DispatchBoardRenderer {
    private static final DisplayContent PAGE = new DisplayContent("create_train_controlling_systems:display_list", "{}");
    /** The frame around the screen that the board renderer leaves. */
    private static final float INSET = .035f;
    private static final Map<DisplayBoardBlockEntity, Cached> CACHE = new WeakHashMap<>();

    private record Cached(DispatchPanel panel, DispatchLayout.View view, int width, int height, boolean fresh, String language, String json) {}

    private static CompoundTag decodedFrom;
    private static DispatchPanel decoded;

    private DispatchBoardRenderer() {}

    /** The panel of a snapshot, decoded once per snapshot. */
    static DispatchPanel panel(CompoundTag snapshot) {
        if (snapshot != decodedFrom) {
            decoded = RailDesktopApps.panel(snapshot);
            decodedFrom = snapshot;
        }
        return decoded;
    }

    /** Draws a snapshot of a rail app ({@code RailDesktopApps}) on a board. */
    static void render(DisplayBoardBlockEntity board, CompoundTag snapshot, PoseStack pose, MultiBufferSource buffers) {
        var data = panel(snapshot);
        if (data == null) {
            return;
        }
        int width = board.width(), height = board.height();
        var view = RailDesktopApps.view(snapshot);
        var layout = new DispatchLayout(data, width, height, view);
        var mc = Minecraft.getInstance();
        boolean fresh = board.isVirtual() || mc.level == null || mc.level.getGameTime() - board.desktopTick() < 100;
        String language = mc.options.languageCode;
        var cached = CACHE.get(board);
        if (cached == null || !cached.panel.equals(data) || cached.view != view || cached.width != width || cached.height != height
                || cached.fresh != fresh || !cached.language.equals(language)) {
            cached = new Cached(data, view, width, height, fresh, language, displayList(layout, fresh));
            CACHE.put(board, cached);
        }
        String scope = "dispatch/" + (board.isVirtual() ? "virtual/" + System.identityHashCode(board) : board.getBlockPos().asLong());
        int scale = ScreenCache.scaleFor(mc.getWindow().getHeight(), NativeRenderer.HEIGHT);
        var texture = texture(scope, cached.json, width, height, scale);
        if (texture != null) {
            VertexConsumer v = buffers.getBuffer(RenderType.text(texture));
            float x0 = INSET, y0 = INSET, x1 = width - INSET, y1 = height - INSET, z = -.001f;
            v.addVertex(pose.last().pose(), x0, y0, z).setColor(-1).setUv(0, 1).setLight(LightTexture.FULL_BRIGHT);
            v.addVertex(pose.last().pose(), x1, y0, z).setColor(-1).setUv(1, 1).setLight(LightTexture.FULL_BRIGHT);
            v.addVertex(pose.last().pose(), x1, y1, z).setColor(-1).setUv(1, 0).setLight(LightTexture.FULL_BRIGHT);
            v.addVertex(pose.last().pose(), x0, y1, z).setColor(-1).setUv(0, 0).setLight(LightTexture.FULL_BRIGHT);
            return;
        }
        DispatchPainter.paint(new BoardCanvas.WorldCanvas(pose, buffers, height, INSET), layout, fresh);
    }

    /** The painting of a board of the layout's size as the JSON the {@code display_list} HTML screen draws. */
    static String displayList(DispatchLayout layout, boolean fresh) {
        float screenWidth = layout.width - 2 * INSET, screenHeight = layout.height - 2 * INSET;
        var viewport = ScreenCache.Viewport.of(true, screenWidth, screenHeight);
        var list = new BoardCanvas.ListCanvas(viewport.width() / screenWidth, viewport.height() / screenHeight, INSET);
        DispatchPainter.paint(list, layout, fresh);
        var json = new JsonObject();
        json.add("items", list.items());
        return json.toString();
    }

    /** The HTML frame of a display list on a board of the given size, or null until it is drawn. */
    static net.minecraft.resources.ResourceLocation texture(String scope, String json, int width, int height, int scale) {
        var context = new ScreenContext(scope, "null", "null", json);
        return ScreenClient.SCREENS.texture(PAGE, context, width - 2 * INSET, height - 2 * INSET, scale);
    }
}
