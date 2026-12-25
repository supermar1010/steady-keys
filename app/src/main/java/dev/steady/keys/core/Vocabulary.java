package dev.steady.keys.core;

import java.time.LocalDate;
import java.util.*;

/**
 * Words the keyboard got wrong, and words it doesn't know yet. Only the words themselves, never the text
 * around them. Days are counted from 1970.
 */
public final class Vocabulary {
    /** How someone overruled the keyboard. */
    public enum How { UNDONE, PICKED, RETYPED, SWIPE_PICKED, SWIPE_RETYPED }

    /** The keyboard, or the fingers, left {@code got}. {@code wanted} is empty if it went on changing. */
    public record Fix(How how, String got, String wanted, int count, long day) {}
    private record Key(How how, String got, String wanted) {}
    /** {@code form} is the spelling inside a sentence once there was one, where capitals are deliberate. */
    private record Seen(String form, boolean inside, int days, long last, int offers) {}

    private static final int FIXES = 500, WORDS = 1000, DAYS = 3, KEEP = 30, OFFERS = 5;
    private final LinkedHashMap<Key, Fix> fixes = new LinkedHashMap<>(); // The latest comes last.
    private final LinkedHashMap<String, Seen> words = new LinkedHashMap<>();

    private static String key(String word) { return word.toLowerCase(Locale.ROOT); }
    private static boolean storable(String s) {
        return s.length() <= 61 && s.matches("[" + Spelling.LETTERS + "'’. ]*");
    }

    /** Whether a picked word only finishes the typed one, which is no mistake. */
    public static boolean completes(String typed, String picked) {
        String a = Spelling.path(typed), b = Spelling.path(picked);
        return b.length() > a.length() && b.startsWith(a);
    }

    /**
     * Whether {@code word} is the last finished word before the caret, or the one before a word that is
     * being typed. An offer to add it would be gone too soon if the next letter ended it.
     */
    public static boolean near(EditorContext at, String word) {
        if (at == null || !at.collapsed()) return false;
        String s = at.before();
        if (ends(s, word)) return true;
        int end = s.length();
        while (end > 0 && !Character.isWhitespace(s.charAt(end-1))) end--;
        return ends(s.substring(0, end), word);
    }
    private static boolean ends(String s, String word) {
        int end = s.length();
        while (end > 0 && " .!?,;:".indexOf(s.charAt(end-1)) >= 0) end--;
        int from = end - word.length();
        return from >= 0 && s.regionMatches(true, from, word, 0, word.length()) &&
                (from == 0 || !Character.isLetterOrDigit(s.charAt(from-1)));
    }

    public void fixed(How how, String got, String wanted, long day) {
        if (got.isEmpty() || got.equals(wanted) || !storable(got) || !storable(wanted)) return;
        Key key = new Key(how, got, wanted);
        Fix old = fixes.remove(key);
        fixes.put(key, new Fix(how, got, wanted, old == null ? 1 : old.count + 1, day));
        trim(fixes, FIXES);
    }

    /** An unknown word that was typed and left alone. */
    public void seen(String word, boolean startsSentence, long day) {
        if (!Decoder.validWord(word)) return;
        expire(day);
        Seen old = words.remove(key(word));
        words.put(key(word), old == null ? new Seen(word, !startsSentence, 1, day, 0) :
                new Seen(startsSentence ? old.form : word, old.inside || !startsSentence,
                        old.days + (old.last < day ? 1 : 0), Math.max(day, old.last), old.offers));
        trim(words, WORDS);
    }

    /** The spelling to offer if today makes enough different days, else null. Ignored offers stop. */
    public String due(String word, long day) {
        expire(day);
        Seen s = words.get(key(word));
        return s == null || s.offers >= OFFERS || s.days + (s.last < day ? 1 : 0) < DAYS ? null : s.inside ? s.form : word;
    }

    public void offered(String word) {
        words.computeIfPresent(key(word), (k, s) -> new Seen(s.form, s.inside, s.days, s.last, s.offers + 1));
    }

    public void added(String word) { words.remove(key(word)); }

    private void expire(long day) { words.values().removeIf(s -> s.last < day - KEEP); }
    private static void trim(LinkedHashMap<?, ?> map, int limit) {
        var i = map.keySet().iterator();
        while (map.size() > limit) { i.next(); i.remove(); }
    }

    /** Latest first. */
    public List<Fix> fixes() {
        List<Fix> result = new ArrayList<>(fixes.values());
        Collections.reverse(result);
        return result;
    }
    public int waiting() { return words.size(); }
    public void clear() { fixes.clear(); words.clear(); }

    /** Tab-separated, for a spreadsheet or an agent. */
    public String export() {
        StringBuilder out = new StringBuilder("how\tgot\twanted\tcount\tlast\n");
        for (Fix f : fixes()) out.append(f.how.name().toLowerCase(Locale.ROOT)).append('\t').append(f.got).append('\t')
                .append(f.wanted).append('\t').append(f.count).append('\t').append(LocalDate.ofEpochDay(f.day)).append('\n');
        return out.toString();
    }

    public String save() {
        StringBuilder out = new StringBuilder("1\n");
        for (Fix f : fixes.values()) out.append("F\t").append(f.how).append('\t').append(f.got).append('\t')
                .append(f.wanted).append('\t').append(f.count).append('\t').append(f.day).append('\n');
        for (Seen s : words.values()) out.append("W\t").append(s.form).append('\t').append(s.inside).append('\t')
                .append(s.days).append('\t').append(s.last).append('\t').append(s.offers).append('\n');
        return out.toString();
    }

    /** Reads {@link #save} and skips lines it can't make sense of. */
    public static Vocabulary load(String saved) {
        Vocabulary v = new Vocabulary();
        if (saved == null || !saved.startsWith("1\n")) return v;
        for (String line : saved.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length != 6) continue;
            try {
                if (f[0].equals("F")) {
                    How how = How.valueOf(f[1]);
                    v.fixes.put(new Key(how, f[2], f[3]), new Fix(how, f[2], f[3], Integer.parseInt(f[4]), Long.parseLong(f[5])));
                } else if (f[0].equals("W")) v.words.put(key(f[1]), new Seen(f[1], Boolean.parseBoolean(f[2]),
                        Integer.parseInt(f[3]), Long.parseLong(f[4]), Integer.parseInt(f[5])));
            } catch (IllegalArgumentException ignored) { /* Skip it. */ }
        }
        return v;
    }
}
