package net.createtraincontrol.announce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import net.createtraincontrol.announce.BroadcastRule.Kind;
import net.createtraincontrol.announce.BroadcastRule.Trigger;

class BroadcastRuleTest {
    @Test
    void stationNamesAreReadWithoutTheirPlatform() {
        for (String[] pair : new String[][] {{"東京 1番線", "東京"}, {"新宿３番線", "新宿"}, {"大宮(2番のりば)", "大宮"}, {"品川", "品川"}, {"12番線", "12番線"}}) {
            org.junit.jupiter.api.Assertions.assertEquals(pair[1], TrainBroadcasts.withoutPlatform(pair[0]), pair[0]);
        }
    }

    @Test
    void globMatchesCaseInsensitiveWithWildcards() {
        assertTrue(Glob.matches("", "Anything"));
        assertTrue(Glob.matches("tokyo*", "Tokyo Central"));
        assertTrue(Glob.matches("?ast", "East"));
        assertFalse(Glob.matches("tokyo", "Tokyo Central"));
        assertFalse(Glob.matches("a?c", "ac"));
    }

    @Test
    void ruleSurvivesNbtRoundTripAndKeepsAudioHashOnly() {
        String hash = "a".repeat(64);
        BroadcastRule rule = new BroadcastRule(UUID.randomUUID(), Kind.INTERIOR, "S*", "Line 1", "Express",
            List.of(Part.file(hash), Part.word(Var.DESTINATION), Part.text("次は{station}です"), Part.pause(400)), 70, 60,
            Trigger.PROGRESS, 50, true).clean();
        assertEquals(rule, BroadcastRule.load(rule.save()));
        assertEquals("", new BroadcastRule(UUID.randomUUID(), Kind.INTERIOR, "", "", "", List.of(Part.file("../etc/passwd")), 100, 10,
            Trigger.ARRIVAL, 0, false).clean().parts().get(0).audio());
    }

    @Test
    void cleanBringsEveryFieldIntoRange() {
        BroadcastRule rule = new BroadcastRule(null, null, "x".repeat(500), "a\nb", null, null, 900, 5000, null, -3, false).clean();
        assertEquals("", rule.station() + rule.line());
        assertEquals(100, rule.volume());
        assertEquals(BroadcastRule.MAX_RANGE, rule.range());
        assertEquals(0, rule.value());
    }

    @Test
    void oldTimedInteriorAnnouncementsBecomeOnLeavingOrBeforeArrival() {
        for (Trigger leaving : new Trigger[] {Trigger.DEPARTURE, Trigger.AFTER_DEPARTURE, Trigger.PROGRESS}) {
            assertEquals(Kind.INTERIOR, new BroadcastRule(UUID.randomUUID(), Kind.INTERIOR, "", "", "", List.of(), 100, 32,
                leaving, 30, true).clean().kind());
        }
        for (Trigger arriving : new Trigger[] {Trigger.ARRIVAL, Trigger.BEFORE_ARRIVAL}) {
            BroadcastRule rule = new BroadcastRule(UUID.randomUUID(), Kind.INTERIOR, "", "", "", List.of(), 100, 32,
                arriving, 30, true).clean();
            assertEquals(Kind.INTERIOR_ARRIVING, rule.kind());
            assertEquals(0, rule.value());
            assertEquals(rule, rule.clean());
            assertEquals(rule, BroadcastRule.load(rule.save()));
        }
        assertEquals(Kind.INTERIOR, BroadcastRule.create(Kind.INTERIOR, true).kind());
    }

    @Test
    void ruleMatchesStationByPattern() {
        BroadcastRule rule = new BroadcastRule(UUID.randomUUID(), Kind.APPROACH, "Central*", "Blue", "", List.of(), 100, 48,
            Trigger.BEFORE_ARRIVAL, 20, false);
        assertTrue(rule.forStation("Central Station"));
        assertFalse(rule.forStation("North"));
    }

    @Test
    void oneWayDetectorOnlyCountsTrainsHeadingTheWayItFaces() {
        assertTrue(TrainSignals.counts(true, true));
        assertFalse(TrainSignals.counts(true, false));
        assertTrue(TrainSignals.counts(false, true));
        assertTrue(TrainSignals.counts(false, false));
    }

    @Test
    void partsSurviveTheWire() {
        BroadcastRule rule = new BroadcastRule(UUID.randomUUID(), Kind.DEPARTURE, "", "", "", List.of(Part.word(Var.CATEGORY),
            Part.text("x"), Part.pause(250), Part.file("b".repeat(64))), 80, 40, Trigger.ARRIVAL, 0, true).clean();
        var buf = io.netty.buffer.Unpooled.buffer();
        BroadcastRule.CODEC.encode(buf, rule);
        assertEquals(rule, BroadcastRule.CODEC.decode(buf));
    }

