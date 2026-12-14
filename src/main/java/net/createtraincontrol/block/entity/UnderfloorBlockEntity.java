package net.createtraincontrol.block.entity;

import net.createtraincontrol.registry.CTBlocks;

import java.util.List;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.createtraincontrol.block.UnderfloorBlock;
import net.createfrontier.compat.display.MachineReadings;
import net.createfrontier.process.Reading;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.UnderfloorKind;
import net.createtraincontrol.train.UnderfloorTankStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

public class UnderfloorBlockEntity extends CopycatBlockEntity implements IHaveGoggleInformation, MachineReadings {
    public static final int CAPACITY = 16_000;
    private double fuelCredit;
    private double batteryCharge;
    private com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour soundOption;
    private List<String> soundChoices;

    @Override
    public void addBehaviours(List<com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour> behaviours) {
        super.addBehaviours(behaviours);
        var kind = ((UnderfloorBlock)getBlockState().getBlock()).kind;
        soundChoices = net.createtraincontrol.train.sound.VvvfVariants.choices(kind);
        if (soundChoices.size() <= 1) {
            return;
        }
        var slot = new com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform.Sided() {
            @Override
            protected net.minecraft.world.phys.Vec3 getSouthLocation() {
                return net.createmod.catnip.math.VecHelper.voxelSpace(8, 8, 15);
            }

            @Override
            protected boolean isSideActive(BlockState state, net.minecraft.core.Direction face) {
                return face.getAxis().isHorizontal();
            }
        };
        soundOption = new com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour(
            Component.translatable(kind == net.createtraincontrol.train.UnderfloorKind.COMPRESSOR
                ? "machine.create_train_controlling_systems.train.release_sound" : "machine.create_train_controlling_systems.train.sound_profile"), this, slot) {
            @Override
            public com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard createBoard(
                net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
                return new com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard(label, soundChoices.size() - 1, 1,
                    com.google.common.collect.ImmutableList.of(Component.translatable("machine.create_train_controlling_systems.train.profile_options")),
                    new com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsFormatter(value -> profileName(value.value())));
            }
        };
        soundOption.between(0, soundChoices.size() - 1).withFormatter(i -> profileName(i).getString()).withCallback(i -> notifyUpdate()).requiresWrench();
        behaviours.add(soundOption);
    }

    private net.minecraft.network.chat.MutableComponent profileName(int index) {
        return Component.translatable("machine.create_train_controlling_systems.train.profile." + soundChoices.get(Math.clamp(index, 0, soundChoices.size() - 1)));
    }

    public String soundProfile() {
        return soundChoices.isEmpty() ? "" : soundChoices.get(soundOption == null ? 0 : Math.clamp(soundOption.value, 0, soundChoices.size() - 1));
    }

    public void soundProfile(String id) {
        if (soundOption != null) {
            soundOption.setValue(Math.max(0, soundChoices.indexOf(net.createtraincontrol.train.sound.VvvfVariants.canonical(id))));
        }
    }

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        tag.putString("SoundProfile", soundProfile());
    }

    private UnderfloorKind kind() {
        return ((UnderfloorBlock) getBlockState().getBlock()).kind;
    }

    @Override
    public Reading reading(String metric) {
        var kind = kind();
        return switch (metric) {
            case "power" -> new Reading(kind.watts / 1000, kind.watts / 1000);
            case "battery_charge" -> kind == UnderfloorKind.BATTERY ? new Reading(batteryCharge(), 1) : null;
            case "feed_0" -> new Reading(tank().getFluidAmount() + fuelCredit(), tank().getCapacity());
            default -> null;
        };
    }

    @Override
    public Component statusText() {
        return Component.literal("--");
    }

    @Override
    public String metricLabel(String key) {
        return key.equals("power") ? kind() == UnderfloorKind.BATTERY ? "battery_output_limit" : "traction_rating" : key;
    }

    /** The power reading is the unit's rating. */
    @Override
    public boolean powerTrend() {
        return false;
    }

    public double batteryCharge() {
        return batteryCharge;
    }

    public void restoreBattery(double charge) {
        batteryCharge = Double.isFinite(charge) ? Math.clamp(charge, 0, 1) : 0;
        notifyUpdate();
    }
    private final FluidTank tank = new net.createfrontier.process.GradeFluidTank(CAPACITY, UnderfloorTankStorage::isDiesel) {
        @Override
        protected void onContentsChanged() {
            if (level != null) {
                notifyUpdate();
            }
        }
    };

    public UnderfloorBlockEntity(BlockPos pos, BlockState state) {
        super(CTBlocks.UNDERFLOOR_ENTITY.get(), pos, state);
    }

    public FluidTank tank() {
        return tank;
    }

    public double fuelCredit() {
        return fuelCredit;
    }

    public void restoreFuel(FluidStack fluid, double credit) {
        fuelCredit = Double.isFinite(credit) ? Math.clamp(credit, 0, 1) : 0;
        tank.setFluid(fluid.copy());
        notifyUpdate();
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.put("Fuel", tank.writeToNBT(registries, new CompoundTag()));
        tag.putDouble("FuelCredit", fuelCredit);
        tag.putDouble("BatteryCharge", batteryCharge);
        tag.putString("SoundProfile", soundProfile());
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (soundOption != null) {
            soundOption.value = Math.max(0, soundChoices.indexOf(net.createtraincontrol.train.sound.VvvfVariants.canonical(tag.getString("SoundProfile"))));
        }
        tank.readFromNBT(registries, tag.getCompound("Fuel"));
        double savedCredit = tag.getDouble("FuelCredit");
        fuelCredit = Double.isFinite(savedCredit) ? Math.clamp(savedCredit, 0, 1) : 0;
        batteryCharge = Double.isFinite(tag.getDouble("BatteryCharge")) ? Math.clamp(tag.getDouble("BatteryCharge"), 0, 1) : 0;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        var kind = ((UnderfloorBlock)getBlockState().getBlock()).kind;
        tooltip.add(Component.translatable("block.create_train_controlling_systems." + kind.id));
        if (kind == UnderfloorKind.BATTERY) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.battery_charge", Math.round(batteryCharge * 100)));
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.battery_rating"));
        } else if (kind == UnderfloorKind.TANK) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.fuel", tank.getFluidAmount(), CAPACITY));
        } else if (kind == UnderfloorKind.ATS) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.ats"));
        } else if (kind == UnderfloorKind.COMPRESSOR) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.compressor"));
        } else if (kind == UnderfloorKind.RESISTOR) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.resistor", Math.round(kind.watts / 1000), Math.round(kind.efficiency * 100)));
        } else {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.rated", Math.round(kind.watts / 1000)));
        }
        if (!soundProfile().isEmpty()) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.profile." + soundProfile()));
        }
        tooltip.add(Component.translatable("machine.create_train_controlling_systems.train.floor"));
        return true;
    }
}
