package net.createtraincontrol.lcd;

import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.schedule.condition.StationPoweredCondition;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import net.minecraft.nbt.CompoundTag;
import net.createtraincontrol.lcd.train.TrainSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TrainSnapshotTest {
    @Test
    void countsRemainingTimeAndReturnsUnknownForPausedOrNonTimedConditions() {
        var runtime = new ScheduleRuntime(null);
        var delay = new ScheduledDelay();
        delay.getData().putInt("Value", 15);
        var schedule = new Schedule();
        schedule.entries.add(new ScheduleEntry(new DestinationInstruction(), List.of(List.of(delay))));
        runtime.schedule = schedule;
        runtime.paused = false;
        runtime.state = ScheduleRuntime.State.POST_TRANSIT;
        runtime.conditionProgress.add(0);
        CompoundTag context = new CompoundTag();
        context.putInt("Time", 100);
        runtime.conditionContext.add(context);
        assertEquals(10.0, TrainSnapshot.departureSeconds(runtime));
        runtime.paused = true;
        assertNull(TrainSnapshot.departureSeconds(runtime));
        runtime.paused = false;
        context.putInt("Time", -900);
        assertEquals(60.0, TrainSnapshot.departureSeconds(runtime));
        schedule.entries.set(0, new ScheduleEntry(new DestinationInstruction(), List.of(List.of(new StationPoweredCondition()))));
        assertNull(TrainSnapshot.departureSeconds(runtime));
    }
}
