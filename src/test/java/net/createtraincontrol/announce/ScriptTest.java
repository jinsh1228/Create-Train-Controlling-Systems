package net.createtraincontrol.announce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.createtraincontrol.announce.audio.AudioClip;
import net.createtraincontrol.announce.audio.ServerAudio;
import org.junit.jupiter.api.Test;

class ScriptTest {
    private static final String CHIME = "1".repeat(64);
    private static final String LINE = "2".repeat(64);
    private static final String RAPID = "3".repeat(64);
    private static final Var.Values VALUES = new Var.Values("1番線", "快速", "東京", "中央線", "新宿", "右側");

    private static Map<String, Float> seconds() {
        return Map.of(CHIME, 2f, LINE, 1.5f, RAPID, 0.5f);
    }

    private static Script.Resolved resolve(List<Part> parts, Var.Values values, Map<String, String> dictionary, List<String> spoken) {
        return Script.resolve(parts, values, dictionary, id -> seconds().getOrDefault(id, 0f), text -> {
            spoken.add(text);
            return Optional.of(new AudioClip(AudioClipIds.of(text), text, 1f, 10));
        });
    }

    private static final class AudioClipIds {
        static String of(String text) {
            return String.format("%064x", Math.abs(text.hashCode()));
        }
    }

    @Test
    void recordedWordsComeFirstAndSpeechFillsWhatIsNotRecorded() {
        List<String> spoken = new ArrayList<>();
        Map<String, String> dictionary = Script.index(List.of(new Word(Var.CATEGORY, "快速", RAPID)));
        Script.Resolved script = resolve(List.of(Part.file(CHIME), Part.word(Var.CATEGORY), Part.word(Var.DESTINATION)), VALUES, dictionary, spoken);
        assertEquals(List.of(CHIME, RAPID, AudioClipIds.of("東京")), script.parts());
        assertEquals(List.of("東京"), spoken);
        assertEquals(2 + 0.5 + 1, script.seconds(), 1e-9);
    }

    @Test
    void dictionaryLookupIgnoresCaseAndBlanks() {
        Map<String, String> dictionary = Script.index(List.of(new Word(Var.DESTINATION, " Tokyo ", LINE)));
        Script.Resolved script = resolve(List.of(Part.word(Var.DESTINATION)), VALUES.withPlatform("1"), dictionary, new ArrayList<>());
        assertEquals(List.of(AudioClipIds.of("東京")), script.parts());
        Var.Values english = new Var.Values("", "", "tokyo", "", "", "");
        assertEquals(List.of(LINE), resolve(List.of(Part.word(Var.DESTINATION)), english, dictionary, new ArrayList<>()).parts());
    }

    @Test
    void textFillsItsVariablesAndIsLeftOutWhenOneHasNoValue() {
        List<String> spoken = new ArrayList<>();
        Script.Resolved script = resolve(List.of(Part.text("まもなく、{platform}に、{category}、{destination}行きが到着します。")), VALUES, Map.of(), spoken);
        assertEquals(List.of("まもなく、1番線に、快速、東京行きが到着します。"), spoken);
        assertEquals(1, script.parts().size());
        spoken.clear();
        assertTrue(resolve(List.of(Part.text("{番線}です")), VALUES.withPlatform(""), Map.of(), spoken).isEmpty());
        assertTrue(spoken.isEmpty());
    }

    @Test
    void unplayablePartsAreLeftOutAndPausesCount() {
        Script.Resolved script = Script.resolve(List.of(Part.file(""), Part.word(Var.LINE), Part.pause(500), Part.file(CHIME)),
            Var.Values.NONE, Map.of(), id -> seconds().getOrDefault(id, 0f), text -> Optional.empty());
        assertEquals(List.of(ServerAudio.pause(500), CHIME), script.parts());
        assertEquals(2.5, script.seconds(), 1e-9);
    }

    @Test
    void anUnknownLengthIsAssumedAndTheScriptIsCapped() {
        Script.Resolved script = Script.resolve(java.util.Collections.nCopies(20, Part.file("9".repeat(64))), Var.Values.NONE, Map.of(),
            id -> 0f, text -> Optional.empty());
        assertEquals(Script.MAX_SECONDS, script.seconds(), 1e-9);
    }

    @Test
    void textToSpeechWaitsWhenNotReadySoThePartIsSkipped() {
        Script.Resolved script = Script.resolve(List.of(Part.text("a"), Part.file(CHIME)), Var.Values.NONE, Map.of(), id -> 2f,
            text -> Optional.empty());
        assertEquals(List.of(CHIME), script.parts());
    }

    @Test
    void anInteriorAnnouncementPlaysItsChimeBeforeTheSpokenLines() {
        List<String> spoken = new ArrayList<>();
        BroadcastRule rule = BroadcastRule.create(BroadcastRule.Kind.INTERIOR, true).withScript("まもなく{駅}です。\nお出口は{ドア}です。", CHIME, "");
        Script.Resolved script = resolve(rule.parts(), VALUES, Map.of(), spoken);
        assertEquals(List.of(CHIME, AudioClipIds.of("まもなく新宿です。"), AudioClipIds.of("お出口は右側です。")), script.parts());
        assertEquals(List.of("まもなく新宿です。", "お出口は右側です。"), spoken);
    }

    @Test
    void stationsAreSpokenByTheirKanaButRecordedWordsAreFoundByTheWrittenName() {
        var values = new Var.Values("1番線", "快速", "とうきょう", "中央線", "しんじゅく", "右側",
            Map.of(Var.DESTINATION, "東京", Var.STATION, "新宿"));
        Map<String, String> dictionary = Script.index(List.of(new Word(Var.DESTINATION, "東京", LINE)));
        List<String> spoken = new ArrayList<>();
        Script.Resolved script = resolve(List.of(Part.word(Var.DESTINATION), Part.word(Var.STATION), Part.text("{station}です")),
            values, dictionary, spoken);
        assertEquals(List.of(LINE, AudioClipIds.of("しんじゅく"), AudioClipIds.of("しんじゅくです")), script.parts());
        assertEquals(List.of("しんじゅく", "しんじゅくです"), spoken);
        assertEquals("新宿", values.withPlatform("2").written(Var.STATION));
    }

    @Test
    void aSpeakerWithABroadcastSetForAKindSaysOnlyThatOne() {
        BroadcastRule set = BroadcastRule.create(BroadcastRule.Kind.APPROACH, true);
        BroadcastRule other = BroadcastRule.create(BroadcastRule.Kind.APPROACH, true);
        BroadcastRule departure = BroadcastRule.create(BroadcastRule.Kind.DEPARTURE, true);
        var assigned = Map.of(BroadcastRule.Kind.APPROACH, set.id());
        assertTrue(PlatformSpeakerBlock.Entity.says(assigned, set));
        assertTrue(!PlatformSpeakerBlock.Entity.says(assigned, other));
        assertTrue(PlatformSpeakerBlock.Entity.says(assigned, departure));
        assertTrue(PlatformSpeakerBlock.Entity.says(Map.of(), other));
        // a removed broadcast leaves its kind silent at the speaker, not back to playing every one
        assertTrue(!PlatformSpeakerBlock.Entity.says(Map.of(BroadcastRule.Kind.APPROACH, PlatformSpeakerBlock.Entity.NONE), set));
    }
}
