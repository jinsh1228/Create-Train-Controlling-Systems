package net.createtraincontrol.mixin;

import net.createtraincontrol.registry.CTItems;

import java.util.Map;
import com.george_vi.electroenergetics.content.railway_electrification.catenary.CatenaryConnection;
import com.george_vi.electroenergetics.simulation.infrastructure.CatenaryConnectionData;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.george_vi.electroenergetics.simulation.infrastructure.WireLifetimeModule;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.createfrontier.registry.FSItems;
import net.createtraincontrol.train.HighCapacityCatenary;
import net.createtraincontrol.train.TractionWireLifetime;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** CEE 1.1.4 has no typed-catenary creation or serialization API. */
@Mixin(value = InfrastructureSavedData.class, remap = false)
public class CatenaryInfrastructureMixin implements HighCapacityCatenary.Access {
    @Shadow
    Map<CatenaryConnection, CatenaryConnectionData> CATENARY_DATA;
    @Shadow
    public WireLifetimeModule wireLifetimeModule;

    @Override
    public Map<CatenaryConnection, CatenaryConnectionData> frontier$catenaryData() {
        return CATENARY_DATA;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void frontier$typedWireHeat(ServerLevel level, CallbackInfo callback) {
        var sd = (InfrastructureSavedData)(Object)this;
        wireLifetimeModule = new TractionWireLifetime(sd, level, sd.wireSimulationState);
    }

    @ModifyExpressionValue(method = "connectCatenary", at = @At(value = "NEW", target = "com/george_vi/electroenergetics/simulation/infrastructure/CatenaryConnectionData"))
    private CatenaryConnectionData frontier$typedCatenary(CatenaryConnectionData original) {
        return HighCapacityCatenary.created(original);
    }

    @Inject(method = "save", at = @At("RETURN"))
    private void frontier$saveType(CompoundTag tag, HolderLookup.Provider registries, CallbackInfoReturnable<CompoundTag> callback) {
        HighCapacityCatenary.saved((InfrastructureSavedData)(Object)this, callback.getReturnValue());
    }

    @Inject(method = "load(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/nbt/CompoundTag;)Lcom/george_vi/electroenergetics/simulation/infrastructure/InfrastructureSavedData;", at = @At("RETURN"))
    private static void frontier$loadType(ServerLevel level, CompoundTag tag, CallbackInfoReturnable<InfrastructureSavedData> callback) {
        HighCapacityCatenary.loaded(callback.getReturnValue(), tag);
    }

    @WrapOperation(method = "removeNodes", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/Containers;dropItemStack(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/world/item/ItemStack;)V"))
    private void frontier$recoverTypedWire(Level level, double x, double y, double z, ItemStack stack, Operation<Void> original) {
        var pos = BlockPos.containing(x, y, z);
        int high = 0;
        for (var entry : CATENARY_DATA.entrySet()) {
            if (entry.getValue() instanceof HighCapacityCatenary.Data
                && (entry.getKey().pos1().equals(pos) || entry.getKey().pos2().equals(pos))) {
                high++;
            }
        }
        int count = Math.min(stack.getCount(), high * com.george_vi.electroenergetics.config.CEEConfigs.server().wiresPerSpool.get());
        if (count > 0) {
            original.call(level, x, y, z, new ItemStack(CTItems.HIGH_CAPACITY_WIRE.get(), count));
            stack = stack.copyWithCount(stack.getCount() - count);
        }
        original.call(level, x, y, z, stack);
    }
}
