package net.createtraincontrol.announce;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import net.createtraincontrol.announce.audio.AudioClip;
import net.createtraincontrol.announce.audio.ServerAudio;

/**
 * Turns the parts of a rule into what is played for one train at one platform: the audio files in order (and pauses),
 * and how long they last. A word is looked up in the recorded dictionary first and spoken by text to speech if
 * there is no recording; a part with nothing to play is left out, so a broadcast can be as short as its recordings.
 */
public final class Script {
    /** The longest a platform script may last, which is how long a departure can hold a train (seconds). */
    public static final double MAX_SECONDS = 60;
    /** Seconds assumed for a file whose length is unknown. */
    public static final double UNKNOWN_SECONDS = 5;

    /** What is played: {@code parts} are file ids and {@link ServerAudio#pause}s. */
    public record Resolved(List<String> parts, double seconds) {
        public static final Resolved EMPTY = new Resolved(List.of(), 0);

        public boolean isEmpty() {
            return parts.isEmpty();
        }
    }

    /** Text to speech as the resolver needs it: the file of {@code text} if it is ready, else empty (and it is being made). */
    public interface Speech {
        Optional<AudioClip> speak(String text);
    }

    private Script() { }

    /** The dictionary as a lookup: (variable, normalized value) to the file. */
    public static Map<String, String> index(List<Word> words) {
        Map<String, String> index = new HashMap<>();
        for (Word word : words) {
            if (!word.audio().isEmpty() && !word.value().isEmpty()) {
                index.put(word.var().key + "\n" + Var.normalize(word.value()), word.audio());
            }
        }
        return index;
    }

    public static Resolved resolve(List<Part> parts, Var.Values values, Map<String, String> dictionary,
                                   Function<String, Float> seconds, Speech speech) {
        List<String> out = new ArrayList<>();
        double total = 0;
        for (Part part : parts) {
            String id = "";
            double length = 0;
            switch (part.type()) {
                case FILE -> id = part.audio();
                case PAUSE -> {
                    if (part.value() > 0) {
                        out.add(ServerAudio.pause(part.value()));
                        total += part.value() / 1000.0;
                    }
                }
                case WORD -> {
                    String value = values.get(part.var());
                    if (!value.isEmpty()) {
                        id = dictionary.getOrDefault(part.var().key + "\n" + Var.normalize(values.written(part.var())),
                            dictionary.getOrDefault(part.var().key + "\n" + Var.normalize(value), ""));
                        if (id.isEmpty()) {
                            Optional<AudioClip> spoken = speech.speak(value);
                            if (spoken.isPresent()) {
                                id = spoken.get().id();
                                length = spoken.get().seconds();
                            }
                        }
                    }
                }
                case TEXT -> {
                    if (!part.text().isEmpty() && !values.lacks(part.text())) {
                        Optional<AudioClip> spoken = speech.speak(values.fill(part.text()));
                        if (spoken.isPresent()) {
                            id = spoken.get().id();
                            length = spoken.get().seconds();
                        }
                    }
                }
            }
            if (!id.isEmpty()) {
                if (length <= 0) {
                    float known = seconds.apply(id);
                    length = known > 0 ? known : UNKNOWN_SECONDS;
                }
                out.add(id);
                total += length;
            }
        }
        return out.isEmpty() ? Resolved.EMPTY : new Resolved(List.copyOf(out), Math.min(total, MAX_SECONDS));
    }
}
