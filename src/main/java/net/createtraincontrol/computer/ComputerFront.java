package net.createtraincontrol.computer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Front-panel hit regions are in model pixels, measured from the front's left and bottom edges. Every cluster in a rack has a power
 * button, on the right-hand column and measured from the bottom of its tray (4 pixels tall); each of them switches the whole rack.
 * The positions are those of the front texture (FRONT_BUTTON in art/claude-process-workspace/control-rack/work/build_rack_art.py).
 */
public final class ComputerFront {
    public static final float RACK_BUTTON_LEFT = 12.5f, RACK_BUTTON_BOTTOM = 2.5f;
    public static final float RACK_BUTTON_RIGHT = 13.5f, RACK_BUTTON_TOP = 3.5f;
    private static final int TRAY_HEIGHT = 4;

    private ComputerFront() { }

    public static InteractionResult press(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isSpectator() || !player.mayBuild() || player.isShiftKeyDown()
                || !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) return InteractionResult.PASS;
        Direction front = state.getValue(ControlComputerBlock.FACING);
        if (hit.getDirection() != front) {
            return InteractionResult.PASS;
        }
        var offset = hit.getLocation().subtract(pos.getCenter());
        Direction right = front.getCounterClockWise();
        double u = 8 + 16 * (offset.x * right.getStepX() + offset.z * right.getStepZ());
        double v = 8 + 16 * offset.y;
        if (!RackStructure.isRack(state)) {
            return InteractionResult.PASS;
        }
        int tray = (int) Math.floor(v / TRAY_HEIGHT);
        double inTray = v - tray * TRAY_HEIGHT;
        if (state.getValue(RackStructure.PART) != 0 || tray < 0 || tray >= state.getValue(RackStructure.LAYERS)
                || u < RACK_BUTTON_LEFT - .5 || u > RACK_BUTTON_RIGHT + .5
                || inTray < RACK_BUTTON_BOTTOM - .5 || inTray > RACK_BUTTON_TOP + .5) return InteractionResult.PASS;
        BlockPos base = RackStructure.anchor(pos, state);
        BlockPos controller = state.getValue(RackStructure.CABINET) ? RackStructure.cell(base, front, 0, RackStructure.REAR_TERMINAL) : base;
        if (!level.isClientSide && level.mayInteract(player, pos) && level.hasChunkAt(controller)
                && level.getBlockEntity(controller) instanceof ControlComputerEntity computer) {
            if (!computer.changePower(player, !computer.powerRequested())) {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.power_denied"), true);
            } else if (RackStructure.isRack(state)
                    && RackStructure.installed(level, base, front, state.getValue(RackStructure.CABINET)) == RackStructure.CAPACITY) {
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
