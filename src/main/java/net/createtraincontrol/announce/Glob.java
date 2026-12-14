package net.createtraincontrol.announce;

import java.util.Locale;
import java.util.regex.Pattern;

/** A name pattern players type: {@code *} is any run of characters, {@code ?} any one; case does not matter; empty matches anything. */
public final class Glob {
    private Glob() { }

    public static boolean matches(String pattern, String name) {
        String wanted = pattern == null ? "" : pattern.strip();
        if (wanted.isEmpty()) {
            return true;
        }
        if (name == null) {
            return false;
        }
        StringBuilder regex = new StringBuilder();
        StringBuilder literal = new StringBuilder();
        for (char c : wanted.toLowerCase(Locale.ROOT).toCharArray()) {
            if (c == '*' || c == '?') {
                if (!literal.isEmpty()) {
                    regex.append(Pattern.quote(literal.toString()));
                    literal.setLength(0);
                }
                regex.append(c == '*' ? ".*" : ".");
            } else {
                literal.append(c);
            }
        }
        if (!literal.isEmpty()) {
            regex.append(Pattern.quote(literal.toString()));
        }
        return Pattern.compile(regex.toString(), Pattern.DOTALL).matcher(name.toLowerCase(Locale.ROOT)).matches();
    }
}
