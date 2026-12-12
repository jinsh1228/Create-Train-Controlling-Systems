package net.createtraincontrol.block.entity;

import net.createtraincontrol.registry.CTBlocks;

import java.util.List;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.createfrontier.compat.display.MachineReadings;
import net.createfrontier.process.Reading;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

public class TrainMonitorBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation, MachineReadings {
    private TrainTraction.View view;
    private boolean preview;

    public TrainMonitorBlockEntity(BlockPos pos, BlockState state) {
        super(CTBlocks.TRAIN_MONITOR_ENTITY.get(), pos, state);
        setLazyTickRate(10);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) { }

    public TrainTraction.View view() {
        return view;
    }

    public void preview(TrainTraction.View example) {
        preview = true;
        view = example;
    }

    @Override
    public void lazyTick() {
        super.lazyTick();
        if (level == null || level.isClientSide() || preview) {
            return;
        }
        TrainTraction.View next = null;
        for (Direction direction : Direction.values()) {
            if (level.getBlockEntity(worldPosition.relative(direction)) instanceof StationBlockEntity station && station.getStation() != null) {
                var train = station.getStation().getPresentTrain();
                if (train != null && train.getCurrentStation() == station.getStation() && Math.abs(train.speed) < 1e-4) {
                    next = TrainTraction.view(train);
                    break;
                }
            }
        }
        if (!java.util.Objects.equals(view, next)) {
            view = next;
            notifyUpdate();
        }
    }

    @Override
    public String metricLabel(String key) {
        return switch (key) {
            case "speed" -> "train_speed";
            case "power" -> "train_grid_input";
            default -> key;
        };
    }

    @Override
    public Reading reading(String metric) {
        if (view == null || !view.powered()) {
            return null;
        }
        return switch (metric) {
            case "speed" -> new Reading(view.currentSpeed() * 72, view.nominalSpeed() * 72);
            case "voltage" -> new Reading(view.voltage(), 0);
            case "power" -> new Reading(view.electricWatts() / 1000, 0);
            case "battery_charge" -> view.batteries() <= 0 ? null : new Reading(view.batteryCharge(), view.batteries());
            case "train_max_speed" -> new Reading(view.maxSpeed() * 72, view.nominalSpeed() * 72);
            case "train_mass" -> new Reading(view.kilograms() / 1000, 0);
            case "train_regeneration" -> new Reading(view.regenerationWatts() / 1000, 0);
            case "train_output" -> new Reading(view.mechanicalWatts() / 1000, 0);
            case "train_current" -> new Reading(view.voltage() > 1 ? view.electricWatts() / view.voltage() : 0, 0);
            case "train_design_speed" -> new Reading(view.nominalSpeed() * 72, 0);
            case "train_acceleration" -> view.secondsTo95() < 0 ? null : new Reading(view.secondsTo95(), 0);
            case "train_coaches" -> new Reading(view.coaches(), 0);
            default -> null;
        };
    }

    @Override
    public Component statusText() {
        if (view == null || !view.enabled()) {
            return Component.literal("--");
        }
        return Component.translatable("machine.create_train_controlling_systems.monitor."
            + (!view.powered() ? "off" : view.usingBattery() ? "battery" : view.gridAvailable() ? "grid" : "standby"));
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (clientPacket && view != null) {
            tag.put("Telemetry", net.createtraincontrol.train.TrainMonitorData.save(view));
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        view = clientPacket && tag.contains("Telemetry") ? net.createtraincontrol.train.TrainMonitorData.load(tag.getCompound("Telemetry")) : null;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        tooltip.add(Component.translatable("block.create_train_controlling_systems.train_monitor"));
        if (view == null || !view.enabled()) {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.monitor.mount"));
        } else {
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.monitor.speed", Math.round(view.currentSpeed() * 72), Math.round(view.maxSpeed() * 72)));
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.monitor.goggle_voltage", Math.round(view.voltage())));
            tooltip.add(Component.translatable("machine.create_train_controlling_systems.monitor.display_link"));
        }
        return true;
    }
}
