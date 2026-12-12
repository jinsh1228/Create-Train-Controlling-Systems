package net.createtraincontrol.lcd.train;

import net.createtraincontrol.CreateTrainControl;

import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.TextScheduleInstruction;
import com.simibubi.create.foundation.utility.CreateLang;
import net.createfrontier.CreateFrontier;
import net.createmod.catnip.data.Pair;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Schedule instruction that names the stations a train is signed as heading towards, as in 「川崎・横浜方面」. It does
 * nothing to the train: {@link ScheduleSigns} reads it for the LCD.
 */
public class DirectionInstruction extends TextScheduleInstruction {
    public static final ResourceLocation ID = CreateTrainControl.location("direction");
    private static final String KEY = CreateTrainControl.MOD_ID + ".schedule.instruction.direction";

    /** Adds the instruction to Create's schedule screen. Call on the main thread: Create's list is a plain ArrayList. */
    public static void register() {
        Schedule.INSTRUCTION_TYPES.add(Pair.of(ID, DirectionInstruction::new));
    }

    public String direction() {
        return getLabelText();
    }

    @Override
    public ResourceLocation getId() {
        return ID;
    }

    @Override
    public Pair<ItemStack, Component> getSummary() {
        return Pair.of(icon(), Component.literal(getLabelText()));
    }

    @Override
    public ItemStack getSecondLineIcon() {
        return icon();
    }

    @Override
    public List<Component> getTitleAs(String type) {
        // Create's own text instructions look their summary up in Create's namespace.
        return List.of(Component.translatable(KEY + ".summary").withStyle(ChatFormatting.GOLD),
                CreateLang.translateDirect("generic.in_quotes", Component.literal(getLabelText())));
    }

    @Override
    public List<Component> getSecondLineTooltip(int slot) {
        return List.of(Component.translatable(KEY + ".tooltip"),
                Component.translatable(KEY + ".tooltip_1").withStyle(ChatFormatting.GRAY),
                Component.translatable(KEY + ".tooltip_2").withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public boolean supportsConditions() {
        return false;
    }

    @Override
    public DiscoveredPath start(ScheduleRuntime runtime, Level level) {
        runtime.state = ScheduleRuntime.State.PRE_TRANSIT;
        runtime.currentEntry++;
        return null;
    }

    private static ItemStack icon() {
        return new ItemStack(Items.OAK_SIGN);
    }
}
