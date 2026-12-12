package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import java.util.List;

import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.TextScheduleInstruction;
import net.createmod.catnip.data.Pair;
import net.createfrontier.CreateFrontier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

public final class RailServiceInstruction extends TextScheduleInstruction {
    static final ResourceLocation ID = CreateTrainControl.location("rail_service_pattern");

    public static void register() {
        Schedule.INSTRUCTION_TYPES.add(Pair.of(ID, RailServiceInstruction::new));
    }

    String pattern() { return getLabelText(); }

    @Override
    public ResourceLocation getId() { return ID; }

    @Override
    public Pair<ItemStack, Component> getSummary() {
        return Pair.of(new ItemStack(Items.MAP), Component.literal(pattern()));
    }

    @Override
    public ItemStack getSecondLineIcon() { return new ItemStack(Items.MAP); }

    @Override
    public List<Component> getSecondLineTooltip(int slot) {
        return List.of(Component.translatable("create_train_controlling_systems.schedule.instruction.rail_service_pattern.hint"));
    }

    @Override
    public boolean supportsConditions() { return false; }

    @Override
    public DiscoveredPath start(ScheduleRuntime runtime, Level level) {
        runtime.state = ScheduleRuntime.State.PRE_TRANSIT;
        runtime.currentEntry++;
        return null;
    }
}
