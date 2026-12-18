package net.createtraincontrol.announce.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import net.createtraincontrol.announce.audio.AudioClip;
import net.createtraincontrol.announce.audio.ClientAudio;

import net.createtraincontrol.announce.BroadcastRule;
import net.createtraincontrol.announce.Part;
import net.createtraincontrol.announce.Word;
import net.minecraft.network.chat.Component;

/** The rules and words the broadcast console's screens edit together; nothing is sent until Done. */
final class Draft {
    static final String KEY = "create_train_controlling_systems.broadcast.";
    final List<BroadcastRule> rules;
    final List<Word> words;
    final boolean speech;
    /** The platform speakers set to a station, "station platform" each, as the server listed them on opening. */
    final List<String> speakers;
    int index;
    /** Which tab of the console is shown: the broadcasts of one kind. Kept while the game runs. */
    static BroadcastRule.Kind kindTab = BroadcastRule.Kind.APPROACH;

    /** The tab a kind is shown on: the terminal arrival and approach broadcasts are on the arrival and approach tabs. */
    static BroadcastRule.Kind tab(BroadcastRule.Kind kind) {
        return switch (kind) {
            case TERMINAL_ARRIVAL -> BroadcastRule.Kind.ARRIVAL;
            case TERMINAL_APPROACH -> BroadcastRule.Kind.APPROACH;
            default -> kind;
        };
    }

    Draft(List<BroadcastRule> rules, List<Word> words, boolean speech, List<String> speakers) {
        this.rules = new ArrayList<>(rules);
        this.words = new ArrayList<>(words);
        this.speech = speech;
        this.speakers = List.copyOf(speakers);
    }

    BroadcastRule rule() {
        return rules.get(index);
    }

    /** The indices of the rules on the shown tab, in order. */
    List<Integer> shown() {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < rules.size(); i++) {
            if (tab(rules.get(i).kind()) == kindTab) {
                out.add(i);
            }
        }
        return out;
    }

    /** Whether {@link #index} is a rule of the shown tab; if not, it is moved to the tab's first rule when there is one. */
    boolean hasRule() {
        if (index >= 0 && index < rules.size() && tab(rules.get(index).kind()) == kindTab) {
            return true;
        }
        List<Integer> shown = shown();
        if (shown.isEmpty()) {
            return false;
        }
        index = shown.getFirst();
        return true;
    }

    void update(UnaryOperator<BroadcastRule> change) {
        if (hasRule()) {
            rules.set(index, change.apply(rule()).clean());
        }
    }

    void setPart(int part, UnaryOperator<Part> change) {
        update(rule -> {
            List<Part> parts = new ArrayList<>(rule.parts());
            parts.set(part, change.apply(parts.get(part)).clean());
            return withParts(rule, parts);
        });
    }

    static BroadcastRule withParts(BroadcastRule rule, List<Part> parts) {
        return new BroadcastRule(rule.id(), rule.kind(), rule.station(), rule.line(), rule.category(), parts, rule.volume(),
            rule.range(), rule.trigger(), rule.value(), rule.synth());
    }

    /** The name of the sound with this id, for a button. */
    static Component audioLabel(String id) {
        if (id.isEmpty()) {
            return Component.translatable(KEY + "no_audio");
        }
        for (AudioClip clip : ClientAudio.clips()) {
            if (clip.id().equals(id)) {
                String name = clip.name().length() > 18 ? clip.name().substring(0, 18) + "…" : clip.name();
                return Component.literal(clip.seconds() > 0 ? name + " (" + Math.round(clip.seconds()) + "s)" : name);
            }
        }
        String local = SoundFolder.nameOf(id);
        return Component.literal(local != null ? local : id.substring(0, 8));
    }
}
