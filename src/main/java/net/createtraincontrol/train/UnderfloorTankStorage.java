package net.createtraincontrol.train;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.api.contraption.storage.SyncedMountedStorage;
import com.simibubi.create.api.contraption.storage.fluid.MountedFluidStorageType;
import com.simibubi.create.api.contraption.storage.fluid.WrapperMountedFluidStorage;
import com.simibubi.create.content.contraptions.Contraption;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createtraincontrol.registry.CTTrains;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

/** Credit is prepaid diesel below one mB. It travels and unmounts with the tank. */
public class UnderfloorTankStorage extends WrapperMountedFluidStorage<FluidTank> implements SyncedMountedStorage {
    public static final MapCodec<UnderfloorTankStorage> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
        FluidStack.OPTIONAL_CODEC.fieldOf("fuel").forGetter(UnderfloorTankStorage::fluid),
        Codec.doubleRange(0, 1).optionalFieldOf("credit", 0d).forGetter(UnderfloorTankStorage::credit)
    ).apply(i, UnderfloorTankStorage::new));

    private static final TagKey<Fluid> DIESEL = TagKey.create(Registries.FLUID, ResourceLocation.fromNamespaceAndPath("c", "diesel"));

    private boolean dirty;
    private double credit;

    public UnderfloorTankStorage(FluidStack fluid, double credit) {
        super(CTTrains.TANK_STORAGE.get(), new FluidTank(UnderfloorBlockEntity.CAPACITY, UnderfloorTankStorage::isDiesel));
        wrapped.setFluid(fluid.copy());
        this.credit = Double.isFinite(credit) ? Math.clamp(credit, 0, 1) : 0;
    }

    /** Diesel of Refinery 'n' Reactors or Create Diesel Generators, or any other mod's fluid tagged {@code #c:diesel}. */
    public static boolean isDiesel(FluidStack stack) {
        var id = BuiltInRegistries.FLUID.getKey(stack.getFluid());
        return id.getNamespace().equals("create_refinery_n_reactors") || id.getNamespace().equals("createdieselgenerators")
            ? id.getPath().equals("diesel") : stack.is(DIESEL);
    }

    public FluidStack fluid() {
        return wrapped.getFluid();
    }

    public double credit() {
        return credit;
    }

    public double available() {
        return (isDiesel(fluid()) ? wrapped.getFluidAmount() : 0) + credit;
    }

    public double consume(double requested) {
        if (!Double.isFinite(requested) || requested <= 0) {
            return 0;
        }
        double used = Math.min(requested, available());
        int prepaid = (int)Math.ceil(Math.max(0, used - credit));
        if (prepaid > 0) {
            credit += wrapped.drain(prepaid, FluidAction.EXECUTE).getAmount();
        }
        credit = Math.clamp(credit - used, 0, 1);
        dirty |= used > 0;
        return used;
    }

    @Override
    public int fill(FluidStack resource, FluidAction action) {
        int filled = super.fill(resource, action);
        dirty |= action.execute() && filled > 0;
        return filled;
    }

    @Override
    public FluidStack drain(int amount, FluidAction action) {
        FluidStack result = super.drain(amount, action);
        dirty |= action.execute() && !result.isEmpty();
        return result;
    }

    @Override
    public FluidStack drain(FluidStack resource, FluidAction action) {
        FluidStack result = super.drain(resource, action);
        dirty |= action.execute() && !result.isEmpty();
        return result;
    }

    @Override
    public void unmount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
        if (be instanceof UnderfloorBlockEntity tank) {
            tank.restoreFuel(fluid(), credit);
        }
    }

    @Override
    public boolean isDirty() {
        return dirty;
    }

    @Override
    public void markClean() {
        dirty = false;
    }

    @Override
    public void afterSync(Contraption contraption, BlockPos localPos) {
        if (contraption.getBlockEntityClientSide(localPos) instanceof UnderfloorBlockEntity tank) {
            tank.restoreFuel(fluid(), credit);
        }
    }
}
