package net.createtraincontrol.displayboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.createtraincontrol.compat.electro.ElectricalInput;
import net.createtraincontrol.compat.electro.ResistiveLoad;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.computer.DesktopApps;
import net.createtraincontrol.computer.ComputerSlots;
import net.createtraincontrol.computer.Computers;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.computer.MicrocomputerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;

public class DisplayBoardBlockEntity extends SmartBlockEntity implements ResistiveLoad, IHaveGoggleInformation {
    public static final double NOMINAL_VOLTS = 120, WATTS_PER_PANEL = 20;
    public static final int ROWS_PER_PANEL = 4, COLUMNS_PER_PANEL = 16;
    /** The ordinary board shows a logo until a control computer is linked. */
    public static final int LOGO = 0, IMAGE = 1, VIDEO = 2, DESKTOP_APP = 4;
    public static final int COMPUTER_HOME = 6, COMPUTER_BOOT = 9, COMPUTER_OFF = 10, MICRO = 11;
    /** Registered, but the computer has no display slot left for this screen. */
    public static final int SCREEN_STANDBY = 12;
    /** The information display of a microcomputer. */
    private MicroBoard.View microView;
    /** The microcomputer inside a micro power board; null for the other boards. It lives in this block entity, not in the world. */
    private MicrocomputerEntity builtIn;
    /** The computer this screen is registered with by the info link tool, as an offset from this controller. */
    private BlockPos computerOffset;
    private boolean microcomputer, screenStandby;
    private final ElectricalInput input = new ElectricalInput();
    private BlockPos controllerPos;
    private long structureTick = Long.MIN_VALUE;
    public static final int MAX_URL = 2048;
    /** Client hook: reads the clipboard and sends it as the address of the open media app. */
    public static java.util.function.BiConsumer<DisplayBoardBlockEntity, BlockPos> pasteHandler = (board, panel) -> { };
    /** Client hook: a right-click on an add-on desktop app, before the server receives it. */
    public static DesktopClick desktopClickHandler = (board, panel, hit, sneaking) -> { };

    public interface DesktopClick {
        void click(DisplayBoardBlockEntity board, BlockPos panel, BlockHitResult hit, boolean sneaking);
    }
    private int width = 1, height = 1;
    /** Whether the screen this panel belongs to has a power board; synced, for the goggles. */
    private boolean fed;
    private String imageUrl = "", videoUrl = "";
    /** Media app shown by the linked computer: LOGO for none, IMAGE or VIDEO. Synced to clients. */
    private int mediaMode = LOGO;
    private boolean powered, paused, computerCheckDue;
    private double watts, volts;
    /** The add-on desktop app on the screen and its last snapshot ({@link DesktopApps}). */
    private ComputerApp desktopApp;
    private CompoundTag desktopData;
    private long desktopTick;
    private boolean computerLinked, computerOff;
    /** Start menu pages: closed, the menu, all apps, running apps, system information, and the two power confirmations. */
    public static final int PAGE_NONE = 0, PAGE_MENU = 1, PAGE_APPS = 2, PAGE_RUNNING = 3, PAGE_SYSTEM = 4, PAGE_SHUTDOWN = 5,
        PAGE_RESTART = 6;
    private int startPage;
    private List<StartRow> startRows = List.of();
    private int appsUsed, appSlots;
    private java.util.UUID powerOwner;
    /** Server: the app this screen holds open and takes app slots for, and when it was opened (the last opened close first). */
    private ComputerApp openApp = ComputerApp.HOME;
    private long appOpenedAt;

    /** One line of a start menu page: a text, and a button when {@code button} is not null. */
    public record StartRow(Component text, Component button, boolean enabled, boolean danger, String action) {
        CompoundTag save(HolderLookup.Provider lookup) {
            var tag = new CompoundTag();
            tag.putString("Text", Component.Serializer.toJson(text, lookup));
            if (button != null) {
                tag.putString("Button", Component.Serializer.toJson(button, lookup));
            }
            tag.putBoolean("Enabled", enabled);
            tag.putBoolean("Danger", danger);
            tag.putString("Action", action);
            return tag;
        }

        static StartRow load(CompoundTag tag, HolderLookup.Provider lookup) {
            var text = Component.Serializer.fromJson(tag.getString("Text"), lookup);
            var button = tag.contains("Button") ? Component.Serializer.fromJson(tag.getString("Button"), lookup) : null;
            return new StartRow(text == null ? Component.empty() : text, button, tag.getBoolean("Enabled"), tag.getBoolean("Danger"),
                tag.getString("Action"));
        }
    }
    private long bootSince = -1;
    private int computerApps;
    private ComputerApp computerApp = ComputerApp.HOME;

    public boolean computerLinked() {
        return computerLinked;
    }

    public int computerApps() {
        return computerApps;
    }

    public boolean startMenuOpen() {
        return startPage != PAGE_NONE;
    }

    public int startPage() {
        return startPage;
    }

    public List<StartRow> startRows() {
        return startRows;
    }
    /** App slots in use and available on the linked computer, as the start menu shows them. */
    public int appsUsed() {
        return appsUsed;
    }

    public int appSlots() {
        return appSlots;
    }

    /** Whether this player may use the power entries of the start menu: the computer's owner or an operator. */
    public boolean mayUsePower(Player player) {
        return player.hasPermissions(2) || player.getUUID().equals(powerOwner);
    }

