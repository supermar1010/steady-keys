package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import java.util.List;

/**
 * Decides what a finished word teaches, once the next input shows whether it stood. Typing on right
 * behind the word accepts it. Deleting or moving the caret says nothing about it.
 */
public final class Outcomes {
    public interface Learner {
        default void corrected(CorrectionFeedback.Kind kind, boolean stood) {}
        default void typed(String target, String keys, Point[] points) {}
        /** Backspace took {@code result} back. {@code kept} is false if the taps were edited further. */
        default void rejected(String result, String keys, boolean kept) {}
        /** A word that no list has was left as it was typed. */
        default void unknown(String word, boolean startsSentence) {}
    }
    private record Word(CorrectionFeedback.Kind kind, String target, String keys, Point[] points, EditorContext after, boolean unknown, boolean first) {}

    private final List<Learner> learners;
    private Word word;
    private Word reverted; // Taken back, unless punctuation applies it again.

    public Outcomes(Learner... learners) { this.learners = List.of(learners); }

    /** A separator just finished a word. The kind is null if nothing was corrected. */
    public void finished(CorrectionFeedback.Kind kind, String target, String keys, Point[] points, EditorContext after) {
        word = after == null ? null : new Word(kind, target, keys, points, after, false, false);
    }

    /** The same for a word that no list has and that nothing was done about. */
    public void unknown(String typed, Point[] points, boolean startsSentence, EditorContext after) {
        word = after == null ? null : new Word(null, typed, typed, points, after, true, startsSentence);
    }

    /** Backspace restored the original taps. */
    public void undone() {
        reverted = word;
        word = null;
    }

    /** Punctuation applied the correction again, so Backspace only meant the space. */
    public void reapplied() {
        Word back = reverted;
        clear();
        if (back != null) for (Learner l : learners) l.corrected(back.kind, true);
    }

    public boolean waiting() { return word != null || reverted != null; }

    /** Any other input, with the editor as it was just before it. */
    public void next(EditorContext at, boolean deletes) {
        Word last = word, back = reverted;
        clear();
        if (back != null) for (Learner l : learners) {
            l.corrected(back.kind, false);
            l.rejected(back.target, back.keys, !deletes);
        }
        if (last == null || deletes || !last.after.equals(at)) return;
        for (Learner l : learners) {
            if (last.kind != null) l.corrected(last.kind, true);
            l.typed(last.target, last.keys, last.points);
            if (last.unknown) l.unknown(last.target, last.first);
        }
    }

    public void clear() {
        word = null;
        reverted = null;
    }
}
