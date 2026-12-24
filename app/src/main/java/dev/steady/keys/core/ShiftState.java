package dev.steady.keys.core;

import java.util.Locale;

/** Shift owns a pointer independently of the active tap/swipe. */
public final class ShiftState {
    public enum Mode { AUTO, LOWER, INITIAL, CAPS }
    private Mode once = Mode.AUTO;
    private int pointer = -1;
    private long down;
    private boolean used;

    public boolean held() { return pointer >= 0; }
    public boolean owns(int id) { return held() && pointer == id; }
    public boolean lit(boolean automatic) {
        return held() || once == Mode.INITIAL || (once == Mode.AUTO && automatic);
    }

    public void press(int id, long time) {
        pointer = id;
        down = time;
        used = false;
    }

    public void release(long time, boolean automatic) {
        pointer = -1;
        if (!used && time - down < 400) {
            once = once != Mode.AUTO ? Mode.AUTO : automatic ? Mode.LOWER : Mode.INITIAL;
        }
    }

    public void clear() { pointer = -1; once = Mode.AUTO; }

    public Mode letterDown() {
        if (held()) used = true;
        Mode result = held() ? Mode.CAPS : once;
        once = Mode.AUTO;
        return result;
    }

    public static boolean sentenceStart(CharSequence before, boolean swipe) {
        int i = before.length();
        while (i > 0 && Character.isWhitespace(before.charAt(i - 1))) {
            if (before.charAt(--i) == '\n') return true;
        }
        // Swipes insert their own separating space. Taps can be inside a dotted word.
        if (i == 0) return true;
        if (i == before.length() && !swipe) return false;
        while (i > 0 && "\"'”’)]".indexOf(before.charAt(i - 1)) >= 0) i--;
        return i > 0 && ".!?".indexOf(before.charAt(i - 1)) >= 0;
    }

    /** Only complete English words get this exception, never arbitrary letter taps. */
    public static String applyWord(String word, Mode mode, boolean sentenceStart) {
        boolean pronoun = switch (word) {
            case "i", "i'm", "i'd", "i'll", "i've" -> true;
            default -> false;
        };
        return apply(word, mode, sentenceStart || pronoun);
    }

    public static String apply(String word, Mode mode, boolean sentenceStart) {
        if (mode == Mode.CAPS) return word.toUpperCase(Locale.ROOT);
        if (mode == Mode.INITIAL || mode == Mode.AUTO && sentenceStart)
            return Character.toUpperCase(word.charAt(0)) + word.substring(1);
        return word;
    }
}
