package net.createtraincontrol.lcd.train;

import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.ChangeTitleInstruction;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;

import java.util.List;
import java.util.regex.Pattern;

/**
 * What a schedule signs a train as between its stops: the direction of a {@link DirectionInstruction} and the
 * destination of Create's Change Title instruction. An instruction counts from the stop after it, when the train arrives
 * there, until the next instruction of its kind. That is the stop Railways Navigator gives a title to, so a departure
 * board and the train agree. An instruction with an empty text ends the one before it.
 */
public final class ScheduleSigns {
    private static final Pattern SUFFIX = Pattern.compile("方面\\s*(ゆき|行き|行)?$");
    private static final Pattern SEPARATOR = Pattern.compile("[・、,]");

    /** Either text is null where the schedule sets none. The direction is kept without a trailing 「方面」. */
    public record Signs(String direction, String destination) {
        public static final Signs NONE = new Signs(null, null);

        /** The stations a direction names, as 「川崎・横浜」 names two. */
        public List<String> directionStations() {
            return direction == null ? List.of() : SEPARATOR.splitAsStream(direction).map(String::strip).filter(part -> !part.isEmpty()).toList();
        }
    }

    private ScheduleSigns() {}

    /** The signs of the train now: those of the stop it stands at or left last, or of its first stop on the way there. */
    public static Signs of(ScheduleRuntime runtime) {
        var schedule = runtime.getSchedule();
        if (schedule == null || runtime.completed) {
            return Signs.NONE;
        }
        int size = schedule.entries.size();
        int from = Math.min(runtime.currentEntry - (runtime.state == ScheduleRuntime.State.POST_TRANSIT ? 0 : 1), size - 1);
        for (int step = 0; step < size; step++) {
            int index = from - step;
            if (index < 0) {
                if (!schedule.cyclic) {
                    break;
                }
                index += size;
            }
            if (schedule.entries.get(index).instruction instanceof DestinationInstruction) {
                return at(schedule, index);
            }
        }
        for (int index = 0; index < size; index++) {
            if (schedule.entries.get(index).instruction instanceof DestinationInstruction) {
                return at(schedule, index);
            }
        }
        return Signs.NONE;
    }

    /** The signs at the stop that is entry {@code stop} of the schedule: the nearest instructions before it. */
    public static Signs at(Schedule schedule, int stop) {
        String direction = null;
        String destination = null;
        int size = schedule.entries.size();
        for (int step = 1; step < size && (direction == null || destination == null); step++) {
            int index = stop - step;
            if (index < 0) {
                if (!schedule.cyclic) {
                    break;
                }
                index += size;
            }
            var instruction = schedule.entries.get(index).instruction;
            if (direction == null && instruction instanceof DirectionInstruction sign) {
                direction = sign.direction();
            }
            if (destination == null && instruction instanceof ChangeTitleInstruction title) {
                destination = title.getScheduleTitle();
            }
        }
        return new Signs(direction == null ? null : clean(SUFFIX.matcher(direction.strip()).replaceFirst("")), clean(destination));
    }

    /** Schedules arrive from clients: the text is trimmed and cut to {@link StationNames#MAX_LENGTH}; null when unusable. */
    private static String clean(String text) {
        if (text == null || text.isBlank() || text.codePoints().anyMatch(Character::isISOControl)) {
            return null;
        }
        text = text.strip();
        return text.codePointCount(0, text.length()) <= StationNames.MAX_LENGTH ? text
                : text.substring(0, text.offsetByCodePoints(0, StationNames.MAX_LENGTH));
    }
}