    @Test
    void ruleOfAnEarlierVersionBecomesOneWithItsFileAsTheOnlyPart() {
        net.minecraft.nbt.CompoundTag old = new net.minecraft.nbt.CompoundTag();
        old.putUUID("Id", UUID.randomUUID());
        old.putString("Kind", "departure_announcement");
        old.putString("Audio", "c".repeat(64));
        BroadcastRule rule = BroadcastRule.load(old);
        assertEquals(Kind.DEPARTURE, rule.kind());
        assertEquals(List.of(Part.file("c".repeat(64))), rule.parts());
    }

    @Test
    void anEarlierMelodyAndAnnouncementOfAStationBecomeOneRuleMelodyFirst() {
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (String[] entry : new String[][] {{"approach_announcement", "a"}, {"approach_melody", "b"}}) {
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            tag.putUUID("Id", UUID.randomUUID());
            tag.putString("Kind", entry[0]);
            tag.putString("Station", "S");
            tag.putString("Audio", entry[1].repeat(64));
            list.add(tag);
        }
        List<BroadcastRule> rules = BroadcastRules.loadRules(list);
        assertEquals(1, rules.size());
        assertEquals(List.of(Part.file("b".repeat(64)), Part.file("a".repeat(64))), rules.get(0).parts());
    }

    @Test
    void speechScriptIsOneTextPartALineAndIdleKeepsAMinimumInterval() {
        BroadcastRule rule = BroadcastRule.create(Kind.IDLE, true).withScript("ご案内いたします。\n\n  {駅}駅です。 \r\n" + "x".repeat(300));
        assertEquals(List.of("ご案内いたします。", "{駅}駅です。", "x".repeat(Part.MAX_TEXT)), rule.lines());
        assertTrue(rule.synth());
        assertEquals(180, rule.value());
        assertEquals(BroadcastRule.MIN_IDLE_SECONDS, new BroadcastRule(rule.id(), Kind.IDLE, "", "", "", rule.parts(), 100, 48,
            Trigger.ARRIVAL, 1, true).clean().value());
        assertEquals(rule, BroadcastRule.load(rule.save()));
    }

    @Test
    void doorsOpenOnTheSideTheStationSetsForTheWayTrainsStop() {
        var east = net.minecraft.core.Direction.EAST;
        var doors = com.simibubi.create.content.decoration.slidingDoor.DoorControl.class;
        assertEquals("左側", TrainBroadcasts.doorSide(east, Enum.valueOf(doors, "NORTH")));
        assertEquals("右側", TrainBroadcasts.doorSide(east, Enum.valueOf(doors, "SOUTH")));
        assertEquals("両側", TrainBroadcasts.doorSide(east, Enum.valueOf(doors, "ALL")));
        assertEquals("", TrainBroadcasts.doorSide(east, Enum.valueOf(doors, "NONE")));
        assertEquals("", TrainBroadcasts.doorSide(east, Enum.valueOf(doors, "EAST")));
        assertEquals("右側", TrainBroadcasts.doorSide(net.minecraft.core.Direction.NORTH, Enum.valueOf(doors, "EAST")));
        assertEquals("お出口は右側です", new Var.Values("", "", "", "", "", "右側").fill("お出口は{ドア}です"));
        assertTrue(new Var.Values("", "", "", "", "", "").lacks("お出口は{doors}です"));
    }

    @Test
    void soundsBeforeAndAfterTheLinesSurviveEditingTheScript() {
        String chime = "a".repeat(64), melody = "b".repeat(64);
        BroadcastRule rule = BroadcastRule.create(Kind.APPROACH, true).withScript("一\n二", chime, melody);
        assertEquals(List.of(Part.file(chime), Part.text("一"), Part.text("二"), Part.file(melody)), rule.parts());
        assertEquals(List.of("一", "二"), rule.lines());
        rule = rule.withScript("三");
        assertEquals(List.of(Part.file(chime), Part.text("三"), Part.file(melody)), rule.parts());
        BroadcastRule afterOnly = rule.withScript("", "", melody);
        assertEquals("", afterOnly.soundBefore());
        assertEquals(melody, afterOnly.soundAfter());
        BroadcastRule beforeOnly = rule.withScript("", chime, "");
        assertEquals(List.of(Part.file(chime)), beforeOnly.parts());
        assertEquals("", beforeOnly.soundAfter());
        assertEquals(BroadcastRule.MAX_PARTS, rule.withScript("x\n".repeat(40), chime, melody).parts().size());
        assertEquals(melody, rule.withScript("x\n".repeat(40), chime, melody).soundAfter());
        assertEquals(rule, BroadcastRule.load(rule.save()));
    }

