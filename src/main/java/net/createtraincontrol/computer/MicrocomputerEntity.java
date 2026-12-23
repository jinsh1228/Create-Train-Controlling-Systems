package net.createtraincontrol.computer;

import java.util.ArrayList;
import java.util.List;

import net.createtraincontrol.displayboard.MicroBoard;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The microcomputer: one block that runs one app on one screen, or two with a simple GPU, with no desktop, start menu
 * or power button. Its microcontroller and simple GPU need no design. Screens and inputs are registered with the info link tool
 *. It is a computer of its own and never joins a rack.
 */
public final class MicrocomputerEntity extends ControlComputerEntity {
    public static final double WATTS = 10, GPU_WATTS = 20;
    public static final int REACH = 32;
    public static final int MAX_INPUTS = 4;
    private final List<BlockPos> inputs = new ArrayList<>();
    private String app;
    private boolean simpleGpu;
    private final MicroBoard info = new MicroBoard();
    private MicroBoard.View infoView = new MicroBoard.View(List.of(), null);

    public MicrocomputerEntity(BlockPos pos, BlockState state) {
        super(CTBlocks.MICROCOMPUTER_ENTITY.get(), pos, state);
    }

    /** The power this computer draws now, in watts: what a power board adds to its own panels when this one is built into it. */
    public double drawWatts() {
        return ratedWatts();
    }

    /**
     * Saves this computer for the board that carries it (the micro power board keeps one inside its own block entity).
     * {@code packet} is true for the client copy.
     */
    public CompoundTag saveBuiltIn(HolderLookup.Provider lookup, boolean packet) {
        var tag = new CompoundTag();
        write(tag, lookup, packet);
        return tag;
    }

    public void loadBuiltIn(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        read(tag, lookup, packet);
    }

    @Override
    public boolean isCommonComputer() {
        return false;
    }

    @Override
    public boolean isMicrocomputer() {
        return true;
    }

    @Override
    protected double ratedWatts() {
        return WATTS + (simpleGpu ? GPU_WATTS : 0);
    }

    @Override
    public int displaySlots() {
        return simpleGpu ? 2 : 1;
    }

    @Override
    public int linkReach() {
        return REACH;
    }

    @Override
    public boolean mayLink(net.minecraft.world.entity.player.Player player) {
        return level != null && level == player.level() && level.mayInteract(player, worldPosition);
    }

    @Override
    public boolean mayOperate(net.minecraft.world.entity.player.Player player) {
        return powered() && level != null && level == player.level() && level.mayInteract(player, worldPosition);
    }

    @Override
    public List<BlockPos> inputs() {
        return inputs.stream().map(worldPosition::offset).toList();
    }

    public boolean hasSimpleGpu() {
        return simpleGpu;
    }

    /** The chosen app, or null; see {@link MicroApps}. */
    public String app() {
        return app != null && MicroApps.valid(app) ? app : null;
    }

    public MicroBoard.View infoView() {
        return infoView;
    }

    /** Steps to the next app a microcomputer runs and returns its name. */
    public Component nextApp() {
        var choices = MicroApps.choices();
        int index = app == null ? -1 : choices.indexOf(app);
        app = choices.get((index + 1) % choices.size());
        setChanged();
        sendData();
        return MicroApps.title(app);
    }

    /** Chooses an app by its key, for fixtures and tests. */
    public void chooseApp(String key) {
        app = key;
        setChanged();
        sendData();
    }

    public boolean installGpu() {
        if (simpleGpu) {
            return false;
        }
        simpleGpu = true;
        setChanged();
        sendData();
        return true;
    }

    /** Takes the simple GPU out. A second screen stays registered and goes dark until the GPU is back (the tool refuses a third). */
    public ItemStack removeGpu() {
        if (!simpleGpu) {
            return ItemStack.EMPTY;
        }
        simpleGpu = false;
        setChanged();
        sendData();
        return new ItemStack(CTItems.SIMPLE_GPU.get());
    }

    /** Adds an input; false when there are four already or it is registered. */
    public boolean addInput(BlockPos pos) {
        var offset = pos.subtract(worldPosition);
        if (inputs.contains(offset) || inputs.size() >= MAX_INPUTS) {
            return false;
        }
        inputs.add(offset.immutable());
        setChanged();
        sendData();
        return true;
    }

    public boolean removeInput(BlockPos pos) {
        if (!inputs.remove(pos.subtract(worldPosition))) {
            return false;
        }
        setChanged();
        sendData();
        return true;
    }

    public boolean hasInput(BlockPos pos) {
        return inputs.contains(pos.subtract(worldPosition));
    }

    /** The screen at this position is lit: the first registered screen, and the second only with a simple GPU. */
    public boolean screenActive(BlockPos controller) {
        int index = screens().indexOf(controller);
        return index >= 0 && index < displaySlots();
    }

    @Override
    public void tick() {
        super.tick();
        if (level instanceof ServerLevel && level.getGameTime() % 10 == 3) {
            readInputs();
        }
    }

    /** Reads the inputs for the information display now; the computer does this twice a second. */
    public void readInputs() {
        if (level instanceof ServerLevel server) {
            infoView = MicroApps.INFO.equals(app()) && powered() ? info.read(server, inputs()) : new MicroBoard.View(List.of(), null);
        }
    }

    public void dropContents() {
        if (simpleGpu && level != null && !level.isClientSide) {
            simpleGpu = false;
            Block.popResource(level, worldPosition, new ItemStack(CTItems.SIMPLE_GPU.get()));
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        super.write(tag, lookup, packet);
        if (app != null) {
            tag.putString("MicroApp", app);
        }
        tag.putBoolean("SimpleGpu", simpleGpu);
        if (!inputs.isEmpty()) {
            tag.putLongArray("Inputs", inputs.stream().mapToLong(BlockPos::asLong).toArray());
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        super.read(tag, lookup, packet);
        app = tag.contains("MicroApp") ? tag.getString("MicroApp") : null;
        simpleGpu = tag.getBoolean("SimpleGpu");
        inputs.clear();
        for (long offset : tag.getLongArray("Inputs")) {
            if (inputs.size() < MAX_INPUTS) {
                inputs.add(BlockPos.of(offset));
            }
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        tooltip.add(getBlockState().getBlock().getName());
        tooltip.add(ComputerAppLabel.of("micro.app", MicroApps.title(app())));
        tooltip.add(ComputerAppLabel.of("micro.screens", screens().size(), displaySlots()));
        tooltip.add(ComputerAppLabel.of("micro.inputs", inputs.size(), MAX_INPUTS));
        tooltip.add(ComputerAppLabel.of(simpleGpu ? "micro.gpu" : "micro.no_gpu"));
        return true;
    }

    private static final class ComputerAppLabel {
        static Component of(String key, Object... args) {
            return net.createtraincontrol.displayboard.ComputerApp.label(key, args);
        }
    }
}
