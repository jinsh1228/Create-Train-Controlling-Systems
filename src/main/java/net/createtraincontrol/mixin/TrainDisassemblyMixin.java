package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.entity.Train;
import net.createtraincontrol.train.TrainDisassembly;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Lays a disassembled train out where it stands; see {@link TrainDisassembly}. */
@Mixin(value = Train.class, remap = false)
public class TrainDisassemblyMixin {
    @ModifyVariable(method = "disassemble", at = @At("HEAD"), argsOnly = true)
    private BlockPos ctcs$layOutWhereItStands(BlockPos pos, Direction direction) {
        return TrainDisassembly.prepare((Train)(Object)this, direction, pos);
    }
}
