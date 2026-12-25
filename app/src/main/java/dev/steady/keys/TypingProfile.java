package dev.steady.keys;

import android.content.Context;
import android.content.SharedPreferences;
import dev.steady.keys.core.Board;
import dev.steady.keys.core.CorrectionFeedback;
import dev.steady.keys.core.Outcomes;
import dev.steady.keys.core.TapProfile;
import java.util.Arrays;

/**
 * What ordinary typing has taught this device, in private app storage excluded from Android backup.
 * {@link TapProfile.Builder} keeps five sums for each key and {@link CorrectionFeedback} two counts for
 * each kind of repair. Neither holds a word or anything with an order. Main thread only.
 *
 * <p>The keyboard and the settings share one instance. With two, the keyboard would write back what
 * the settings had just cleared.
 */
final class TypingProfile implements Outcomes.Learner {
    /** Past this many taps the oldest fade, so a grip that changed can win. */
    private static final double LIMIT = 12000;
    private static TypingProfile shared;

    private final Context context;
    private final SharedPreferences prefs;
    private TapProfile.Builder taps;
    private CorrectionFeedback feedback;
    private boolean dirty;

    static TypingProfile of(Context context) {
        if (shared == null) shared = new TypingProfile(context.getApplicationContext());
        return shared;
    }

    private TypingProfile(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("learning", Context.MODE_PRIVATE);
        taps = TapProfile.Builder.load(prefs.getString("taps", null));
        feedback = CorrectionFeedback.load(prefs.getString("corrections", null));
    }

    // Off neither adds to what was learned nor uses it. It stays stored until it is forgotten.
    private boolean enabled() { return KeyboardSettings.learning(context); }

    CorrectionFeedback feedback() { return enabled() ? feedback : CorrectionFeedback.NEUTRAL; }

    /** A copy to hand to a worker, so later typing cannot change it underneath. */
    TapProfile.Builder taps() {
        TapProfile.Builder copy = new TapProfile.Builder();
        if (enabled()) copy.merge(taps);
        return copy;
    }

    int tapCount() { return (int) Math.round(taps.taps()); }
    int correctionCount() { return feedback.count(); }

    /** {@code keys} are the keys pressed for {@code target}, so a repaired word shows where the slip landed. */
    @Override public void typed(String target, String keys, Board.Point[] points) {
        if (!enabled() || points == null || points.length != keys.length()) return;
        taps.add(target, keys, Arrays.asList(points));
        if (taps.taps() > LIMIT) taps.fade(LIMIT / taps.taps());
        dirty = true;
    }

    @Override public void corrected(CorrectionFeedback.Kind kind, boolean stood) {
        if (!enabled()) return;
        feedback.record(kind, stood);
        dirty = true;
    }

    void flush() {
        if (!dirty) return;
        dirty = false;
        prefs.edit().putString("taps", taps.save()).putString("corrections", feedback.save()).apply();
    }

    /** The games' own calibration data is untouched. */
    void forget() {
        taps = new TapProfile.Builder();
        feedback = new CorrectionFeedback();
        dirty = false;
        prefs.edit().clear().apply();
    }
}
