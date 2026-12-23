package net.createtraincontrol.computer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.createtraincontrol.compat.electro.ElectricalInput;
import net.createtraincontrol.compat.electro.ResistiveLoad;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The server rack and what is built on it: power, boot, owner, linked racks, screens, app slots and cooling. Rail dispatch attaches its state through {@link #extension} and follow it with an {@link Extension}.
 */
public class ControlComputerEntity extends SmartBlockEntity implements ResistiveLoad, IHaveGoggleInformation {
    public static final double VOLTS = 120, WATTS = 40;
    /** Processing slots of a rack with its twelve clusters. */
    public static final int RACK_LANES = 16;
    /** The share of the rack's draw that heat does not slow: memory, drives and fans. */
    private static final double RACK_BASE_WATTS = 10 * RackStructure.CAPACITY;
    private static final double RACK_WATTS = WATTS * RackStructure.CAPACITY;
    /** A start from the front button and a restart both take five seconds. */
    public static final int BOOT_TICKS = 5 * 20;
    /** Reach of the info link tool from a server rack, in blocks. */
    public static final int RACK_REACH = 256;
    /** Board controllers registered with the info link tool, as offsets from this computer, in registration order. */
    private ItemStack gpuCard = ItemStack.EMPTY;
    private final List<BlockPos> screens = new java.util.ArrayList<>();
    /** Game time each screen was registered at, parallel to {@link #screens}: display slots go to the oldest. */
    private final List<Long> screenStamps = new java.util.ArrayList<>();
    private List<BlockPos> linkedRacks = List.of();
    private long linkedAt = Long.MIN_VALUE;
    /**
     * Whether the computer is switched on. It starts off, and only the front button or a restart switches it on.
     */
    private volatile boolean powerRequested;
    private boolean bootPending;
    private long unsuppliedSince = -1;
    /** Ticks without supply before a running computer counts as stopped by an outage (provisional). */
    public static final int OUTAGE_TICKS = 20;
    /** After loading or placing, ticks the CEE network has to solve before a missing supply counts as an outage. */
    public static final int LOAD_GRACE_TICKS = 100;
    private long graceUntil = Long.MIN_VALUE;
    private long bootSince = -1;
    private boolean frontRunning;
    /** Client only: the boot screen is still showing, so the front shows the power button blinking and nothing else. */
    private boolean frontBooting;
    private final ElectricalInput input = new ElectricalInput();
    private UUID identity = UUID.randomUUID();
    private UUID owner;
    private final Map<Object, Object> extensions = new HashMap<>();
    private volatile boolean rackReady;
    /** CPU clusters in the rack; the block states show them too. */
    private int clusters;
    /** Plays the fan sounds of a rack on the client; set by the client entry point. */
    public static java.util.function.Consumer<ControlComputerEntity> fanSounds = rack -> { };
    private final RackCooling cooling = new RackCooling();
    private double shownCelsius = Double.NaN;
    /** The rack's CPU usage, moved on once a second; server only. */
    private final RackUsage usage = new RackUsage();
    /** The CPU usage in the last second and the smoothed usage the fans follow, in percent; synced. */
    private int usagePercent, loadPercent;
    private int shownWater = -1, shownWarm = -1;

    /** Hooks of add-ons, called on the server for every control computer and for add-on blocks built on it. */
    public interface Extension {
        default void tick(ControlComputerEntity computer) { }

        /** The computer stopped: a shutdown, a restart or an outage. Called before {@link #stopped}. */
        default void powerLost(ControlComputerEntity computer) { }

        /** The computer stopped, and why. Screens are already dark; holding the trains is for the extension to do. */
        default void stopped(ControlComputerEntity computer, net.createtraincontrol.computer.ComputerPower.Stop reason) { }

        /** The computer finished booting after its front button or a restart. */
        default void started(ControlComputerEntity computer) { }

        /** The block was removed; {@code moved} is true when a contraption picked it up. */
        default void removed(ControlComputerEntity computer, boolean moved) { }

        default void unloaded(ControlComputerEntity computer) { }
    }

    private static final List<Extension> EXTENSIONS = new CopyOnWriteArrayList<>();

    /** Call during mod construction. */
    public static void addExtension(Extension extension) {
        EXTENSIONS.add(java.util.Objects.requireNonNull(extension));
    }

    public ControlComputerEntity(BlockPos pos, BlockState state) {
        this(CTBlocks.CONTROL_COMPUTER_ENTITY.get(), pos, state);
    }

    protected ControlComputerEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** State an add-on keeps on this computer while it is loaded; never saved. */
    @SuppressWarnings("unchecked")
    public <T> T extension(Object key, Function<ControlComputerEntity, T> create) {
        return (T) extensions.computeIfAbsent(key, k -> create.apply(this));
    }

    /** A stable ID of this computer, saved with it. Add-ons key their saved data with it. */
    public UUID identity() {
        return identity;
    }

    /** Gives the computer a new identity, for a copy that must not share the data of the original. */
    public void renewIdentity() {
        identity = UUID.randomUUID();
        setChanged();
    }

    public UUID owner() {
        return owner;
    }

    /** Processing slots this computer gives now: fewer while heat slows a rack. */
    public int computeLanes() {
        double factor = heatFactor();
        return factor >= 1 ? ratedLanes() : Math.max(1, (int) Math.floor(ratedLanes() * factor));
    }

    /** Processing slots before heat slows the computer. Open apps are counted against these. */
    public int ratedLanes() {
        return isRack() ? RACK_LANES : 1;
    }

    /** The share of its speed a rack keeps at its temperature; 1 for other computers. */
    public double heatFactor() {
        return isRack() && isCommonComputer() ? cooling.factor() : 1;
    }

    /** The rack's water cooling: its temperature, cooling water and warm water. */
    public RackCooling cooling() {
        return cooling;
    }

    /** False for add-on blocks built on this entity, which have no desktop or power button. */
    public boolean isCommonComputer() {
        return true;
    }

    /** True for the one-block microcomputer, which runs one app on its own screens. */
    public boolean isMicrocomputer() {
        return false;
    }

    public boolean isRack() {
        return getBlockState().is(CTBlocks.SERVER_RACK.get());
    }

    /** Rated draw at {@link #VOLTS}. */
    protected double ratedWatts() {
        if (!isRack()) {
            return WATTS;
        }
        double watts = RACK_WATTS;
        double factor = heatFactor();
        if (factor < 1) {
            // A slowed rack's CPUs draw less; memory, drives and fans keep their share.
            watts = RACK_BASE_WATTS + (RACK_WATTS - RACK_BASE_WATTS) * factor;
        }
        return watts + (gpuCard.isEmpty() ? 0 : net.createtraincontrol.item.GpuCardItem.WATTS);
    }

    /** How many screens this computer can drive: none without a GPU card. Screens registered beyond this wait on a standby screen. */
    public int displaySlots() {
        return isCommonComputer() && isRack() && !gpuCard.isEmpty() ? net.createtraincontrol.item.GpuCardItem.DISPLAY_SLOTS : 0;
    }

    /** The GPU card in the rack's bay, or an empty stack. Do not modify. */
    public ItemStack gpuCard() {
        return gpuCard;
    }

    /** Puts a GPU card into the rack's bay (one per rack). False when this is not a rack or the bay is taken. */
    public boolean installGpuCard(ItemStack card) {
        if (!isRack() || !gpuCard.isEmpty() || !(card.getItem() instanceof net.createtraincontrol.item.GpuCardItem)) {
            return false;
        }
        gpuCard = card.copyWithCount(1);
        gpuChanged();
        return true;
    }

    /** Takes the GPU card out of the bay. Registered screens stay registered. */
    public ItemStack removeGpuCard() {
        var card = gpuCard;
        if (card.isEmpty()) {
            return ItemStack.EMPTY;
        }
        gpuCard = ItemStack.EMPTY;
        gpuChanged();
        return card;
    }

    private void gpuChanged() {
        setChanged();
        sendData();
    }

    /** How far the info link tool reaches from this computer, in blocks. */
    public int linkReach() {
        return RACK_REACH;
    }

    /** The registered screens: positions of their board controllers, in registration order. */
    public List<BlockPos> screens() {
        return screens.stream().map(worldPosition::offset).toList();
    }

    public boolean holdsScreen(BlockPos controller) {
        return screens.contains(controller.subtract(worldPosition));
    }

    /** When the screen at this index was registered, for the order of the display slots. */
    public long screenStamp(int index) {
        return index < screenStamps.size() ? screenStamps.get(index) : index;
    }

    /**
     * This computer and the server racks linked to it by optical fiber, this one first. A rack and the racks it links to act
     * as one computer: their slots add up, and a shutdown or restart reaches all of them. Refreshed once a second; see {@link #relink}.
     */
    public List<ControlComputerEntity> linkedComputers() {
        if (level == null || !isRack()) {
            return List.of(this);
        }
        long now = level.getGameTime();
        if (now - linkedAt >= 20 || now < linkedAt) {
            relink();
        }
        var racks = new java.util.ArrayList<ControlComputerEntity>();
        racks.add(this);
        for (var pos : linkedRacks) {
            if (!pos.equals(worldPosition) && level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof ControlComputerEntity rack
                    && rack.isRack() && !rack.isRemoved()) {
                racks.add(rack);
            }
        }
        return racks;
    }

    /** Looks for the linked racks again now, after optical fiber was placed or broken. */
    public void relink() {
        if (level == null) {
            return;
        }
        linkedAt = level.getGameTime();
        linkedRacks = isRack() ? RackLinks.find(level, worldPosition) : List.of(worldPosition);
    }

    /** Registers a board controller as a screen. Callers check the board, the reach and the permission first. */
    public boolean addScreen(BlockPos controller) {
        var offset = controller.subtract(worldPosition);
        if (screens.contains(offset) || ComputerSlots.registered(this) >= ComputerSlots.capacity(this)) {
            return false;
        }
        screens.add(offset.immutable());
        while (screenStamps.size() < screens.size() - 1) screenStamps.add((long) screenStamps.size());
        screenStamps.add(level == null ? 0L : level.getGameTime());
        setChanged();
        sendData();
        return true;
    }

    public boolean removeScreen(BlockPos controller) {
        int index = screens.indexOf(controller.subtract(worldPosition));
        if (index < 0) {
            return false;
        }
        screens.remove(index);
        if (index < screenStamps.size()) {
            screenStamps.remove(index);
        }
        setChanged();
        sendData();
        return true;
    }

    /** Whether the info link tool may register screens or inputs here for this player. */
    public boolean mayLink(Player player) {
        return mayAccess(player);
    }

    /** A block registered as an input with the info link tool: only the microcomputer has them. */
    public List<BlockPos> inputs() {
        return List.of();
    }

    /** Drops screens whose board is gone or no longer points here. Loaded chunks only. */
    public void pruneScreens() {
        boolean changed = false;
        for (int index = screens.size() - 1; index >= 0; index--) {
            var pos = worldPosition.offset(screens.get(index));
            if (level.hasChunkAt(pos) && !(level.getBlockEntity(pos) instanceof net.createtraincontrol.displayboard.DisplayBoardBlockEntity board
                    && board.isController() && worldPosition.equals(board.registeredComputer()))) {
                screens.remove(index);
                if (index < screenStamps.size()) {
                    screenStamps.remove(index);
                }
                changed = true;
            }
        }
        if (changed) {
            setChanged();
            sendData();
        }
    }

    /** How many CPU clusters are in this rack. */
    public int clusters() {
        return clusters;
    }

    public void addCluster() {
        if (clusters < RackStructure.CAPACITY) {
            clusters++;
            setChanged();
        }
    }

    public void refreshRack() {
        if (level instanceof ServerLevel && isRack()) {
            BlockState state = getBlockState();
            BlockPos base = RackStructure.anchor(worldPosition, state);
            Direction front = state.getValue(ControlComputerBlock.FACING);
            boolean cabinet = state.getValue(RackStructure.CABINET);
            int installed = RackStructure.installed(level, base, front, cabinet);
            if (cabinet && installed != clusters) {
                if (RackStructure.syncTrays(level, base, front, clusters)) {
                    installed = clusters;
                }
            }
            boolean complete = installed == RackStructure.CAPACITY && clusters == RackStructure.CAPACITY;
            if (rackReady != complete) {
                input.supply(level.getGameTime(), 0, 0);
                rackReady = complete;
            }
        }
    }

    public boolean powerRequested() {
        return powerRequested;
    }

    public long bootSince() {
        return bootSince;
    }

    public boolean frontRunning() {
        return frontRunning;
    }

    public boolean frontBooting() {
        return frontBooting;
    }

    /** Whether this player may shut down, restart or start the computer: its owner or an operator. */
    public boolean mayChangePower(Player player) {
        return isCommonComputer() && !player.isSpectator() && player.mayBuild() && mayAccess(player);
    }

    /**
     * The front button: starts the computer and every rack linked to it, or shuts them all down. False when the player may not.
     */
    public boolean changePower(Player player, boolean on) {
        if (!mayChangePower(player)) {
            return false;
        }
        if (on) {
            for (var rack : linkedComputers()) {
                rack.start();
            }
            tellLocked(player);
        } else {
            for (var rack : linkedComputers()) {
                rack.stop(net.createtraincontrol.computer.ComputerPower.Stop.SHUTDOWN);
            }
        }
        level.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
            net.minecraft.sounds.SoundSource.BLOCKS, .35f, on ? 1.15f : .8f);
        return true;
    }

    /** Shuts down the computer and every linked rack, then boots them again. False when the player may not. */
    public boolean restart(Player player) {
        if (!mayChangePower(player)) {
            return false;
        }
        for (var rack : linkedComputers()) {
            rack.stop(net.createtraincontrol.computer.ComputerPower.Stop.RESTART);
            rack.start();
        }
        tellLocked(player);
        return true;
    }

    /** Names a linked rack that stays off because it is still too hot after an overheat stop. */
    private void tellLocked(Player player) {
        for (var rack : linkedComputers()) {
            if (rack.isRack() && rack.cooling.locked()) {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.rack.locked",
                    String.format(java.util.Locale.ROOT, "%.0f", rack.cooling.celsius()),
                    String.format(java.util.Locale.ROOT, "%.0f", RackCooling.RESUME_CELSIUS)), true);
                return;
            }
        }
    }

    /** Starts booting this rack, as its front button does. For fixtures and Ponder scenes, {@link #bootNow} skips the boot screen. */
    public void start() {
        // After an overheat stop a rack starts only once it has cooled down.
        if (!isCommonComputer() || powerRequested || isRack() && cooling.locked()) {
            return;
        }
        powerRequested = true;
        bootPending = true;
        bootSince = -1;
        unsuppliedSince = -1;
        input.supply(level.getGameTime(), 0, 0);
        updatePower();
        setChanged();
        sendData();
        refreshScreens();
    }

    /** Switches the computer on without the boot screen: for test fixtures and Ponder scenes only. */
    public void bootNow() {
        if (!isCommonComputer()) {
            return;
        }
        powerRequested = true;
        bootPending = false;
        bootSince = -1;
        unsuppliedSince = -1;
        setChanged();
        sendData();
    }

    /**
     * Stops the computer at once: the screens go dark, the open apps close and the extensions are told (the railway holds every train).
     */
    public void stop(net.createtraincontrol.computer.ComputerPower.Stop reason) {
        if (!isCommonComputer() || !powerRequested) {
            return;
        }
        powerRequested = false;
        bootPending = false;
        bootSince = -1;
        unsuppliedSince = -1;
        if (level != null) {
            input.supply(level.getGameTime(), 0, 0);
        }
        if (level instanceof ServerLevel) {
            EXTENSIONS.forEach(extension -> extension.powerLost(this));
            EXTENSIONS.forEach(extension -> extension.stopped(this, reason));
            net.createtraincontrol.computer.ComputerPower.fireStopped(this, reason);
        }
        frontRunning = false;
        setChanged();
        sendData();
        refreshScreens();
    }

    /** Asks every screen of this computer to read it again now, so a stop darkens them in the same tick. */
    private void refreshScreens() {
        if (!(level instanceof ServerLevel)) {
            return;
        }
        for (var pos : screens()) {
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof net.createtraincontrol.displayboard.DisplayBoardBlockEntity board) {
                board.refreshComputer();
            }
        }
    }

    private void updatePower() {
        if (!isCommonComputer()) {
            return;
        }
        long tick = level.getGameTime();
        boolean supplied = hasElectricalSupply();
        if (graceUntil == Long.MIN_VALUE) {
            graceUntil = tick + LOAD_GRACE_TICKS;
        }
        if (powerRequested) {
            if (supplied) {
                unsuppliedSince = -1;
            } else if (tick < graceUntil) {
                unsuppliedSince = -1;
            } else if (unsuppliedSince < 0) {
                unsuppliedSince = tick;
            } else if (tick - unsuppliedSince >= OUTAGE_TICKS) {
                // An outage stops the computer for good: it never starts again on its own.
                stop(net.createtraincontrol.computer.ComputerPower.Stop.OUTAGE);
                return;
            }
        }
        if (bootPending) {
            if (!supplied) {
                bootSince = -1;
            } else if (bootSince < 0) {
                bootSince = tick;
            } else if (tick - bootSince >= BOOT_TICKS) {
                bootPending = false;
                bootSince = -1;
                setChanged();
                sendData();
                EXTENSIONS.forEach(extension -> extension.started(this));
                net.createtraincontrol.computer.ComputerPower.fireStarted(this);
            }
        }
        boolean current = powered() || bootSince >= 0;
        if (current != frontRunning) {
            frontRunning = current;
            sendData();
        }
    }

    public boolean powered() {
        return (!isCommonComputer() || powerRequested && !bootPending) && hasElectricalSupply();
    }

    private boolean hasElectricalSupply() {
        if (level == null || isRack() && !rackReady) {
            return false;
        }
        long tick = level.getGameTime();
        double volts = input.volts(tick);
        return volts >= 90 && volts <= 150 && input.watts(tick) >= ratedWatts() * .5;
    }

    /** CEE power reaching this computer now, in watts, for the system information page. */
    public double inputWatts() {
        return level == null ? 0 : input.watts(level.getGameTime());
    }

    public double inputVolts() {
        return level == null ? 0 : input.volts(level.getGameTime());
    }

    public boolean mayOperate(Player player) {
        return powered() && mayAccess(player);
    }

    private boolean mayAccess(Player player) {
        return level != null && level == player.level() && level.mayInteract(player, worldPosition)
            && (player.hasPermissions(2) || player.getUUID().equals(owner));
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && isCommonComputer() && getBlockState().getBlock() instanceof ControlComputerBlock block) {
            block.ensureNodesExist(server, worldPosition, getBlockState());
            refreshRack();
        }
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

    public void setOwner(UUID owner) {
        if (this.owner == null) {
            this.owner = owner;
            setChanged();
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level != null && level.isClientSide && isRack() && isCommonComputer()) {
            fanSounds.accept(this);
        }
        if (level instanceof ServerLevel && isRack() && level.getGameTime() % 20 == 0) {
            refreshRack();
        }
        if (level instanceof ServerLevel && !screens.isEmpty() && level.getGameTime() % 20 == 7) {
            pruneScreens();
        }
        if (level instanceof ServerLevel) {
            updatePower();
        }
        if (level instanceof ServerLevel && isRack() && isCommonComputer()) {
            cool();
            if (level.getGameTime() % 20 == 3) {
                updateLoad();
            }
        }
        if (level instanceof ServerLevel && isRack() && powered() && level.getGameTime() % 20 == 13) {
            ComputerSlots.enforce(this);
        }
        if (level instanceof ServerLevel) {
            EXTENSIONS.forEach(extension -> extension.tick(this));
        }
    }

    /** The smoothed CPU usage the fans follow, 0 to 1; on the client too. */
    public double load() {
        return loadPercent / 100.0;
    }

    /** The CPU usage in the last second, 0 to 1; on the client too. */
    public double usage() {
        return usagePercent / 100.0;
    }

    /** Once a second: the CPU usage from the open apps of the rack's group. Off, it does nothing. */
    private void updateLoad() {
        int usageNow = 0, fanNow = 0;
        if (powered()) {
            int processing = ComputerSlots.processingSlots(this);
            double apps = processing <= 0 ? 0
                : Math.min(1, ComputerSlots.appsUsed(this) * (double) ComputerSlots.PROCESSING_PER_APP / processing);
            usage.second(apps, level.random);
            usageNow = (int) Math.round(usage.usage() * 100);
            fanNow = (int) Math.round(usage.fan() * 100);
        } else {
            usage.second(0, level.random);
        }
        if (usageNow != usagePercent || fanNow != loadPercent) {
            usagePercent = usageNow;
            loadPercent = fanNow;
            sendData();
        }
    }

    /** Heats the rack by its CEE draw, lets the cooling water through and protects the rack from overheating. */
    private void cool() {
        double before = cooling.factor();
        if (cooling.tick(inputWatts())) {
            setChanged();
            int water = cooling.water.getFluidAmount(), warm = cooling.warm.getFluidAmount();
            double celsius = Math.round(cooling.celsius());
            if (celsius != shownCelsius || water != shownWater || warm != shownWarm) {
                shownCelsius = celsius;
                shownWater = water;
                shownWarm = warm;
                sendData();
            }
        }
        if (powerRequested && cooling.overheated()) {
            cooling.lock();
            stop(net.createtraincontrol.computer.ComputerPower.Stop.OVERHEAT);
        } else if (cooling.factor() != before) {
            // The rack draws less while it is slowed: CEE solves the circuit again with the new load.
            setChanged();
        }
    }

    void removed(boolean moved) {
        if (!moved && powerRequested) {
            stop(net.createtraincontrol.computer.ComputerPower.Stop.OUTAGE);
        }
        if (!moved && clusters > 0 && level != null && !level.isClientSide) {
            dropClusters();
        }
        if (!moved && !gpuCard.isEmpty() && level != null && !level.isClientSide) {
            net.minecraft.world.Containers.dropItemStack(level, worldPosition.getX() + .5, worldPosition.getY() + .5,
                worldPosition.getZ() + .5, gpuCard);
            gpuCard = ItemStack.EMPTY;
        }
        if (level instanceof ServerLevel) {
            EXTENSIONS.forEach(extension -> extension.removed(this, moved));
        }
    }

    private void dropClusters() {
        var stack = new ItemStack(CTItems.CPU_CLUSTER.get(), clusters);
        clusters = 0;
        net.minecraft.world.Containers.dropItemStack(level, worldPosition.getX() + .5, worldPosition.getY() + .5,
            worldPosition.getZ() + .5, stack);
    }

    @Override
    public void onChunkUnloaded() {
        if (level instanceof ServerLevel) {
            EXTENSIONS.forEach(extension -> extension.unloaded(this));
        }
        super.onChunkUnloaded();
    }

    @Override
    public double ohms() {
        if (isCommonComputer() && !powerRequested) {
            return 0;
        }
        if (isRack() && !rackReady) {
            return 0;
        }
        return VOLTS * VOLTS / ratedWatts();
    }

    @Override
    public void setVoltageSquared(double value) {
        acceptSolution(ohms(), value);
    }

    @Override
    public void acceptSolution(double resistance, double value) {
        if (level != null) {
            input.supply(level.getGameTime(), resistance, value);
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        super.write(tag, lookup, packet);
        if (!screens.isEmpty()) {
            tag.putLongArray("Screens", screens.stream().mapToLong(BlockPos::asLong).toArray());
            tag.putLongArray("ScreenTimes", java.util.stream.IntStream.range(0, screens.size()).mapToLong(this::screenStamp).toArray());
        }
        if (!gpuCard.isEmpty()) {
            tag.put("GpuCard", gpuCard.save(lookup));
        }
        if (packet) {
            tag.putBoolean("FrontRunning", frontRunning);
            tag.putBoolean("FrontBooting", bootPending);
            if (isRack()) {
                cooling.write(tag, lookup);
                tag.putInt("Load", loadPercent);
                tag.putInt("Usage", usagePercent);
            }
        } else if (isCommonComputer()) {
            tag.putBoolean("Running", powerRequested);
            tag.putBoolean("BootPending", bootPending);
        }
        if (!packet) {
            if (isRack()) {
                tag.putInt("ClusterCount", clusters);
                cooling.write(tag, lookup);
            }
            tag.putUUID("DispatchId", identity);
            if (owner != null) {
                tag.putUUID("Owner", owner);
            }
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        super.read(tag, lookup, packet);
        // Cards of Frontier Science carried a design; whatever was in the bay is this mod's card now.
        gpuCard = tag.contains("GpuCard", net.minecraft.nbt.Tag.TAG_COMPOUND) ? new ItemStack(CTItems.GPU_CARD.get()) : ItemStack.EMPTY;
        screens.clear();
        screenStamps.clear();
        long[] times = tag.getLongArray("ScreenTimes");
        for (long offset : tag.getLongArray("Screens")) {
            if (screens.size() < 64) {
                screenStamps.add(screens.size() < times.length ? times[screens.size()] : screens.size());
                screens.add(BlockPos.of(offset));
            }
        }
        if (packet) {
            frontRunning = tag.getBoolean("FrontRunning");
            frontBooting = tag.getBoolean("FrontBooting");
            cooling.read(tag, lookup);
            loadPercent = Math.clamp(tag.getInt("Load"), 0, 100);
            usagePercent = Math.clamp(tag.getInt("Usage"), 0, 100);
        } else {
            powerRequested = tag.getBoolean("Running");
            bootPending = powerRequested && tag.getBoolean("BootPending");
            bootSince = -1;
            unsuppliedSince = -1;
            graceUntil = Long.MIN_VALUE;
            input.supply(-1, 0, 0);
        }
        if (!packet) {
            // Frontier Science saved one entry for each cluster with its CPU design.
            clusters = Math.clamp(tag.contains("ClusterCount") ? tag.getInt("ClusterCount")
                : tag.getList("Clusters", net.minecraft.nbt.Tag.TAG_COMPOUND).size(), 0, RackStructure.CAPACITY);
            cooling.read(tag, lookup);
            identity = tag.hasUUID("DispatchId") ? tag.getUUID("DispatchId") : UUID.randomUUID();
            owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
            extensions.clear();
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        tooltip.add(getBlockState().getBlock().getName());
        if (isRack()) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.computer.rack.power"));
            tooltip.add(Component.translatable(gpuCard.isEmpty() ? "machine.create_train_controlling_systems.computer.gpu.none"
                : "machine.create_train_controlling_systems.computer.gpu.installed_slots", screens.size(), displaySlots()));
            String rack = "machine.create_train_controlling_systems.computer.rack.";
            tooltip.add(Component.translatable(rack + "temperature", String.format(java.util.Locale.ROOT, "%.0f", cooling.celsius())));
            if (frontRunning) {
                tooltip.add(Component.translatable(rack + "cpu_usage", usagePercent));
            }
            tooltip.add(Component.translatable(rack + "water", cooling.water.getFluidAmount(), cooling.warm.getFluidAmount()));
            if (cooling.locked()) {
                tooltip.add(Component.translatable(rack + "locked", String.format(java.util.Locale.ROOT, "%.0f", cooling.celsius()),
                    String.format(java.util.Locale.ROOT, "%.0f", RackCooling.RESUME_CELSIUS)));
            } else if (cooling.factor() < 1) {
                tooltip.add(Component.translatable(rack + "slowed", Math.round(cooling.factor() * 100)));
            } else if (cooling.water.isEmpty()) {
                tooltip.add(Component.translatable(rack + "no_water"));
            } else if (cooling.warm.getFluidAmount() >= cooling.warm.getCapacity()) {
                tooltip.add(Component.translatable(rack + "warm_full"));
            }
        } else {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.computer.terminals"));
        }
        return true;
    }
}