    /** Server: app slots this screen's open app takes; 0 on the desktop. */
    public int openAppCost() {
        if (openApp == ComputerApp.HOME) {
            return 0;
        }
        var addon = DesktopApps.get(openApp);
        if (addon != null) {
            return Math.max(1, addon.slotCost());
        }
        return 1;
    }

    public Component openAppTitle() {
        return openApp.title();
    }

    public long appOpenedAt() {
        return appOpenedAt;
    }

    /** Server: closes the open app, as its close button or the running apps list does. */
    public void closeOpenApp() {
        if (computerApp != ComputerApp.HOME || openApp != ComputerApp.HOME) {
            computerApp = ComputerApp.HOME;
            setChanged();
            checkComputerLink();
        }
    }

    private int appCost(ComputerApp app) {
        if (app == ComputerApp.HOME) {
            return 0;
        }
        var addon = DesktopApps.get(app);
        return addon != null ? Math.max(1, addon.slotCost()) : 1;
    }

    /**
     * Server: opens an app on this screen when the app slots allow it. A full computer refuses with a message and closes nothing.
     * Returns false when refused.
     */
    private boolean openWithinSlots(Player player, ControlComputerEntity computer, ComputerApp next) {
        if (next == computerApp) {
            return true;
        }
        if (next != ComputerApp.HOME && !computer.isMicrocomputer()) {
            int used = ComputerSlots.appsUsed(computer), slots = ComputerSlots.appSlots(computer);
            if (used - openAppCost() + appCost(next) > slots) {
                player.displayClientMessage(net.createtraincontrol.computer.ComputerPower.appSlotsFull(used, slots), true);
                return false;
            }
        }
        computerApp = next;
        setChanged();
        checkComputerLink();
        return true;
    }

    public float bootProgress(float partial) {
        return bootSince < 0 || level == null ? 0
            : Math.clamp((level.getGameTime() - bootSince + partial) / ControlComputerEntity.BOOT_TICKS, 0, 1);
    }

    /** Ponder preview of the desktop with the start menu open, showing {@code used} of {@code slots} app slots. */
    public void previewStartMenuForPonder(int width, int height, int used, int slots) {
        previewComputerForPonder(width, height);
        startPage = PAGE_MENU;
        appsUsed = used;
        appSlots = slots;
    }

    /** Preview of a start menu page with its rows, for screenshots of the documentation. */
    public void previewStartPage(int width, int height, int page, List<StartRow> rows, int used, int slots) {
        previewStartMenuForPonder(width, height, used, slots);
        startPage = page;
        startRows = List.copyOf(rows);
    }

    /** Ponder preview of a switched-off computer: the screen is dark. */
    public void previewComputerOffForPonder(int width, int height) {
        previewComputerForPonder(width, height);
        computerOff = true;
    }

    public void previewComputerForPonder(int width, int height) {
        previewForPonder(width, height, true);
        computerLinked = true;
        computerOff = false;
        startPage = PAGE_NONE;
        bootSince = -1;
        mediaMode = LOGO;
        desktopApp = null;
        desktopData = null;
        computerApps = ComputerApp.IMAGE.mask() | ComputerApp.VIDEO.mask();
        for (var app : ComputerApp.values()) {
            if (DesktopApps.get(app) != null) {
                computerApps |= app.mask();
            }
        }
    }

    /**
     * The microcomputer built into this board, or null unless this is a micro power board. It is not a block entity of its own: this
     * board saves it, ticks it and lends it the CEE power its terminals receive.
     */
    public MicrocomputerEntity builtInComputer() {
        if (DisplayBoardBlock.kindOf(getBlockState()) != DisplayBoardBlock.Kind.MICRO) {
            return null;
        }
        if (builtIn == null) {
            builtIn = new MicrocomputerEntity(worldPosition, getBlockState());
        }
        if (level != null && builtIn.getLevel() != level) {
            builtIn.setLevel(level);
        }
        if (builtIn.getBlockState() != getBlockState()) {
            builtIn.setBlockState(getBlockState());
        }
        return builtIn;
    }

    /** Whether this screen runs on a microcomputer built into a micro power board: it cannot be registered elsewhere or unregistered. */
    public boolean builtInLinked() {
        var pos = registeredComputer();
        return pos != null && level != null && level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity host
            && host.builtInComputer() != null;
    }

    /**
     * Server: this screen is the display of the microcomputer built into {@code host}, a micro power board of the same rectangle.
     * Called when the rectangle is rebuilt and about once a second by the host, so a screen that was registered before, moved or
     * extended is registered again without the info link tool.
     */
    void linkBuiltIn(DisplayBoardBlockEntity host) {
        var computer = host.builtInComputer();
        if (!isController() || level == null || level.isClientSide || computer == null) {
            return;
        }
        var offset = host.getBlockPos().subtract(worldPosition).immutable();
        if (offset.equals(computerOffset) && computer.holdsScreen(worldPosition)) {
            return;
        }
        var current = computer();
        if (current != null && current != computer) {
            current.removeScreen(worldPosition);
        }
        computer.pruneScreens();
        if (!computer.holdsScreen(worldPosition) && !computer.addScreen(worldPosition)) {
            return;
        }
        computerOffset = offset;
        computerApp = ComputerApp.HOME;
        startPage = PAGE_NONE;
        setChanged();
        checkComputerLink();
    }

