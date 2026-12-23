package net.createtraincontrol.compat.diesel;

import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.train.TrainTraction;

import com.jesz.createdieselgenerators.contraption.DieselEngineMovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/** Reuse CDG's engine audio only for this block; fuel remains server owned. */
public class UnderfloorMovement extends DieselEngineMovementBehaviour {
    @Override
    public ItemStack canBeDisabledVia(MovementContext context) {
        return CTBlocks.UNDERFLOOR_DIESEL.get().asItem().getDefaultInstance();
    }

    public static void sanitizeSoundData(net.minecraft.nbt.CompoundTag data) {
        if (!Double.isFinite(data.getDouble("TrainSpeed"))) {
            data.putDouble("TrainSpeed", 0);
        }
        if (!Float.isFinite(data.getFloat("Throttle"))) {
            data.putFloat("Throttle", 0);
        }
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    protected void clientTick(MovementContext context) {
        if (!(context.contraption.entity instanceof CarriageContraptionEntity entity) || entity.getCarriage() == null) {
            return;
        }
        var view = TrainTraction.view(entity.getCarriage().train);
        boolean disabled = context.disabled;
        context.disabled |= view == null || view.dieselWatts() <= 0;
        sanitizeSoundData(context.data);
        try {
            super.clientTick(context);
        } finally {
            // CDG normalizes speed by maxSpeed; loss of power can make that divisor zero.
            sanitizeSoundData(context.data);
            context.disabled = disabled;
        }
    }
}