    @Test
    void aLateTrainCutsItsDepartureMelodyByTheDelayButPlaysSomeOfIt() {
        assertEquals(600, TrainBroadcasts.shortened(600, 0));
        assertEquals(400, TrainBroadcasts.shortened(600, 200));
        assertEquals(TrainBroadcasts.MIN_MELODY_TICKS, TrainBroadcasts.shortened(600, 10_000));
        assertEquals(60, TrainBroadcasts.shortened(60, 10_000));
    }

    @Test
    void aLateTrainCutsOnlyTheMelodyAndPlaysTheLinesAfterIt() {
        // 600 ticks of which the last 200 are the lines after the melody: only the 400 before them are cut
        assertEquals(600, TrainBroadcasts.held(600, 200, 0));
        assertEquals(500, TrainBroadcasts.held(600, 200, 100));
        assertEquals(TrainBroadcasts.MIN_MELODY_TICKS + 200, TrainBroadcasts.held(600, 200, 10_000));
        BroadcastRule departure = BroadcastRule.create(Kind.DEPARTURE, true).withScript("一\n二", "melody", "");
        assertEquals(List.of("一", "二"), departure.afterMelody().lines());
        assertEquals("", departure.afterMelody().soundBefore());
        BroadcastRule spoken = BroadcastRule.create(Kind.DEPARTURE, true).withScript("一", "", "");
        assertEquals(spoken.parts(), spoken.afterMelody().parts());
    }

    @Test
    void speakerPlaysForItsStationAndPlatform() {
        var one = new StationNames.Name("Central", "1");
        assertTrue(StationNames.plays("Central", "1", one));
        assertTrue(StationNames.plays("Central", "", one));
        assertFalse(StationNames.plays("Central", "2", one));
        assertFalse(StationNames.plays("North", "", one));
        assertFalse(StationNames.plays("", "", one));
    }

    @Test
    void cleanDropsTheFiltersAndKeepsVolumeAndRange() {
        BroadcastRule rule = new BroadcastRule(UUID.randomUUID(), Kind.ARRIVAL, "Central*", "Blue", "Local", List.of(), 70, 20,
            Trigger.BEFORE_ARRIVAL, 15, true).clean();
        assertEquals("", rule.station() + rule.line() + rule.category());
        assertEquals(70, rule.volume());
        assertEquals(20, rule.range());
        assertEquals(Trigger.DEPARTURE, rule.trigger());
        assertEquals(0, rule.value());
        assertFalse(rule.ready(true));
        assertTrue(rule.withScript("hello").ready(true));
        assertFalse(rule.withScript("hello").ready(false));
    }

    @Test
    void approachLoopsItsClosingMelodyOnly() {
        String chime = "a".repeat(64), melody = "b".repeat(64);
        BroadcastRule approach = BroadcastRule.create(Kind.APPROACH, true).withScript("x", chime, melody);
        assertEquals(List.of(chime, "s", "loop:", melody), approach.loopingMelody(List.of(chime, "s", melody)));
        BroadcastRule spoken = BroadcastRule.create(Kind.APPROACH, true).withScript("x", chime, "");
        assertEquals(List.of(chime, "s"), spoken.loopingMelody(List.of(chime, "s")));
        BroadcastRule arrival = BroadcastRule.create(Kind.ARRIVAL, true).withScript("", "", melody);
        assertEquals(List.of(melody), arrival.loopingMelody(List.of(melody)));
        assertEquals(0, approach.value());
    }

    @Test
    void choosingASoundOnTheConsoleKeepsTheLines() {
        String chime = "a".repeat(64), melody = "b".repeat(64);
        BroadcastRule rule = BroadcastRule.create(BroadcastRule.Kind.DEPARTURE, true).withScript("ドアが閉まります\nご注意ください", "", "");
        BroadcastRule melodyFirst = rule.withScript(String.join("\n", rule.lines()), melody, rule.soundAfter());
        assertEquals(java.util.List.of("ドアが閉まります", "ご注意ください"), melodyFirst.lines());
        assertEquals(melody, melodyFirst.soundBefore());
        BroadcastRule both = melodyFirst.withScript(String.join("\n", melodyFirst.lines()), chime, melody);
        assertEquals(chime, both.soundBefore());
        assertEquals(melody, both.soundAfter());
        assertEquals(melodyFirst.lines(), both.lines());
    }

