package net.createtraincontrol.computer;

import net.createtraincontrol.registry.CTBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * The cooling ports of a server rack: on the rear face of the rear right column, cooling water goes in at the bottom tier
 * and warm water comes out of the middle tier.
 */
public final class RackCoolingPorts {
    /** The column of the ports: rear right, seen from the front. */
    public static final int PART = 5, INLET_TIER = 0, OUTLET_TIER = 1;

    private RackCoolingPorts() { }

    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlock(Capabilities.FluidHandler.BLOCK, (level, pos, state, entity, side) -> port(level, pos, state, side),
            CTBlocks.RACK_MEMBER.get());
    }

    /** The inlet or outlet at this cell and face, or null. */
    public static IFluidHandler port(Level level, BlockPos pos, BlockState state, Direction side) {
        if (!RackStructure.isRack(state) || state.getValue(RackStructure.PART) != PART) {
            return null;
        }
        int tier = state.getValue(RackStructure.TIER);
        Direction front = state.getValue(ControlComputerBlock.FACING);
        if (tier != INLET_TIER && tier != OUTLET_TIER || side != null && side != front.getOpposite()) {
            return null;
        }
        BlockPos terminal = RackStructure.cell(RackStructure.anchor(pos, state), front, 0, RackStructure.REAR_TERMINAL);
        if (!level.hasChunkAt(terminal) || !(level.getBlockEntity(terminal) instanceof ControlComputerEntity rack) || !rack.isRack()) {
            return null;
        }
        return tier == INLET_TIER ? rack.cooling().inlet : rack.cooling().outlet;
    }

    /** Where the inlet or the outlet of the rack with this terminal is. */
    public static BlockPos portPos(BlockPos terminal, Direction front, boolean inlet) {
        BlockPos base = terminal.subtract(RackStructure.cell(BlockPos.ZERO, front, 0, RackStructure.REAR_TERMINAL));
        return RackStructure.cell(base, front, inlet ? INLET_TIER : OUTLET_TIER, PART);
    }
}
