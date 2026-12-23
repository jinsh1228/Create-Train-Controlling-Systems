package net.createtraincontrol.displayboard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.displayboard.ComputerApp;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Draws the control computer as a desktop operating system: wallpaper, desktop icons, a taskbar with a clock,
 * and a maximized window frame around the open app. Layout comes from {@link ComputerApp} so clicks match.
 */
final class ComputerDesktopRenderer {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("H:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final int TASKBAR = 0xff1c1f24;
    private static final int TASKBAR_EDGE = 0xff30353d;
    private static final int TASKBAR_HOVER = 0xff2c3139;
    private static final int TITLE_BAR = 0xff202124;
    private static final int ACCENT = 0xff4cc2ff;
    private static final ResourceLocation LOGO = CreateTrainControl.location("textures/gui/control_computer_logo.png");
    private static final ResourceLocation MARK = CreateTrainControl.location("textures/gui/control_computer_mark.png");
    private static final float LOGO_ASPECT = 1024f / 343;
    private static final float MARK_ASPECT = 256f / 194;
    private static final float Z_WALL = -.001f;
    private static final float Z_BLOOM = -.0015f;
    private static final float Z_PANEL = -.003f;
    private static final float Z_HOVER = -.0035f;
    private static final float Z_ICON = -.004f;
    private static final float Z_GLYPH = -.005f;
    private static final float Z_DETAIL = -.006f;
    private static final float Z_TEXT = -.009f;

    private ComputerDesktopRenderer() { }

    static void desktop(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        int w = board.width(), h = board.height();
        if (board.microcomputer()) {
            // A microcomputer has no desktop: without a usable app the screen explains how to choose one.
            notice(board, ComputerApp.label("micro.idle_title"), ComputerApp.label("micro.idle"), pose, buffers);
            return;
        }
        double[] aim = aim(board);
        wallpaper(buffers, pose, w, h);
        var v = buffers.getBuffer(RenderType.textBackground());
        int mask = board.computerApps();
        for (var app : ComputerApp.values()) {
            if (app == ComputerApp.HOME) {
                continue;
            }
            boolean available = (mask & app.mask()) != 0;
            float[] cell = block(app.desktopCell(w, h), w, h);
            if (available && aim != null && ComputerApp.inside(app.desktopCell(w, h), aim[0], aim[1])) {
                v = buffers.getBuffer(RenderType.textBackground());
                rect(v, pose, cell[0], cell[3], cell[2], cell[1], Z_HOVER, 0xff4d8fdc);
                outline(v, pose, cell[0], cell[3], cell[2], cell[1], .006f * h, Z_HOVER - .0002f, 0xff8fc0f2);
            }
            float size = Math.min(.105f * h, (cell[2] - cell[0]) * .75f);
            float cx = (cell[0] + cell[2]) / 2;
            float iconTop = cell[1] - .018f * h;
            icon(buffers, pose, app, cx, iconTop - size / 2, size, !available);
            float labelTop = iconTop - size - .012f * h;
            float labelWidth = (cell[2] - cell[0]) * .96f;
            text(app.title(), available ? 0xffffff : 0xc4ccd6, cx - labelWidth / 2, labelTop, labelWidth, .03f * h, .5f, true,
                pose, buffers);
            if (!available) {
                boolean needsCms = (app == ComputerApp.IMAGE || app == ComputerApp.VIDEO) && !net.createtraincontrol.displayboard.BoardMedia.available();
                text(ComputerApp.label(needsCms ? "cms_required" : "unavailable"), 0xffc98a, cx - labelWidth / 2, labelTop - .042f * h, labelWidth,
                    .03f * h, .5f, true, pose, buffers);
            }
        }
        taskbar(board, ComputerApp.HOME, aim, pose, buffers);
        if (mask == 0) {
            powerToast(w, h, pose, buffers);
        }
    }

    /** A screen registered beyond the computer's display slots: it waits until a slot is free. */
    static void standby(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        notice(board, ComputerApp.label("screen_standby"), ComputerApp.label("screen_standby_hint"), pose, buffers);
    }

    private static void notice(DisplayBoardBlockEntity board, Component title, Component hint, PoseStack pose, MultiBufferSource buffers) {
        int w = board.width(), h = board.height();
        // the wallpaper's own logo would sit on the title: a notice draws its logo above the text instead
        gradient(buffers.getBuffer(RenderType.textBackground()), pose, 0, 0, w, h, Z_WALL, 0xff2a73cf, 0xff4a9be8, 0xff1d4f9e, 0xff0b2559);
        float logoWidth = Math.min(w * .4f, h * .3f * LOGO_ASPECT), logoHeight = logoWidth / LOGO_ASPECT;
        float cx = w / 2f;
        BoardRenderer.quad(buffers.getBuffer(RenderType.text(LOGO)), pose, cx - logoWidth / 2, h * .62f,
            cx + logoWidth / 2, h * .62f + logoHeight, Z_BLOOM, true, 0xffeef4f8);
        text(title, 0xf2f4f7, w * .08f, h * .5f, w * .84f, h * .08f, .5f, false, pose, buffers);
        text(hint, 0xb8d2e3, w * .06f, h * .36f, w * .88f, h * .055f, .5f, false, pose, buffers);
    }

    static void logo(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        int w = board.width(), h = board.height();
        float logoWidth = Math.min(w * .7f, h * .5f * LOGO_ASPECT), logoHeight = logoWidth / LOGO_ASPECT;
        float cx = w / 2f, cy = h / 2f;
        BoardRenderer.quad(buffers.getBuffer(RenderType.text(LOGO)), pose, cx - logoWidth / 2, cy - logoHeight / 2,
            cx + logoWidth / 2, cy + logoHeight / 2, Z_BLOOM, true, 0xffeef4f8);
    }

    static void boot(DisplayBoardBlockEntity board, float partial, PoseStack pose, MultiBufferSource buffers) {
        int w = board.width(), h = board.height();
        float width = Math.min(w * .62f, h * .82f), height = width / LOGO_ASPECT;
        float cx = w / 2f, cy = h * .58f;
        BoardRenderer.quad(buffers.getBuffer(RenderType.text(LOGO)), pose, cx - width / 2, cy - height / 2,
            cx + width / 2, cy + height / 2, Z_BLOOM, true, 0xffeef4f8);
        text(ComputerApp.label("booting"), 0xb8d2e3, cx - width / 2, h * .37f, width, h * .058f, .5f, false, pose, buffers);
        float left = cx - width * .4f, right = cx + width * .4f, bottom = h * .268f, top = bottom + .012f * h;
        var vertices = buffers.getBuffer(RenderType.textBackground());
        rect(vertices, pose, left, bottom, right, top, Z_PANEL, 0xff28343f);
        rect(vertices, pose, left, bottom, left + (right - left) * board.bootProgress(partial), top, Z_HOVER, ACCENT);
    }

    private static final String[] START_KEYS = {"home", "start.all_apps", "start.running", "start.system", "shutdown", "restart"};

    static void startMenu(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        if (board.startPage() >= DisplayBoardBlockEntity.PAGE_APPS) {
            startPage(board, pose, buffers);
            return;
        }
        int w = board.width(), h = board.height();
        var cursor = aim(board);
        var menu = block(ComputerApp.startMenu(w, h), w, h);
        var vertices = buffers.getBuffer(RenderType.textBackground());
        var player = Minecraft.getInstance().player;
        boolean power = player != null && board.mayUsePower(player);
        // Keep the menu above the controls and text of the current app.
        pose.pushPose();
        pose.translate(0, 0, -.018);
        rect(vertices, pose, menu[0], menu[3], menu[2], menu[1], Z_PANEL, 0xff1a222b);
        outline(vertices, pose, menu[0], menu[3], menu[2], menu[1], .003f * h, Z_HOVER, 0xff54708a);
        for (int i = 0; i < ComputerApp.START_ENTRIES; i++) {
            var normal = ComputerApp.startMenuEntry(w, h, i);
            var entry = block(normal, w, h);
            boolean powerEntry = i >= 4, enabled = !powerEntry || power;
            boolean hover = enabled && cursor != null && ComputerApp.inside(normal, cursor[0], cursor[1]);
            vertices = buffers.getBuffer(RenderType.textBackground());
            rect(vertices, pose, entry[0], entry[3], entry[2], entry[1], Z_ICON, hover ? 0xff34495b : 0xff242f3a);
            float pad = (entry[2] - entry[0]) * .08f;
            Component label = i == 2 ? ComputerApp.label("start.running_count", board.appsUsed(), board.appSlots())
                : ComputerApp.label(START_KEYS[i]);
            int color = !enabled ? 0x7d8590 : powerEntry ? 0xffc2ac : 0xf0f6fa;
            text(label, color, entry[0] + pad, entry[1] - h * .019f, entry[2] - entry[0] - 2 * pad, h * .034f, 0, false, pose, buffers);
        }
        pose.popPose();
    }

    /** A page of the start menu: a title, rows with optional buttons, back, and the power action of a confirmation. */
    private static void startPage(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        int w = board.width(), h = board.height(), page = board.startPage();
        var cursor = aim(board);
        var normalPage = ComputerApp.startPage(w, h);
        var panel = block(normalPage, w, h);
        pose.pushPose();
        pose.translate(0, 0, -.018);
        var v = buffers.getBuffer(RenderType.textBackground());
        rect(v, pose, panel[0], panel[3], panel[2], panel[1], Z_PANEL, 0xf01a222b);
        outline(v, pose, panel[0], panel[3], panel[2], panel[1], .003f * h, Z_HOVER, 0xff54708a);
        String titleKey = switch (page) {
            case DisplayBoardBlockEntity.PAGE_APPS -> "start.all_apps";
            case DisplayBoardBlockEntity.PAGE_RUNNING -> "start.running";
            case DisplayBoardBlockEntity.PAGE_SYSTEM -> "start.system";
            case DisplayBoardBlockEntity.PAGE_SHUTDOWN -> "shutdown";
            default -> "restart";
        };
        float inset = (panel[2] - panel[0]) * .04f;
        text(ComputerApp.label(titleKey), 0xf2f4f7, panel[0] + inset, panel[1] - .025f * h, panel[2] - panel[0] - 2 * inset, .045f * h, 0,
            false, pose, buffers);
        var rows = board.startRows();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            var cell = block(ComputerApp.startPageRow(w, h, i), w, h);
            float rowHeight = cell[1] - cell[3];
            float textWidth = (cell[2] - cell[0]) * (row.button() == null ? 1 : .74f);
            text(row.text(), 0xdfe7ee, cell[0], cell[1] - rowHeight * .28f, textWidth, rowHeight * .5f, 0, false, pose, buffers);
            if (row.button() != null) {
                var normal = ComputerApp.startPageButton(w, h, i);
                button(board, normal, row.button(), row.enabled(), row.danger(), cursor, pose, buffers);
            }
        }
        button(board, ComputerApp.startPageBack(w, h), ComputerApp.label("start.back"), true, false, cursor, pose, buffers);
        if (page == DisplayBoardBlockEntity.PAGE_SHUTDOWN || page == DisplayBoardBlockEntity.PAGE_RESTART) {
            var player = Minecraft.getInstance().player;
            button(board, ComputerApp.startPageAction(w, h), ComputerApp.label(page == DisplayBoardBlockEntity.PAGE_SHUTDOWN ? "shutdown" : "restart"),
                player != null && board.mayUsePower(player), true, cursor, pose, buffers);
        }
        pose.popPose();
    }