    /** The computer this screen is registered with, or null; read on the server, whether or not that computer still lists it. */
    public BlockPos registeredComputer() {
        return computerOffset == null ? null : worldPosition.offset(computerOffset);
    }

    /** Server: registers this screen with a computer; the info link tool checks the range, the slots and the player first. */
    public boolean registerWith(ControlComputerEntity computer) {
        if (!isController() || level == null || level.isClientSide || computer() != null || !computer.addScreen(worldPosition)) {
            return false;
        }
        computerOffset = computer.getBlockPos().subtract(worldPosition).immutable();
        computerApp = ComputerApp.HOME;
        startPage = PAGE_NONE;
        setChanged();
        checkComputerLink();
        return true;
    }

    /** Server: removes the registration of this screen. */
    public void unregister() {
        if (builtInLinked()) {
            return;
        }
        var computer = computer();
        if (computer != null) {
            computer.removeScreen(worldPosition);
        }
        if (computerOffset != null) {
            computerOffset = null;
            setChanged();
            checkComputerLink();
        }
    }

    private ControlComputerEntity computer() {
        if (computerOffset == null || !isController() || level == null) {
            return null;
        }
        var computer = Computers.at(level, worldPosition.offset(computerOffset));
        return computer != null && (computer.isCommonComputer() || computer.isMicrocomputer()) && computer.holdsScreen(worldPosition) ? computer : null;
    }

    /** Whether the linked computer is a microcomputer, which shows one app and no desktop. */
    public boolean microcomputer() {
        return microcomputer;
    }

    /** Server: reads the linked computer again and sends what changed. */
    public void refreshComputer() {
        checkComputerLink();
    }

    private void checkComputerLink() {
        var computer = computer();
        boolean linked = computer != null;
        if (!linked && !computerLinked) {
            return;
        }
        int apps = 0;
        boolean micro = linked && computer.isMicrocomputer();
        boolean standby = linked && (micro ? !((net.createtraincontrol.computer.MicrocomputerEntity) computer).screenActive(worldPosition)
            : computer.powered() && !ComputerSlots.screenActive(computer, worldPosition));
        String microChoice = micro ? ((net.createtraincontrol.computer.MicrocomputerEntity) computer).app() : null;
        if (micro) {
            var desktop = net.createtraincontrol.computer.MicroApps.desktop(microChoice);
            var forced = desktop != null ? desktop : ComputerApp.HOME;
            if (computerApp != forced) {
                computerApp = forced;
                setChanged();
            }
        }
        if (linked && computer.powered() && !standby) {
            for (var app : ComputerApp.values()) {
                var addon = DesktopApps.get(app);
                if (addon != null && addon.available(computer)) {
                    apps |= app.mask();
                }
            }
            if (BoardMedia.available()) {
                apps |= ComputerApp.IMAGE.mask() | ComputerApp.VIDEO.mask();
            }
            if (micro) {
                apps &= computerApp.mask();
            }
        }
        var info = micro && net.createtraincontrol.computer.MicroApps.INFO.equals(microChoice) && computer.powered() && !standby
            ? ((net.createtraincontrol.computer.MicrocomputerEntity) computer).infoView() : null;
        boolean off = linked && !micro && !computer.powerRequested();
        long boot = linked && !micro ? computer.bootSince() : -1;
        if ((off || boot >= 0) && !micro && computerApp != ComputerApp.HOME) {
            computerApp = ComputerApp.HOME;
            setChanged();
        }
        if (startPage != PAGE_NONE && (!linked || micro || !computer.powered())) {
            startPage = PAGE_NONE;
        }
        var counted = linked && !micro && !standby && !off && boot < 0 && computer.powered() && computerApp != ComputerApp.HOME
            && (apps & computerApp.mask()) != 0 ? computerApp : ComputerApp.HOME;
        if (counted != openApp) {
            openApp = counted;
            appOpenedAt = level.getGameTime();
        }
        int used = 0, slots = 0;
        java.util.UUID ownerNow = null;
        List<StartRow> rows = List.of();
        if (linked && !micro && computer.powered()) {
            used = ComputerSlots.appsUsed(computer);
            slots = ComputerSlots.appSlots(computer);
            ownerNow = computer.owner();
            if (startPage >= PAGE_APPS) {
                rows = StartPages.rows(this, computer, startPage, apps);
            }
        }
        var visible = standby ? ComputerApp.HOME : (apps & computerApp.mask()) != 0 ? computerApp : ComputerApp.HOME;
        var addon = DesktopApps.get(visible);
        var addonApp = addon == null ? null : visible;
        var addonData = addon == null ? null : addon.snapshot(computer, this);
        int media = visible == ComputerApp.IMAGE ? IMAGE : visible == ComputerApp.VIDEO ? VIDEO : LOGO;
        if (computerLinked != linked || mediaMode != media) {
            stopMedia();
        }
        if (computerLinked != linked || computerApps != apps || mediaMode != media || desktopApp != addonApp || !Objects.equals(desktopData, addonData)
                || computerOff != off || bootSince != boot || microcomputer != micro || screenStandby != standby
                || !Objects.equals(microView, info) || appsUsed != used || appSlots != slots || !Objects.equals(powerOwner, ownerNow)
                || !startRows.equals(rows)) {
            appsUsed = used;
            appSlots = slots;
            powerOwner = ownerNow;
            startRows = rows;
            mediaMode = media;
            microcomputer = micro;
            screenStandby = standby;
            microView = info;
            computerLinked = linked;
            computerOff = off;
            bootSince = boot;
            computerApps = apps;
            desktopApp = addonApp;
            desktopData = addonData;
            sendData();
        } else if (addonData != null && powered && level.getGameTime() % 40 == 0) {
            sendData();
        }
    }

