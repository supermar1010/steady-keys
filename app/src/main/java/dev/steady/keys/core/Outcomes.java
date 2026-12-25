package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;

/**
 * Decides what a finished word teaches, once the next input shows whether it stood. Typing on right
 * behind the word accepts it. Deleting or moving the caret says nothing about it.
 */
public final class Outcomes {
    public interface Learner {
        void corrected(CorrectionFeedback.Kind kind, boolean stood);
        void typed(String target, String keys, Point[] points);
    }
    private record Word(CorrectionFeedback.Kind kind, String target, String keys, Point[] points, EditorContext after) {}

    private final Learner learner;
    private Word word;
    private CorrectionFeedback.Kind reverted; // Taken back, unless punctuation applies it again.

    public Outcomes(Learner learner) { this.learner = learner; }

    /** A separator just finished a word. The kind is null if nothing was corrected. */
    public void finished(CorrectionFeedback.Kind kind, String target, String keys, Point[] points, EditorContext after) {
        word = after == null ? null : new Word(kind, target, keys, points, after);
    }

    /** Backspace restored the original taps. */
    public void undone() {
        reverted = word == null ? null : word.kind;
        word = null;
    }

    /** Punctuation applied the correction again, so Backspace only meant the space. */
    public void reapplied() {
        if (reverted != null) learner.corrected(reverted, true);
        clear();
    }

    public boolean waiting() { return word != null || reverted != null; }

    /** Any other input, with the editor as it was just before it. */
    public void next(EditorContext at, boolean deletes) {
        Word last = word;
        CorrectionFeedback.Kind back = reverted;
        clear();
        if (back != null) learner.corrected(back, false);
        if (last == null || deletes || !last.after.equals(at)) return;
        if (last.kind != null) learner.corrected(last.kind, true);
        learner.typed(last.target, last.keys, last.points);
    }

    public void clear() {
        word = null;
        reverted = null;
    }
}
