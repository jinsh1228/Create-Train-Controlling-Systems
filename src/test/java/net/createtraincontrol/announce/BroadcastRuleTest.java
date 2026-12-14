package net.createtraincontrol.announce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import net.createtraincontrol.announce.BroadcastRule.Kind;
import net.createtraincontrol.announce.BroadcastRule.Trigger;
import net.createtraincontrol.announce.BroadcastRule.Trip;

class BroadcastRuleTest {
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
        BroadcastRule rule = new BroadcastRule(UUID.randomUUID(), Kind.INTERIOR, "S*", "Line 1", "Express", hash, 70, 60,
            Trigger.PROGRESS, 50).clean();
        assertEquals(rule, BroadcastRule.load(rule.save()));
        assertEquals("", new BroadcastRule(UUID.randomUUID(), Kind.INTERIOR, "", "", "", "../etc/passwd", 100, 10,
            Trigger.ARRIVAL, 0).clean().audio());
    }

    @Test
    void cleanBringsEveryFieldIntoRange() {
        BroadcastRule rule = new BroadcastRule(null, null, "x".repeat(500), "a\nb", null, null, 900, 5000, null, -3).clean();
        assertEquals(BroadcastRule.MAX_PATTERN, rule.station().length());
        assertEquals("ab", rule.line());
        assertEquals(100, rule.volume());
        assertEquals(BroadcastRule.MAX_RANGE, rule.range());
        assertEquals(0, rule.value());
    }

    @Test
    void triggersFireAtTheirPointOfTheTrip() {
        Trip waiting = new Trip(false, false, 0, 0, Double.POSITIVE_INFINITY);
        Trip underway = new Trip(true, false, 12, 0.4, 30);
        Trip arrived = new Trip(false, true, 60, 1, 0);
        assertTrue(Trigger.DEPARTURE.ready(0, underway));
        assertFalse(Trigger.DEPARTURE.ready(0, waiting));
        assertTrue(Trigger.AFTER_DEPARTURE.ready(10, underway));
        assertFalse(Trigger.AFTER_DEPARTURE.ready(15, underway));
        assertTrue(Trigger.PROGRESS.ready(40, underway));
        assertFalse(Trigger.PROGRESS.ready(41, underway));
        assertTrue(Trigger.BEFORE_ARRIVAL.ready(30, underway));
        assertFalse(Trigger.BEFORE_ARRIVAL.ready(20, underway));
        assertTrue(Trigger.ARRIVAL.ready(0, arrived));
    }

    @Test
    void ruleMatchesTrainAndStationByPattern() {
        BroadcastRule rule = new BroadcastRule(UUID.randomUUID(), Kind.APPROACH_MELODY, "Central*", "Blue", "", "", 100, 48,
            Trigger.BEFORE_ARRIVAL, 20);
        assertTrue(rule.forTrain("Blue", "Local"));
        assertFalse(rule.forTrain("Red", "Local"));
        assertTrue(rule.forStation("Central Station"));
        assertFalse(rule.forStation("North"));
    }

    @Test
    void detectorChannelIsActiveWhileAnyTrainIsOverIt() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        Map<UUID, String> channels = Map.of(a, "gate", b, "");
        assertEquals(Set.of("gate"), TrainSignals.activeChannels(channels, java.util.List.of(Set.of(a, b))));
        assertEquals(Set.of(), TrainSignals.activeChannels(channels, java.util.List.of(Set.of(b))));
    }
}