    /** True when the hit lands on the title bar or taskbar around an open app. */
    public boolean computerChrome(Vec3 hit) {
        return computerAppViewport()
            && ComputerApp.chrome(screenX(hit), screenY(hit));
    }

    /** The app drawn on the screen, or HOME for the desktop. */
    public ComputerApp visibleComputerApp() {
        return switch (mode()) {
            case DESKTOP_APP -> desktopApp;
            case IMAGE -> ComputerApp.IMAGE;
            case VIDEO -> ComputerApp.VIDEO;
            default -> ComputerApp.HOME;
        };
    }

    /** Normalized screen position of a hit, measured from the top-left corner. */
    public double[] screenPoint(Vec3 hit) {
        return new double[] {screenX(hit), screenY(hit)};
    }

    public boolean computerAppViewport() {
        int current = mode();
        return computerLinked && current != COMPUTER_HOME
            && current != COMPUTER_BOOT && current != COMPUTER_OFF && current != SCREEN_STANDBY;
    }

    public boolean computerClick(Player player, BlockPos panel, BlockHitResult hit) {
        if (!computerLinked || hit.getDirection() != facing()) {
            return false;
        }
        if (player.isShiftKeyDown()) {
            return false;
        }
        int current = mode();
        if (current == COMPUTER_BOOT || current == COMPUTER_OFF || current == SCREEN_STANDBY || current == MICRO) {
            return true;
        }
        double x = screenX(hit.getLocation()), y = screenY(hit.getLocation());
        boolean start = !microcomputer && ComputerApp.inside(ComputerApp.HOME.taskbarSlot(width, height), x, y);
        if (start || startPage != PAGE_NONE) {
            if (!level.isClientSide && powered && level.mayInteract(player, panel)
                    && level.mayInteract(player, worldPosition)) {
                var computer = computer();
                if (computer != null && computer.powered()) {
                    startClick(player, computer, start, x, y);
                }
            }
            return true;
        }
        boolean home = current == COMPUTER_HOME;
        var control = mediaControl(hit.getLocation());
        if (!home && !computerChrome(hit.getLocation()) && control == null) {
            return false;
        }
        if (control != null) {
            if (level.isClientSide) {
                if (control == ComputerApp.MediaControl.ADDRESS && powered) {
                    pasteHandler.accept(this, panel);
                }
            } else if (mayChangeMedia(player, panel)) {
                switch (control) {
                    case CLEAR -> setMediaUrl(mode(), "");
                    case PLAY -> setPaused(!paused());
                    case RESTART -> restartVideo();
                    default -> { }
                }
            }
            return true;
        }
        if (level.isClientSide || !powered || !level.mayInteract(player, panel)
                || !level.mayInteract(player, worldPosition)) {
            return true;
        }
        var computer = computer();
        if (computer == null || !computer.powered()) {
            return true;
        }
        checkComputerLink();
        if (microcomputer) {
            return true;
        }
        var next = ComputerApp.target(x, y, width, height, home);
        if (next == null || next != ComputerApp.HOME && (computerApps & next.mask()) == 0) {
            return true;
        }
        openWithinSlots(player, computer, next);
        return true;
    }

    private void startClick(Player player, ControlComputerEntity computer, boolean start, double x, double y) {
        if (start) {
            startPage = startPage == PAGE_NONE ? PAGE_MENU : PAGE_NONE;
        } else if (startPage == PAGE_MENU) {
            startPage = PAGE_NONE;
            for (int i = 0; i < ComputerApp.START_ENTRIES; i++) {
                if (!ComputerApp.inside(ComputerApp.startMenuEntry(width, height, i), x, y)) {
                    continue;
                }
                switch (i) {
                    case 0 -> openWithinSlots(player, computer, ComputerApp.HOME);
                    case 1 -> startPage = PAGE_APPS;
                    case 2 -> startPage = PAGE_RUNNING;
                    case 3 -> startPage = PAGE_SYSTEM;
                    default -> {
                        if (computer.mayChangePower(player)) {
                            startPage = i == 4 ? PAGE_SHUTDOWN : PAGE_RESTART;
                        } else {
                            player.displayClientMessage(ComputerApp.label("power_denied"), true);
                        }
                    }
                }
            }
        } else {
            pageClick(player, computer, x, y);
        }
        checkComputerLink();
        sendData();
    }

