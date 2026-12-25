package dev.steady.keys;

import android.content.Context;
import android.content.SharedPreferences;
import dev.steady.keys.core.Board;
import dev.steady.keys.core.CorrectionFeedback;
import dev.steady.keys.core.TapProfile;
import java.util.Arrays;


/**
 * What ordinary typing has taught this device, in private app storage excluded from Android backup.
 *
 * <p>Two aggregates, and nothing else. {@link TapProfile.Builder} keeps five sums for each letter,
 * Space and period, which say where that key is usually touched. {@link CorrectionFeedback} keeps a
 * kept and an undone count for each kind of repair. Neither holds a word, a key sequence, a single
 * coordinate or anything with an order, so no text can be read back out of them.
 *
 * <p>A word only teaches anything once the next key shows it was accepted: a correction that
 * Backspace took back teaches the opposite, and a word the person went back to fix teaches nothing.
 */
final class TypingProfile {
    /** Taps to keep. Past this the oldest are faded so a grip that changed can win. */
    private static final double LIMIT = 12000;

    private final SharedPreferences prefs;
    private TapProfile.Builder taps;
    private CorrectionFeedback feedback;
    private boolean dirty;

    TypingProfile(Context context) {
        prefs = context.getSharedPreferences("learning", Context.MODE_PRIVATE);
        taps = TapProfile.Builder.load(prefs.getString("taps", null));
        feedback = CorrectionFeedback.load(prefs.getString("corrections", null));
    }

    /** Live even when learning is off, so turning the switch back on keeps what was already learned. */
    CorrectionFeedback feedback(Context context) {
        return KeyboardSettings.learning(context) ? feedback : CorrectionFeedback.NEUTRAL;
    }

    /** A copy to hand to a worker, so later typing cannot change it underneath. */
    TapProfile.Builder taps(Context context) {
        TapProfile.Builder copy = new TapProfile.Builder();
        if (KeyboardSettings.learning(context)) copy.merge(taps);
        return copy;
    }

    int tapCount() { return (int) Math.round(taps.taps()); }
    int correctionCount() { return feedback.count(); }

    /**
     * One accepted word. {@code target} is the spelling that stood and {@code keys} the keys actually
     * pressed for it, so a repaired word teaches where the slip landed.
     */
    void observed(String target, String keys, Board.Point[] points) {
        if (target == null || keys == null || points == null || points.length != keys.length()) return;
        taps.add(target, keys, Arrays.asList(points));
        if (taps.taps() > LIMIT) taps.fade(LIMIT / taps.taps());
        dirty = true;
    }

    /** Whether an applied correction of this kind stood. */
    void settled(CorrectionFeedback.Kind kind, boolean stood) {
        if (kind == null) return;
        feedback.record(kind, stood);
        dirty = true;
    }

    void flush() {
        if (!dirty) return;
        dirty = false;
        prefs.edit().putString("taps", taps.save()).putString("corrections", feedback.save()).apply();
    }

    /** Throws away everything learned so far. The games' own calibration data is untouched. */
    void forget() {
        taps = new TapProfile.Builder();
        feedback = new CorrectionFeedback();
        dirty = false;
        prefs.edit().remove("taps").remove("corrections").apply();
    }
}
