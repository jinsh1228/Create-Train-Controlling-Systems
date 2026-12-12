package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.ScheduleInstruction;
import net.createmod.catnip.data.Pair;
import net.createfrontier.CreateFrontier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

public final class DispatchFollowInstruction extends ScheduleInstruction {
    private static final ResourceLocation ID = CreateTrainControl.location("follow_dispatch");

    public static void register() {
        Schedule.INSTRUCTION_TYPES.add(Pair.of(ID, DispatchFollowInstruction::new));
    }

    void bind(DispatchPlans.Plan plan, java.util.UUID train) {
        getData().putUUID("Plan", plan.id());
        getData().putUUID("Train", train);
        getData().putLong("Revision", plan.revision());
    }

    boolean matches(DispatchPlans.Plan plan, java.util.UUID train) {
        return getData().hasUUID("Plan") && plan.id().equals(getData().getUUID("Plan")) && installedFor(train)
            && plan.revision() == getData().getLong("Revision");
    }

    boolean installedFor(java.util.UUID train) {
        return getData().hasUUID("Train") && train.equals(getData().getUUID("Train"));
    }

    @Override
    public ResourceLocation getId() {
        return ID;
    }

    @Override
    public Pair<ItemStack, Component> getSummary() {
        return Pair.of(new ItemStack(Items.COMPASS), Component.translatable("create_train_controlling_systems.schedule.instruction.follow_dispatch"));
    }

    @Override
    public boolean supportsConditions() {
        return false;
    }

    @Override
    public DiscoveredPath start(ScheduleRuntime runtime, Level level) {
        if (installedFor(runtime.train.id) && runtime.schedule.entries.size() > 1) {
            runtime.currentEntry++;
        }
        return null;
    }
}