    /** A click on a start menu page: a row's button, back, or the power action of a confirmation. */
    private void pageClick(Player player, ControlComputerEntity computer, double x, double y) {
        int page = startPage;
        if (ComputerApp.inside(ComputerApp.startPageBack(width, height), x, y)) {
            startPage = PAGE_MENU;
            return;
        }
        if ((page == PAGE_SHUTDOWN || page == PAGE_RESTART) && ComputerApp.inside(ComputerApp.startPageAction(width, height), x, y)) {
            startPage = PAGE_NONE;
            boolean done = page == PAGE_SHUTDOWN ? computer.changePower(player, false) : computer.restart(player);
            if (!done) {
                player.displayClientMessage(ComputerApp.label("power_denied"), true);
            }
            return;
        }
        var rows = StartPages.rows(this, computer, page, computerApps);
        for (int i = 0; i < Math.min(rows.size(), ComputerApp.PAGE_ROWS); i++) {
            var row = rows.get(i);
            if (row.button() == null || !row.enabled() || !ComputerApp.inside(ComputerApp.startPageButton(width, height, i), x, y)) {
                continue;
            }
            StartPages.act(this, computer, player, row.action());
            return;
        }
        if (!ComputerApp.inside(ComputerApp.startPage(width, height), x, y)) {
            startPage = PAGE_NONE;
        }
    }

    /** Server, for {@link StartPages}: opens an app from the all apps list. */
    boolean openFromStartMenu(Player player, ControlComputerEntity computer, ComputerApp app) {
        if ((computerApps & app.mask()) == 0) {
            return false;
        }
        boolean opened = openWithinSlots(player, computer, app);
        if (opened) {
            startPage = PAGE_NONE;
        }
        return opened;
    }

    /** Opens an app as if it were chosen on the desktop. Used by fixtures that save a ready control room. */
    public void openComputerApp(ComputerApp app) {
        if (computerApp != app) {
            computerApp = app;
            setChanged();
        }
        checkComputerLink();
    }

    private double screenX(Vec3 hit) {
        var local = hit.subtract(Vec3.atCenterOf(worldPosition));
        var right = facing().getCounterClockWise();
        return (local.x * right.getStepX() + local.z * right.getStepZ() + .5) / width;
    }

    private double screenY(Vec3 hit) {
        return 1 - (hit.y - worldPosition.getY()) / height;
    }

    /** The add-on desktop app shown, or null. */
    public ComputerApp desktopApp() {
        return desktopApp;
    }
    /** The last snapshot of {@link #desktopApp()}, the same object until the next one arrives. */
    public CompoundTag desktopData() {
        return desktopData;
    }
    /** Game time when {@link #desktopData()} arrived. */
    public long desktopTick() {
        return desktopTick;
    }

    /** Shows an add-on desktop app with fixed data, for Ponder scenes. */
    public void previewDesktopAppForPonder(int width, int height, ComputerApp app, CompoundTag data) {
        previewComputerForPonder(width, height);
        desktopApp = app;
        desktopData = data;
    }

    /** The control computer linked to this board, checked now; null on the client or when there is none. */
    public ControlComputerEntity linkedComputer() {
        return level == null || level.isClientSide ? null : computer();
    }

