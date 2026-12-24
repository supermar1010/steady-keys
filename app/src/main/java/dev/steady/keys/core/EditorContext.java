package dev.steady.keys.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Snapshot relative to Android's surrounding-text window. An unknown offset is never a document position. */
public record EditorContext(String text, int offset, int start, int end) {
    private static final Pattern WORD = Pattern.compile("(?<![\\p{L}\\p{N}_])["+Spelling.LETTERS+"]+(?:['’]["+Spelling.LETTERS+"]+)*(?![\\p{L}\\p{N}_])");

    public String before() { return text.substring(0, start); }
    public int absolute(int index) { return offset < 0 ? -1 : offset + index; }
    public boolean collapsed() { return start == end; }

    /** Only a freshly tapped i at a plausible English word boundary can become I. */
    public boolean isolatedI() {
        if (!collapsed() || start == 0 || text.charAt(start-1) != 'i') return false;
        if (start == 1 && offset > 0) return false;
        if (start > 1) {
            char prev = text.charAt(start-2);
            if (!Character.isWhitespace(prev) && "([{\"“‘—".indexOf(prev) < 0) return false;
        }
        return end == text.length() || endsPronoun(text.codePointAt(end));
    }

    private static final Pattern PRONOUN = Pattern.compile("(?<![" + Spelling.LETTERS + "'])i(?='(?:m|d|ll|ve)\\b)");
    public static boolean endsPronoun(int cp) {
        return Character.isWhitespace(cp) || ".,!?;:)]}…\"'’”—".indexOf(cp) >= 0
                || Character.getType(cp) == Character.OTHER_SYMBOL;
    }

    public record Word(int from, int to, String value) {
        public String matchCase(String spelling) {
            if (spelling.startsWith("i ")) spelling = "I" + spelling.substring(1);
            spelling = spelling.replace(" i ", " I ");
            if (spelling.endsWith(" i")) spelling = spelling.substring(0,spelling.length()-1) + "I";
            spelling = PRONOUN.matcher(spelling).replaceAll("I");
            if (!Character.isUpperCase(value.charAt(0)))
                return ShiftState.applyWord(spelling, ShiftState.Mode.AUTO, false);
            if (value.length() > 1 && value.equals(value.toUpperCase(Locale.ROOT)))
                return spelling.toUpperCase(Locale.ROOT);
            return Character.toUpperCase(spelling.charAt(0)) + spelling.substring(1);
        }
    }

    /** Accept the caret anywhere on a word, or an exact selection. Never expand a partial selection. */
    public Word word() {
        Matcher m = WORD.matcher(text);
        while (m.find() && m.start() <= start) {
            if (m.end() < end || m.end()-m.start() > 30) continue;
            if (!collapsed() && (start != m.start() || end != m.end())) continue;
            if (m.start() == 0 && offset > 0) continue; // potentially truncated
            return new Word(m.start(), m.end(), m.group());
        }
        return null;
    }
}