    @Test
    void aSpeakerWithTheApproachRemovedSaysNoTerminalApproachEither() {
        BroadcastRule approach = BroadcastRule.create(BroadcastRule.Kind.APPROACH, true);
        BroadcastRule terminal = BroadcastRule.create(BroadcastRule.Kind.TERMINAL_APPROACH, true);
        BroadcastRule arrival = BroadcastRule.create(BroadcastRule.Kind.ARRIVAL, true);
        var none = PlatformSpeakerBlock.Entity.NONE;
        var removed = java.util.Map.of(BroadcastRule.Kind.APPROACH, none);
        assertEquals(false, PlatformSpeakerBlock.Entity.says(removed, approach));
        assertEquals(false, PlatformSpeakerBlock.Entity.says(removed, terminal));
        assertEquals(true, PlatformSpeakerBlock.Entity.says(removed, arrival));
        // a terminal approach set of its own still plays; a speaker with nothing set says everything
        assertEquals(true, PlatformSpeakerBlock.Entity.says(java.util.Map.of(BroadcastRule.Kind.APPROACH, none,
            BroadcastRule.Kind.TERMINAL_APPROACH, terminal.id()), terminal));
        assertEquals(true, PlatformSpeakerBlock.Entity.says(java.util.Map.of(), terminal));
        assertEquals(true, PlatformSpeakerBlock.Entity.says(java.util.Map.of(BroadcastRule.Kind.APPROACH, approach.id()), terminal));
    }

    @Test
    void interiorSkipsConsecutiveTechnicalStopsAndOnlyWrapsOnCyclicSchedules() {
        var calls = List.of(true, false, false, true, false);
        assertEquals(3, TrainBroadcasts.nextPassengerIndex(1, calls.size(), false, calls::get));
        assertEquals(3, TrainBroadcasts.nextPassengerIndex(2, calls.size(), false, calls::get));
        assertEquals(-1, TrainBroadcasts.nextPassengerIndex(4, calls.size(), false, calls::get));
        assertEquals(0, TrainBroadcasts.nextPassengerIndex(4, calls.size(), true, calls::get));
        assertEquals(-1, TrainBroadcasts.nextPassengerIndex(1, 3, true, i -> false));
    }

    @Test
    void theStopsVariablesListTheStopsAfterTheStationBeforeTheTerminus() {
        var stops = java.util.List.of("新宿", "代々木", "原宿", "渋谷", "恵比寿");
        var after = TrainBroadcasts.stopsAfter(stops, "代々木", "恵比寿");
        assertEquals(java.util.List.of("原宿", "渋谷", "恵比寿"), after);
        assertEquals("原宿、渋谷", TrainBroadcasts.between(after, "恵比寿"));
        // the next stop is the terminus: no stops on the way, so a line with {途中の停車駅} is not read
        var last = TrainBroadcasts.stopsAfter(stops, "渋谷", "恵比寿");
        assertEquals(java.util.List.of("恵比寿"), last);
        assertEquals("", TrainBroadcasts.between(last, "恵比寿"));
        Var.Values values = new Var.Values("", "", "恵比寿", "", "渋谷", "", "恵比寿", "", java.util.Map.of());
        assertTrue(values.lacks("途中、{途中の停車駅}に止まります"));
        assertEquals("次は恵比寿に止まります", values.fill("次は{次の停車駅}に止まります"));
        // not on the schedule, or the terminus itself: nothing
        assertEquals(java.util.List.of(), TrainBroadcasts.stopsAfter(stops, "品川", "恵比寿"));
        assertEquals(java.util.List.of(), TrainBroadcasts.stopsAfter(stops, "恵比寿", "恵比寿"));
        // a loop stops listing once it comes round to the station again
        assertEquals(java.util.List.of("B", "C"), TrainBroadcasts.stopsAfter(java.util.List.of("A", "B", "C", "A", "B"), "A", ""));
    }

    @Test
    void inTheTrainTheNextStopIsTheStopItIsHeadingFor() {
        var stops = java.util.List.of("新宿", "代々木", "原宿", "渋谷", "恵比寿");
        var onward = TrainBroadcasts.onward(TrainBroadcasts.stopsAfter(stops, "原宿", "恵比寿"), "原宿", true);
        assertEquals("原宿", onward.getFirst());
        assertEquals("原宿、渋谷", TrainBroadcasts.between(onward, "恵比寿"));
        // heading for the terminus: it is the next stop, with none on the way
        var last = TrainBroadcasts.onward(TrainBroadcasts.stopsAfter(stops, "恵比寿", "恵比寿"), "恵比寿", true);
        assertEquals(java.util.List.of("恵比寿"), last);
        assertEquals("", TrainBroadcasts.between(last, "恵比寿"));
        // at a platform it stays the stop after the station
        assertEquals("渋谷", TrainBroadcasts.onward(TrainBroadcasts.stopsAfter(stops, "原宿", "恵比寿"), "原宿", false).getFirst());
    }
}
