package dev.steady.keys.core;

import java.util.Locale;

/**
 * What happened to the corrections this keyboard already made, by the kind of mistake they repaired.
 * Backspace right after a correction says it was wrong; anything else says it stood. A kind that keeps
 * being undone has to clear a wider margin over the literal taps before it may apply again.
 *
 * <p>Only ten pairs of counters persist. No word, key or coordinate is kept, and the counters decay,
 * so a kind that stops being applied drifts back to its normal threshold and gets tried again.
 */
public final class CorrectionFeedback {
    /**
     * What a correction changed, from the taps and the spelling it was read as. The spans have to reach
     * well into the margins that kind wins by. A typo fix needs 4 to apply in Balanced at all and
     * typically has about 10, so a smaller span would never hold one back.
     */
    public enum Kind {
        /** The same letters with a capital, an umlaut or ß. These margins are small to begin with. */
        RESTORED(4),
        /** A missing apostrophe, as in "were" for "we're". */
        APOSTROPHE(14),
        /** One letter read as a neighbouring key. */
        SLIP(14),
        /** Two neighbouring letters in the wrong order. */
        TRANSPOSITION(14),
        /** A letter that never landed. */
        OMISSION(14),
        /** A stray letter removed. */
        INSERTION(14),
        /** A space put into a run of taps. */
        SPLIT(12),
        /** A space taken out, joining two words. */
        JOIN(12),
        /** A space that moved, with the letters either side kept. */
        SPACE(12),
        /** More than one letter changed at once. */
        MULTIPLE(10);

        /** How much extra margin, in nats, constant undoing can demand of this kind. */
        final float span;
        Kind(float span) { this.span = span; }
    }

    private static final Kind[] KINDS = Kind.values();
    // An undo rate this low is the price of correcting at all, and asks for nothing extra.
    private static final float TARGET = .12f;
    // Counts worth of prior pulling the estimate toward the target, and toward no surcharge.
    private static final float PRIOR = 4, CONFIDENCE = 6;
    // Each recorded outcome shrinks every count a little, so old habits fade. About 170 corrections
    // halve the evidence, which is how long a kind that has been held back waits to be tried again.
    private static final float LIFE = 250;
    private static final float FLOOR = .01f;

    /** No history. Every kind applies exactly as the thresholds in TapSuggestions decide. */
    public static final CorrectionFeedback NEUTRAL = new CorrectionFeedback(true);

    private final float[] kept = new float[KINDS.length], undone = new float[KINDS.length];
    private boolean frozen;

    public CorrectionFeedback() {}

    private CorrectionFeedback(boolean frozen) { this.frozen = frozen; }

    /**
     * The kind of change a correction makes. {@code edits} and {@code gap} come from the reading that
     * won, because the search knows which route it took. Null when nothing actually changed.
     */
    public static Kind classify(String typed, String result, int edits, boolean gap) {
        if (typed == null || result == null || typed.equals(result)) return null;
        String keys = typed.toLowerCase(Locale.ROOT).replace('’', '\'');
        String text = result.toLowerCase(Locale.ROOT).replace('’', '\'');
        int from = spaces(keys), to = spaces(text);
        if (to > from) return Kind.SPLIT;
        if (to < from) return Kind.JOIN;
        if (from > 0 && gap) return Kind.SPACE;
        // Same letters, so only a capital, an umlaut or ß was restored.
        if (edits == 0) return Kind.RESTORED;
        if (text.replace("'", "").equals(keys.replace("'", ""))) return Kind.APOSTROPHE;
        if (edits >= 2) return Kind.MULTIPLE;
        if (text.length() == keys.length()) return transposed(keys, text) ? Kind.TRANSPOSITION : Kind.SLIP;
        return text.length() > keys.length() ? Kind.OMISSION : Kind.INSERTION;
    }

    private static int spaces(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == ' ') n++;
        return n;
    }

    /** Whether two equal-length spellings differ only by one swapped pair of neighbours. */
    private static boolean transposed(String a, String b) {
        int i = 0, n = a.length();
        while (i < n && a.charAt(i) == b.charAt(i)) i++;
        if (i + 1 >= n || a.charAt(i) != b.charAt(i + 1) || a.charAt(i + 1) != b.charAt(i)) return false;
        for (int j = i + 2; j < n; j++) if (a.charAt(j) != b.charAt(j)) return false;
        return true;
    }

    /** Extra margin over the literal taps that this kind currently has to clear, in nats. */
    public float required(Kind kind) {
        if (kind == null) return 0;
        int i = kind.ordinal();
        float n = kept[i] + undone[i];
        if (n <= 0) return 0;
        float rate = (undone[i] + PRIOR * TARGET) / (n + PRIOR);
        float over = Math.max(0, rate - TARGET) / (1 - TARGET);
        return kind.span * over * (n / (n + CONFIDENCE));
    }

    /** One outcome for one applied correction. Every count decays a little with it. */
    public void record(Kind kind, boolean stood) {
        if (kind == null || frozen) return;
        float decay = 1 - 1 / LIFE;
        for (int i = 0; i < KINDS.length; i++) {
            kept[i] = kept[i] * decay < FLOOR ? 0 : kept[i] * decay;
            undone[i] = undone[i] * decay < FLOOR ? 0 : undone[i] * decay;
        }
        int i = kind.ordinal();
        if (stood) kept[i]++;
        else undone[i]++;
    }

    /** Applied corrections behind the current estimates, for the settings screen. */
    public int count() {
        float n = 0;
        for (int i = 0; i < KINDS.length; i++) n += kept[i] + undone[i];
        return Math.round(n);
    }

    public void clear() {
        java.util.Arrays.fill(kept, 0);
        java.util.Arrays.fill(undone, 0);
    }

    /** A compact line for private app storage. Names the kinds, so reordering them cannot corrupt it. */
    public String save() {
        StringBuilder out = new StringBuilder("1");
        for (int i = 0; i < KINDS.length; i++) {
            if (kept[i] == 0 && undone[i] == 0) continue;
            out.append(' ').append(KINDS[i].name()).append(':')
                    .append(round(kept[i])).append(':').append(round(undone[i]));
        }
        return out.toString();
    }

    private static String round(float v) { return String.format(Locale.ROOT, "%.2f", v); }

    /** Reads {@link #save}. Anything unexpected gives an empty history rather than an error. */
    public static CorrectionFeedback load(String saved) {
        CorrectionFeedback result = new CorrectionFeedback();
        if (saved == null || saved.isEmpty()) return result;
        String[] parts = saved.split(" ");
        if (!parts[0].equals("1")) return result;
        for (int i = 1; i < parts.length; i++) {
            String[] field = parts[i].split(":");
            if (field.length != 3) continue;
            try {
                Kind kind = Kind.valueOf(field[0]);
                float a = Float.parseFloat(field[1]), b = Float.parseFloat(field[2]);
                if (!Float.isFinite(a) || !Float.isFinite(b) || a < 0 || b < 0) continue;
                result.kept[kind.ordinal()] = Math.min(a, LIFE);
                result.undone[kind.ordinal()] = Math.min(b, LIFE);
            } catch (IllegalArgumentException ignored) { /* Drop an unknown or malformed kind. */ }
        }
        return result;
    }
}