    /** Server: a right-click on the add-on app shown. */
    public void desktopAppClick(Player player, BlockPos panel, BlockHitResult hit) {
        if (!powered || mode() != DESKTOP_APP || hit.getDirection() != facing() || !level.mayInteract(player, panel)
                || !level.mayInteract(player, worldPosition) || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        var computer = computerLinked ? computer() : null;
        var point = appPoint(hit);
        if (computer == null || point == null) {
            return;
        }
        checkComputerLink();
        var addon = DesktopApps.get(desktopApp);
        if (mode() == DESKTOP_APP && computer.powered() && addon != null) {
            addon.click(new DesktopApps.Click(computer, this, serverPlayer, panel, (float) point.x, (float) point.y, width, height,
                desktopData));
            checkComputerLink();
        }
    }

    /**
     * Where a hit lands on an app, in blocks from the top-left corner of a board of {@link #width()} by {@link #height()} blocks, with
     * the app window's scale taken out; null outside the app area.
     */
    public Vec3 appPoint(BlockHitResult hit) {
        double x = screenX(hit.getLocation()), y = screenY(hit.getLocation());
        if (computerAppViewport()) {
            x = (x - ComputerApp.VIEW_LEFT) / ComputerApp.VIEW_SCALE;
            y = (y - ComputerApp.VIEW_TOP) / ComputerApp.VIEW_SCALE;
        }
        return x >= 0 && x < 1 && y >= 0 && y < 1 ? new Vec3(x * width, y * height, 0) : null;
    }

    public DisplayBoardBlockEntity(BlockPos pos, BlockState state) {
        super(CTBlocks.DISPLAY_BOARD_ENTITY.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) { }

    @Override
    public void initialize() {
        super.initialize();
        if (level != null && !level.isClientSide) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
        }
    }

    public Direction facing() {
        return getBlockState().getValue(DisplayBoardBlock.FACING);
    }

    public DisplayBoardBlockEntity controller() {
        return level != null && controllerPos != null && level.hasChunkAt(controllerPos)
            && level.getBlockEntity(controllerPos) instanceof DisplayBoardBlockEntity board && board.facing() == facing()
            && board.isController() ? board : null;
    }

    public boolean isController() {
        return worldPosition.equals(controllerPos);
    }

    public boolean checkedStructureThisTick() {
        return level != null && structureTick == level.getGameTime();
    }

    void setStructure(BlockPos controller, int width, int height, boolean fed) {
        structureTick = level.getGameTime();
        if (Objects.equals(controllerPos, controller) && this.width == width && this.height == height) {
            if (this.fed != fed) {
                this.fed = fed;
                sendData();
            }
            return;
        }
        this.fed = fed;
        stopMedia();
        // A board read from disk knows its size but not yet its controller: the same size again is the same screen.
        boolean reloaded = controllerPos == null && this.width == width && this.height == height;
        boolean registered = computerOffset != null && !reloaded;
        controllerPos = controller;
        microView = null;
        if (registered) {
            // The registered range no longer matches this board: the registration ends, the computer drops it on its own.
            computerOffset = null;
            computerCheckDue = true;
            setChanged();
        }
        this.width = width;
        this.height = height;
        powered = false;
        input.supply(-1, 0, 0);
        sendData();
    }

    public MicroBoard.View microView() {
        return microView;
    }

    public int activeMedia() {
        int current = mode();
        return current == IMAGE || current == VIDEO ? current : LOGO;
    }

    /** Ponder preview of a microcomputer showing its information display. */
    public void previewMicroForPonder(int width, int height, List<Component> lines) {
        previewComputerForPonder(width, height);
        microcomputer = true;
        microView = new MicroBoard.View(List.copyOf(lines), null);
    }

    public void previewForPonder(int width, int height, boolean live) {
        controllerPos = worldPosition;
        this.width = width;
        this.height = height;
        powered = live;
    }

    /** Ponder preview of a media app with a placeholder address. */
    public void previewMediaForPonder(int width, int height, int media, String url) {
        previewComputerForPonder(width, height);
        mediaMode = media;
        if (media == IMAGE) {
            imageUrl = url;
        } else {
            videoUrl = url;
        }
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int mode() {
        if (!computerLinked) {
            return LOGO;
        }
        if (screenStandby) {
            return SCREEN_STANDBY;
        }
        if (microView != null) {
            return MICRO;
        }
        if (computerOff) {
            return COMPUTER_OFF;
        }
        if (bootSince >= 0) {
            return COMPUTER_BOOT;
        }
        return desktopData != null ? DESKTOP_APP : mediaMode != LOGO ? mediaMode : COMPUTER_HOME;
    }

    public BlockPos nearestPanel(BlockPos viewer) {
        Direction right = facing().getCounterClockWise();
        int column = (viewer.getX() - worldPosition.getX()) * right.getStepX()
            + (viewer.getZ() - worldPosition.getZ()) * right.getStepZ();
        return worldPosition.relative(right, Math.clamp(column, 0, width - 1))
            .above(Math.clamp(viewer.getY() - worldPosition.getY(), 0, height - 1));
    }
    /** URL of the media app on screen, or empty when no media app is open. */
    public String mediaUrl() {
        int current = activeMedia();
        return current == IMAGE ? imageUrl() : current == VIDEO ? videoUrl() : "";
    }

    public String imageUrl() {
        return imageUrl;
    }

    public String videoUrl() {
        return videoUrl;
    }

    public boolean paused() {
        return paused;
    }

    public boolean powered() {
        return powered;
    }

    public double watts() {
        return watts;
    }

    public double volts() {
        return volts;
    }

    public Component modeText() {
        return mode() == DESKTOP_APP && desktopApp != null ? desktopApp.title()
            : Component.translatable("machine.create_train_controlling_systems.board.mode." + mode());
    }

    public void setPaused(boolean value) {
        var store = this;
        if (store.paused != value) {
            stopMedia();
            store.paused = value;
            store.setChanged();
            notifyUpdate();
        }
    }

    /** Sets the address of a media app. Returns false when CMS refuses the URL. */
    public boolean setMediaUrl(int media, String url) {
        String value = url == null ? "" : url.strip();
        if (media != IMAGE && media != VIDEO || !value.isEmpty() && !BoardMedia.allowed(value)) {
            return false;
        }
        var store = this;
        if (value.equals(media == IMAGE ? store.imageUrl : store.videoUrl)) {
            return true;
        }
        if (media == VIDEO) {
            stopMedia();
            resetMediaPosition();
            store.videoUrl = value;
            store.paused = false;
        } else {
            store.imageUrl = value;
        }
        store.setChanged();
        notifyUpdate();
        return true;
    }

    public void restartVideo() {
        stopMedia();
        resetMediaPosition();
        var store = this;
        store.paused = false;
        store.setChanged();
        notifyUpdate();
    }

    /** Address bar, clear, play and restart buttons of an open media app, in screen coordinates from the top-left. */
    public ComputerApp.MediaControl mediaControl(Vec3 hit) {
        int media = activeMedia();
        if (media != IMAGE && media != VIDEO) {
            return null;
        }
        if (!computerAppViewport()) {
            return null;
        }
        double x = (screenX(hit) - ComputerApp.VIEW_LEFT) / ComputerApp.VIEW_SCALE;
        double y = (screenY(hit) - ComputerApp.VIEW_TOP) / ComputerApp.VIEW_SCALE;
        return ComputerApp.MediaControl.at(x, y, width * ComputerApp.VIEW_SCALE, height * ComputerApp.VIEW_SCALE, mode() == VIDEO);
    }

    /** Server side: whether this player may change the media of this board. */
    public boolean mayChangeMedia(Player player, BlockPos panel) {
        if (!powered || player.isSpectator() || !player.mayBuild()
                || !level.mayInteract(player, panel) || !level.mayInteract(player, worldPosition)
                || player.distanceToSqr(Vec3.atCenterOf(panel)) > 64 * 64) {
            return false;
        }
        var computer = computer();
        return computerLinked && computer != null && computer.powered();
    }

    @Override
    public double ohms() {
        var board = poweredBoard();
        return board == null ? 0 : NOMINAL_VOLTS * NOMINAL_VOLTS / ratedWatts(board);
    }

    /** What this power board draws for the screen {@code board} leads: 20 W a panel, and the built-in microcomputer's own draw. */
    private double ratedWatts(DisplayBoardBlockEntity board) {
        var micro = builtInComputer();
        return WATTS_PER_PANEL * board.width * board.height + (micro == null ? 0 : micro.drawWatts());
    }

    /** The screen's controller, when this board is the power board whose CEE terminals are on. */
    private DisplayBoardBlockEntity poweredBoard() {
        return DisplayBoardBlock.kindOf(getBlockState()) != null && DisplayBoardBlock.kindOf(getBlockState()).feeds()
            && getBlockState().getValue(DisplayBoardBlock.TERMINALS) ? controller() : null;
    }

    @Override
    public void setVoltageSquared(double value) {
        acceptSolution(ohms(), value);
    }

    @Override
    public void acceptSolution(double resistance, double value) {
        var board = poweredBoard();
        if (board != null) {
            board.input.supply(level.getGameTime(), resistance, value);
            var micro = builtInComputer();
            if (micro != null) {
                micro.acceptSolution(resistance, value);
            }
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level == null || level.isClientSide) {
            return;
        }
        var micro = builtInComputer();
        if (micro != null) {
            micro.tick();
            if (level.getGameTime() % 20 == 11 && getBlockState().getValue(DisplayBoardBlock.TERMINALS)) {
                var screen = controller();
                if (screen != null && !micro.holdsScreen(screen.getBlockPos())) {
                    screen.linkBuiltIn(this);
                }
            }
        }
        if ((computerOffset != null || computerLinked) && (computerCheckDue || level.getGameTime() % 5 == 0)) {
            computerCheckDue = false;
            checkComputerLink();
        }
        if (computerOffset == null && !computerLinked && (microView != null || desktopData != null || mediaMode != LOGO)) {
            computerLinked = computerOff = microcomputer = screenStandby = false;
            startPage = PAGE_NONE;
            startRows = List.of();
            microView = null;
            bootSince = -1;
            desktopApp = null;
            desktopData = null;
            mediaMode = LOGO;
            stopMedia();
            sendData();
        }
        double received = isController() ? input.watts(level.getGameTime()) : 0;
        double voltage = isController() ? input.volts(level.getGameTime()) : 0;
        boolean live = isController() && voltage >= 90 && voltage <= 150 && received >= WATTS_PER_PANEL * width * height * .5;
        boolean changed = powered != live;
        powered = live;
        if (powered && activeMedia() == VIDEO) {
            tickMedia();
        } else {
            stopMedia();
        }
        if (changed || level.getGameTime() % 20 == 0 && (Math.abs(watts - received) > .2 || Math.abs(volts - voltage) > .2)) {
            watts = received;
            volts = voltage;
            sendData();
        }
    }

    protected void tickMedia() { }
    protected void stopMedia() { }
    protected void resetMediaPosition() { }

    @Override
    public void remove() {
        stopMedia();
        super.remove();
    }

    @Override
    public void onChunkUnloaded() {
        stopMedia();
        if (level != null && !level.isClientSide && controllerPos != null && level.hasChunkAt(controllerPos)) {
            level.scheduleTick(controllerPos, level.getBlockState(controllerPos).getBlock(), 1);
        }
        super.onChunkUnloaded();
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        super.write(tag, lookup, packet);
        var inside = builtInComputer();
        if (inside != null) {
            tag.put("BuiltIn", inside.saveBuiltIn(lookup, packet));
        }
        if (controllerPos != null && packet) {
            tag.putLong("BoardController", controllerPos.asLong());
        }
        tag.putInt("BoardWidth", width);
        tag.putInt("BoardHeight", height);
        var store = this;
        tag.putString("ImageUrl", store.imageUrl);
        tag.putString("VideoUrl", store.videoUrl);
        tag.putBoolean("Paused", store.paused);
        if (packet) {
            tag.putInt("MediaMode", mediaMode);
            tag.putBoolean("BoardPowered", powered);
            tag.putBoolean("BoardFed", fed);
            tag.putBoolean("Microcomputer", microcomputer);
            tag.putBoolean("ScreenStandby", screenStandby);
            if (microView != null) {
                tag.put("MicroView", microView.save(lookup));
            }
            tag.putBoolean("ComputerLinked", computerLinked);
            tag.putBoolean("ComputerOff", computerOff);
            tag.putInt("StartPage", startPage);
            if (!startRows.isEmpty()) {
                var list = new ListTag();
                startRows.forEach(row -> list.add(row.save(lookup)));
                tag.put("StartRows", list);
            }
            tag.putInt("AppsUsed", appsUsed);
            tag.putInt("AppSlots", appSlots);
            if (powerOwner != null) {
                tag.putUUID("PowerOwner", powerOwner);
            }
            if (bootSince >= 0) {
                tag.putLong("BootSince", bootSince);
            }
            tag.putInt("ComputerApps", computerApps);
            if (desktopData != null && desktopApp != null) {
                tag.put("DesktopAppData", desktopData);
                tag.putString("DesktopApp", desktopApp.key());
            }
            tag.putDouble("BoardWatts", watts);
            tag.putDouble("BoardVolts", volts);
        }
        if (!packet && computerOffset != null) {
            tag.putLong("ComputerOffset", computerOffset.asLong());
            tag.putString("ComputerAppKey", computerApp.key());
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        if (!packet) {
            stopMedia();
            structureTick = Long.MIN_VALUE;
            if (level != null && !level.isClientSide) {
                level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
            }
        }
        super.read(tag, lookup, packet);
        if (tag.contains("BuiltIn", Tag.TAG_COMPOUND)) {
            var inside = builtInComputer();
            if (inside != null) {
                inside.loadBuiltIn(tag.getCompound("BuiltIn"), lookup, packet);
            }
        }
        controllerPos = packet && tag.contains("BoardController") ? BlockPos.of(tag.getLong("BoardController")) : null;
        width = Math.clamp(tag.getInt("BoardWidth"), 1, BoardStructure.MAX_SIDE);
        height = Math.clamp(tag.getInt("BoardHeight"), 1, BoardStructure.MAX_SIDE);
        imageUrl = tag.getString("ImageUrl");
        videoUrl = tag.getString("VideoUrl");
        if (imageUrl.length() > MAX_URL) {
            imageUrl = "";
        }
        if (videoUrl.length() > MAX_URL) {
            videoUrl = "";
        }
        mediaMode = packet ? tag.getInt("MediaMode") : LOGO;
        if (mediaMode != IMAGE && mediaMode != VIDEO) {
            mediaMode = LOGO;
        }
        paused = tag.getBoolean("Paused");
        powered = packet && tag.getBoolean("BoardPowered");
        fed = packet && tag.getBoolean("BoardFed");
        microcomputer = packet && tag.getBoolean("Microcomputer");
        screenStandby = packet && tag.getBoolean("ScreenStandby");
        microView = packet && tag.contains("MicroView", Tag.TAG_COMPOUND) ? MicroBoard.View.load(tag.getCompound("MicroView"), lookup) : null;
        computerLinked = packet && tag.getBoolean("ComputerLinked");
        computerOff = packet && tag.getBoolean("ComputerOff");
        startPage = packet ? Math.clamp(tag.getInt("StartPage"), PAGE_NONE, PAGE_RESTART) : PAGE_NONE;
        var savedRows = new ArrayList<StartRow>();
        if (packet) {
            var list = tag.getList("StartRows", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(list.size(), ComputerApp.PAGE_ROWS); i++) {
                savedRows.add(StartRow.load(list.getCompound(i), lookup));
            }
        }
        startRows = List.copyOf(savedRows);
        appsUsed = packet ? tag.getInt("AppsUsed") : 0;
        appSlots = packet ? tag.getInt("AppSlots") : 0;
        powerOwner = packet && tag.hasUUID("PowerOwner") ? tag.getUUID("PowerOwner") : null;
        bootSince = packet && tag.contains("BootSince", Tag.TAG_LONG) ? tag.getLong("BootSince") : -1;
        computerApps = packet ? tag.getInt("ComputerApps") : 0;
        desktopApp = packet && tag.contains("DesktopApp", Tag.TAG_STRING) ? ComputerApp.byKey(tag.getString("DesktopApp")) : null;
        desktopData = desktopApp != null && DesktopApps.get(desktopApp) != null ? tag.getCompound("DesktopAppData") : null;
        desktopTick = level == null ? 0 : level.getGameTime();
        if (!packet) {
            input.supply(-1, 0, 0);
            // Display Link connections of older versions are not carried over: screens are registered again with the tool.
            computerOffset = tag.contains("ComputerOffset", Tag.TAG_LONG) ? BlockPos.of(tag.getLong("ComputerOffset")) : null;
            computerApp = tag.contains("ComputerAppKey", Tag.TAG_STRING) ? ComputerApp.byKey(tag.getString("ComputerAppKey"))
                : ComputerApp.legacy(tag.getInt("ComputerApp"));
            computerCheckDue = true;
        }
        watts = packet ? tag.getDouble("BoardWatts") : 0;
        volts = packet ? tag.getDouble("BoardVolts") : 0;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        var board = controller();
        tooltip.add(getBlockState().getBlock().getName());
        if (board == null) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.board.invalid"));
            return true;
        }
        tooltip.add(board.modeText());
        tooltip.add(Component.translatable("machine.create_train_controlling_systems.board.size", board.width, board.height));
        tooltip.add(Component.translatable("machine.create_train_controlling_systems.board.power", Math.round(board.volts), Math.round(board.watts),
            Component.translatable("machine.create_train_controlling_systems.board." + (board.powered() ? "on" : "off"))));
        var micro = builtInComputer();
        if (micro != null) {
            var inside = new ArrayList<Component>();
            micro.addToGoggleTooltip(inside, sneaking);
            tooltip.addAll(inside.subList(Math.min(1, inside.size()), inside.size()));
        } else if (DisplayBoardBlock.kindOf(getBlockState()) == null || !DisplayBoardBlock.kindOf(getBlockState()).feeds()) {
            tooltip.add(Component.translatable(board.fed ? "machine.create_train_controlling_systems.board.fed" : "machine.create_train_controlling_systems.board.no_power_board"));
        }
        return true;
    }
}