    private static void button(DisplayBoardBlockEntity board, float[] normal, Component label, boolean enabled, boolean danger,
                               double[] cursor, PoseStack pose, MultiBufferSource buffers) {
        int w = board.width(), h = board.height();
        var cell = block(normal, w, h);
        boolean hover = enabled && cursor != null && ComputerApp.inside(normal, cursor[0], cursor[1]);
        int fill = !enabled ? 0xff2a3038 : danger ? (hover ? 0xffa83a2c : 0xff7d2b22) : hover ? 0xff34495b : 0xff28415a;
        var v = buffers.getBuffer(RenderType.textBackground());
        rect(v, pose, cell[0], cell[3], cell[2], cell[1], Z_ICON, fill);
        float height = cell[1] - cell[3], pad = (cell[2] - cell[0]) * .06f;
        text(label, enabled ? 0xf2f4f7 : 0x7d8590, cell[0] + pad, cell[1] - height * .22f, cell[2] - cell[0] - 2 * pad, height * .56f, .5f,
            false, pose, buffers);
    }

    static void window(DisplayBoardBlockEntity board, PoseStack pose, MultiBufferSource buffers) {
        int w = board.width(), h = board.height();
        double[] aim = aim(board);
        var app = board.visibleComputerApp();
        var v = buffers.getBuffer(RenderType.textBackground());
        float top = h, bottom = (1 - ComputerApp.TITLE) * h;
        rect(v, pose, 0, bottom, w, top, Z_PANEL, TITLE_BAR);
        rect(v, pose, 0, bottom - .004f * h, w, bottom, Z_PANEL, 0xff2e3138);
        float title = ComputerApp.TITLE * h;
        float iconSize = title * .5f;
        icon(buffers, pose, app, .018f * h + iconSize / 2, (top + bottom) / 2, iconSize, false);
        // A microcomputer's window without an app of the desktop is its information display.
        var name = board.microcomputer() && app == ComputerApp.HOME ? ComputerApp.label("info") : app.title();
        text(name, 0xf2f4f7, .03f * h + iconSize, top - title * .3f, w * .55f, title * .42f, 0, false, pose, buffers);
        if (board.microcomputer()) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            float[] normal = ComputerApp.titleButton(i, w, h);
            float[] button = block(normal, w, h);
            boolean hover = aim != null && ComputerApp.inside(normal, aim[0], aim[1]);
            v = buffers.getBuffer(RenderType.textBackground());
            if (hover) {
                rect(v, pose, button[0], button[3], button[2], button[1], Z_HOVER, i == 0 ? 0xffc42b1c : 0xff34373e);
            }
            float cx = (button[0] + button[2]) / 2, cy = (button[1] + button[3]) / 2, g = title * .17f, t = Math.max(.004f, title * .035f);
            int color = 0xfff2f4f7;
            switch (i) {
                case 0 -> {
                    line(v, pose, cx - g, cy - g, cx + g, cy + g, t, Z_GLYPH, color);
                    line(v, pose, cx - g, cy + g, cx + g, cy - g, t, Z_GLYPH, color);
                }
                case 1 -> {
                    float s = g * .85f, o = g * .3f;
                    outline(v, pose, cx - s, cy - s - o / 2, cx + s - o, cy + s - o - o / 2, t, Z_GLYPH, color);
                    rect(v, pose, cx - s + o, cy + s - o / 2, cx + s, cy + s - o / 2 + t, Z_GLYPH, color);
                    rect(v, pose, cx + s - t, cy - s + o / 2, cx + s, cy + s - o / 2 + t, Z_GLYPH, color);
                }
                default -> rect(v, pose, cx - g, cy - t / 2, cx + g, cy + t / 2, Z_GLYPH, color);
            }
        }
        taskbar(board, app, aim, pose, buffers);
    }

    private static void wallpaper(MultiBufferSource buffers, PoseStack pose, int w, int h) {
        var v = buffers.getBuffer(RenderType.textBackground());
        gradient(v, pose, 0, 0, w, h, Z_WALL, 0xff2a73cf, 0xff4a9be8, 0xff1d4f9e, 0xff0b2559);
        float desktopBottom = ComputerApp.TASKBAR * h, desktopHeight = h - desktopBottom;
        float iconsRight = ComputerApp.desktopRight(w, h) * w;
        float logoWidth = Math.min(Math.min(.55f * w, w - iconsRight - .12f * h), desktopHeight * .42f * LOGO_ASPECT);
        if (logoWidth <= 0) {
            return;
        }
        float logoHeight = logoWidth / LOGO_ASPECT;
        float cx = Math.max(w / 2f, iconsRight + .06f * h + logoWidth / 2), cy = desktopBottom + desktopHeight * .52f;
        BoardRenderer.quad(buffers.getBuffer(RenderType.text(LOGO)), pose, cx - logoWidth / 2, cy - logoHeight / 2,
            cx + logoWidth / 2, cy + logoHeight / 2, Z_BLOOM, true, 0xfff4f9ff);
    }

    private static void taskbar(DisplayBoardBlockEntity board, ComputerApp active, double[] aim, PoseStack pose,
                                MultiBufferSource buffers) {
        int w = board.width(), h = board.height();
        int mask = board.computerApps();
        float height = ComputerApp.TASKBAR * h;
        var v = buffers.getBuffer(RenderType.textBackground());
        rect(v, pose, 0, 0, w, height, Z_PANEL, TASKBAR);
        rect(v, pose, 0, height - .004f * h, w, height, Z_PANEL - .0002f, TASKBAR_EDGE);
        for (var app : ComputerApp.values()) {
            float[] normal = app.taskbarSlot(w, h);
            float[] slot = block(normal, w, h);
            boolean available = app == ComputerApp.HOME || (mask & app.mask()) != 0;
            boolean hover = available && aim != null && ComputerApp.inside(normal, aim[0], aim[1]);
            float slotWidth = slot[2] - slot[0];
            float pad = Math.min(height * .1f, slotWidth * .1f);
            v = buffers.getBuffer(RenderType.textBackground());
            if (hover || app == active && app != ComputerApp.HOME || app == ComputerApp.HOME && board.startMenuOpen()) {
                rect(v, pose, slot[0] + pad, slot[3] + pad, slot[2] - pad, slot[1] - pad, Z_HOVER, hover ? 0xff353b45 : TASKBAR_HOVER);
            }
            float cx = (slot[0] + slot[2]) / 2, cy = (slot[1] + slot[3]) / 2 + height * .04f;
            float size = Math.min(height * .52f, slotWidth * .67f);
            if (app == ComputerApp.HOME) {
                startMark(buffers, pose, cx, cy, size);
            } else {
                icon(buffers, pose, app, cx, cy, size, !available);
            }
            if (app == active && app != ComputerApp.HOME) {
                v = buffers.getBuffer(RenderType.textBackground());
                float pill = (slot[2] - slot[0]) * .2f;
                rect(v, pose, cx - pill, slot[3] + pad * .9f, cx + pill, slot[3] + pad * .9f + height * .06f, Z_DETAIL, ACCENT);
            }
        }
        float slotsRight = ComputerApp.values()[ComputerApp.taskbarSlots() - 1].taskbarSlot(w, h)[2] * w;
        var now = LocalDateTime.now();
        float clockRight = w - .02f * h, clockWidth = Math.min(.22f * h, clockRight - slotsRight - .01f * h);
        if (clockWidth <= 0) {
            return;
        }
        text(Component.literal(now.format(CLOCK)), 0xf2f4f7, clockRight - clockWidth, height * .86f, clockWidth, height * .3f, 1, false,
            pose, buffers);
        text(Component.literal(now.format(DATE)), 0xf2f4f7, clockRight - clockWidth, height * .44f, clockWidth, height * .3f, 1, false,
            pose, buffers);
        float trayX = clockRight - Math.min(clockWidth, height * 2.1f) - height * .45f, trayY = height * .5f, s = height * .17f;
        float chevron = trayX - height * .5f, t = Math.max(.004f, height * .045f);
        if (chevron - s < slotsRight) {
            return;
        }
        v = buffers.getBuffer(RenderType.textBackground());
        polygon(v, pose, Z_GLYPH, trayX + s * .25f, trayY + s, 0xfff2f4f7, trayX - s * .55f, trayY - s * .05f, 0xfff2f4f7,
            trayX + s * .05f, trayY - s * .05f, 0xfff2f4f7, trayX + s * .05f, trayY - s * .05f, 0xfff2f4f7);
        polygon(v, pose, Z_GLYPH, trayX - s * .05f, trayY + s * .05f, 0xfff2f4f7, trayX + s * .55f, trayY + s * .05f, 0xfff2f4f7,
            trayX - s * .25f, trayY - s, 0xfff2f4f7, trayX - s * .25f, trayY - s, 0xfff2f4f7);
        line(v, pose, chevron - s * .6f, trayY - s * .3f, chevron, trayY + s * .3f, t, Z_GLYPH, 0xffd5d9df);
        line(v, pose, chevron, trayY + s * .3f, chevron + s * .6f, trayY - s * .3f, t, Z_GLYPH, 0xffd5d9df);
    }

    private static void powerToast(int w, int h, PoseStack pose, MultiBufferSource buffers) {
        float width = Math.min(w * .9f, 1.15f * h), height = .21f * h;
        float right = w - .02f * h, bottom = ComputerApp.TASKBAR * h + .025f * h;
        float left = right - width, top = bottom + height;
        var v = buffers.getBuffer(RenderType.textBackground());
        rect(v, pose, left, bottom, right, top, Z_PANEL, 0xff26292f);
        outline(v, pose, left, bottom, right, top, .004f * h, Z_HOVER, 0xff3c414a);
        float mark = height * .32f;
        startMark(buffers, pose, left + height * .3f, top - height * .3f, mark);
        float textLeft = left + height * .55f, textWidth = right - textLeft - height * .12f;
        text(ComputerApp.label("title"), 0xffffff, textLeft, top - height * .14f, textWidth, height * .2f, 0, false, pose, buffers);
        text(ComputerApp.label("power"), 0xffd29a, textLeft, top - height * .55f, textWidth, height * .17f, 0, false, pose, buffers);
    }

    /** The mark used as the start button. */
    static void startMark(MultiBufferSource buffers, PoseStack pose, float cx, float cy, float size) {
        float width = size * 1.15f, height = width / MARK_ASPECT;
        BoardRenderer.quad(buffers.getBuffer(RenderType.text(MARK)), pose, cx - width / 2, cy - height / 2,
            cx + width / 2, cy + height / 2, Z_GLYPH, true, 0xff6ccbff);
    }

    static void icon(MultiBufferSource buffers, PoseStack pose, ComputerApp app, float cx, float cy, float size, boolean dim) {
        if (app == ComputerApp.HOME) {
            startMark(buffers, pose, cx, cy, size);
            return;
        }
        var v = buffers.getBuffer(RenderType.textBackground());
        int top, bottom;
        var addon = DesktopAppClient.renderer(app);
        if (addon != null) {
            top = addon.iconTop();
            bottom = addon.iconBottom();
        } else if (app == ComputerApp.IMAGE) {
            top = 0xffef6f9c;
            bottom = 0xffb8325f;
        } else if (app == ComputerApp.VIDEO) {
            top = 0xffef5350;
            bottom = 0xffa82224;
        } else {
            top = 0xff2fcde2;
            bottom = 0xff0f7ea6;
        }
        if (dim) {
            top = gray(top);
            bottom = gray(bottom);
        }
        float r = size / 2, corner = size * .2f;
        float x0 = cx - r, x1 = cx + r, y0 = cy - r, y1 = cy + r;
        int upper = mix(top, bottom, corner / size), lower = mix(top, bottom, 1 - corner / size);
        gradientRows(v, pose, x0, y0 + corner, x1, y1 - corner, Z_ICON, lower, upper);
        gradientRows(v, pose, x0 + corner, y1 - corner, x1 - corner, y1, Z_ICON, upper, top);
        gradientRows(v, pose, x0 + corner, y0, x1 - corner, y0 + corner, Z_ICON, bottom, lower);
        polygon(v, pose, Z_ICON, x0, y1 - corner, upper, x0 + corner, y1 - corner, upper, x0 + corner, y1, top, x0 + corner, y1, top);
        polygon(v, pose, Z_ICON, x1 - corner, y1 - corner, upper, x1, y1 - corner, upper, x1 - corner, y1, top, x1 - corner, y1, top);
        polygon(v, pose, Z_ICON, x0, y0 + corner, lower, x0 + corner, y0, bottom, x0 + corner, y0 + corner, lower, x0 + corner, y0 + corner, lower);
        polygon(v, pose, Z_ICON, x1 - corner, y0, bottom, x1, y0 + corner, lower, x1 - corner, y0 + corner, lower, x1 - corner, y0 + corner, lower);
        int white = dim ? 0xffd8dce2 : 0xffffffff;
        float t = Math.max(.003f, size * .07f);
        if (addon != null) {
            addon.glyph(new Glyph(v, pose, cx, cy, r, t, dim, white));
        } else if (app == ComputerApp.IMAGE) {
            outline(v, pose, cx - r * .6f, cy - r * .48f, cx + r * .6f, cy + r * .48f, t, Z_GLYPH, white);
            polygon(v, pose, Z_GLYPH, cx - r * .5f, cy - r * .38f, white, cx + r * .05f, cy - r * .38f, white,
                cx - r * .2f, cy + r * .12f, white, cx - r * .2f, cy + r * .12f, white);
            polygon(v, pose, Z_GLYPH, cx - r * .1f, cy - r * .38f, white, cx + r * .5f, cy - r * .38f, white,
                cx + r * .22f, cy, white, cx + r * .22f, cy, white);
            float sun = t * 1.4f;
            rect(v, pose, cx + r * .3f - sun, cy + r * .22f - sun, cx + r * .3f + sun, cy + r * .22f + sun, Z_DETAIL,
                dim ? 0xffb8bec6 : 0xffffe066);
        } else if (app == ComputerApp.VIDEO) {
            polygon(v, pose, Z_GLYPH, cx - r * .3f, cy - r * .45f, white, cx + r * .5f, cy, white,
                cx - r * .3f, cy + r * .45f, white, cx - r * .3f, cy + r * .45f, white);
        }
    }

    private record Glyph(VertexConsumer v, PoseStack pose, float cx, float cy, float r, float t, boolean dim, int white)
            implements net.createtraincontrol.computer.client.DesktopAppRenderers.Icon {
        @Override
        public void rect(float x0, float y0, float x1, float y1, boolean detail, int argb) {
            ComputerDesktopRenderer.rect(v, pose, x0, y0, x1, y1, detail ? Z_DETAIL : Z_GLYPH, argb);
        }
    }

    static double[] aim(DisplayBoardBlockEntity board) {
        var mc = Minecraft.getInstance();
        if (board.isVirtual() || mc.level == null || !(mc.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != board.facing()
                || !(mc.level.getBlockEntity(hit.getBlockPos()) instanceof DisplayBoardBlockEntity tile)) {
            return null;
        }
        var controller = tile.controller();
        if (controller == null || !controller.getBlockPos().equals(board.getBlockPos())) {
            return null;
        }
        return board.screenPoint(hit.getLocation());
    }

    /** Converts a normalized top-left rectangle to board units: {left, top, right, bottom} with y up. */
    private static float[] block(float[] normal, int w, int h) {
        return new float[] {normal[0] * w, (1 - normal[1]) * h, normal[2] * w, (1 - normal[3]) * h};
    }

    static void text(Component value, int color, float x, float top, float maxWidth, float maxHeight, float align,
                             boolean shadow, PoseStack pose, MultiBufferSource buffers) {
        Font font = Minecraft.getInstance().font;
        var glyphs = BoardRenderer.smoothText(value);
        int width = Math.max(1, font.width(glyphs));
        float scale = Math.min(maxHeight / 9, maxWidth / width);
        pose.pushPose();
        pose.translate(x + (maxWidth - width * scale) * align, top, Z_TEXT);
        pose.scale(scale, -scale, -scale);
        font.drawInBatch(glyphs, 0, 0, color, shadow, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    static void rect(VertexConsumer v, PoseStack pose, float x0, float y0, float x1, float y1, float z, int color) {
        BoardRenderer.quad(v, pose, x0, y0, x1, y1, z, false, color);
    }

    static void gradientRows(VertexConsumer v, PoseStack pose, float x0, float y0, float x1, float y1, float z, int bottom, int top) {
        gradient(v, pose, x0, y0, x1, y1, z, bottom, bottom, top, top);
    }

    private static void gradient(VertexConsumer v, PoseStack pose, float x0, float y0, float x1, float y1, float z,
                                 int bottomLeft, int bottomRight, int topRight, int topLeft) {
        polygon(v, pose, z, x0, y0, bottomLeft, x1, y0, bottomRight, x1, y1, topRight, x0, y1, topLeft);
    }

    static void outline(VertexConsumer v, PoseStack pose, float x0, float y0, float x1, float y1, float t, float z, int color) {
        rect(v, pose, x0, y0, x1, y0 + t, z, color);
        rect(v, pose, x0, y1 - t, x1, y1, z, color);
        rect(v, pose, x0, y0 + t, x0 + t, y1 - t, z, color);
        rect(v, pose, x1 - t, y0 + t, x1, y1 - t, z, color);
    }

    static void line(VertexConsumer v, PoseStack pose, float x0, float y0, float x1, float y1, float t, float z, int color) {
        float dx = x1 - x0, dy = y1 - y0, length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length <= 0) {
            return;
        }
        float nx = -dy / length * t / 2, ny = dx / length * t / 2;
        float ex = dx / length * t / 2, ey = dy / length * t / 2;
        polygon(v, pose, z, x0 - nx - ex, y0 - ny - ey, color, x1 - nx + ex, y1 - ny + ey, color,
            x1 + nx + ex, y1 + ny + ey, color, x0 + nx - ex, y0 + ny - ey, color);
    }

    /** Counter-clockwise quad with a color per corner; repeat a corner to draw a triangle. */
    static void polygon(VertexConsumer v, PoseStack pose, float z, float ax, float ay, int a, float bx, float by, int b,
                                float cx, float cy, int c, float dx, float dy, int d) {
        float area = (ax * by - bx * ay) + (bx * cy - cx * by) + (cx * dy - dx * cy) + (dx * ay - ax * dy);
        if (area >= 0) {
            corner(v, pose, ax, ay, z, a);
            corner(v, pose, bx, by, z, b);
            corner(v, pose, cx, cy, z, c);
            corner(v, pose, dx, dy, z, d);
        } else {
            corner(v, pose, dx, dy, z, d);
            corner(v, pose, cx, cy, z, c);
            corner(v, pose, bx, by, z, b);
            corner(v, pose, ax, ay, z, a);
        }
    }

    private static void corner(VertexConsumer v, PoseStack pose, float x, float y, float z, int color) {
        v.addVertex(pose.last().pose(), x, y, z).setColor(color).setLight(LightTexture.FULL_BRIGHT);
    }

    private static int mix(int from, int to, float amount) {
        float t = Math.max(0, Math.min(1, amount));
        int result = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = from >>> shift & 0xff, b = to >>> shift & 0xff;
            result |= Math.round(a + (b - a) * t) << shift;
        }
        return result;
    }

    private static int gray(int color) {
        int r = color >> 16 & 0xff, g = color >> 8 & 0xff, b = color & 0xff;
        int y = (r * 3 + g * 6 + b) / 10;
        return mix(color & 0xff000000 | y << 16 | y << 8 | y, 0xff5a6270, .45f);
    }
}
