package net.createtraincontrol.mixin;

import java.util.Collection;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Navigation;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.createtraincontrol.train.TrainMascon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = CarriageContraptionEntity.class, remap = false)
public class CarriageControlMixin {
    @WrapMethod(method = "control")
    private boolean frontier$tascInput(BlockPos pos, Collection<Integer> held, Player player, Operation<Boolean> original) {
        var entity = (CarriageContraptionEntity)(Object)this;
        if (!entity.level().isClientSide && !TrainMascon.tascEnabled(entity) && held.contains(4)) {
            held = held.stream().filter(key -> key != 4).toList();
        }
        return original.call(pos, held, player);
    }

    @WrapOperation(method = "control", at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/trains/entity/Train;maxTurnSpeed()F"), require = 0)
    private float frontier$manualCurveSpeed(com.simibubi.create.content.trains.entity.Train train, Operation<Float> original) {
        float limit = original.call(train);
        return net.createtraincontrol.train.TrainTraction.managed(train)
            ? limit * com.simibubi.create.infrastructure.config.AllConfigs.server().trains.manualTrainSpeedModifier.getF() : limit;
    }

    @WrapOperation(method = "control", at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/trains/entity/Navigation;findNearestApproachable(Z)Lcom/simibubi/create/content/trains/station/GlobalStation;"), require = 0)
    private GlobalStation frontier$tascPrompt(Navigation nav, boolean forward, Operation<GlobalStation> original) {
        return TrainMascon.tascEnabled((CarriageContraptionEntity)(Object)this) ? original.call(nav, forward) : null;
    }
}
