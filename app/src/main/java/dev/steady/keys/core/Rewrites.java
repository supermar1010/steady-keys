package dev.steady.keys.core;

import dev.steady.keys.core.EditorContext.Word;
import java.util.function.Predicate;

/**
 * Notices when someone deletes a finished word and puts another in its place. Fixing a word that is still
 * being typed, or deleting more than one, is ordinary editing.
 */
public final class Rewrites {
    public record Rewrite(String got, String wanted, boolean swiped) {}

    private String old;
    private long from;
    private boolean swiped, several;

    public void clear() { old = null; several = false; }

    public boolean waiting() { return old != null || several; }

    /** The word in front of the caret, looking past the separators that finished it. Null if there is none. */
    private static Word last(EditorContext at) {
        if (at == null || !at.collapsed() || at.offset() < 0) return null;
        String s = at.before();
        int end = s.length();
        while (end > 0 && " .!?,;:".indexOf(s.charAt(end-1)) >= 0) end--;
        int start = end;
        while (start > 0 && letter(s, start-1)) start--;
        if (start == 0 && at.offset() > 0 || end-start < 2 || end-start > 30 ||
                start > 0 && Character.isLetterOrDigit(s.charAt(start-1))) return null;
        return new Word(start, end, s.substring(start, end));
    }
    private static boolean letter(String s, int i) {
        return Spelling.index(Character.toLowerCase(s.charAt(i))) >= 0 || s.charAt(i) == '’';
    }

    /**
     * Call before a deletion. {@code complete} says that the word at the caret needs no separator, because
     * it was swiped or picked.
     */
    public void deleting(EditorContext at, boolean complete, Predicate<Word> wasSwiped) {
        if (at == null || !at.collapsed() || at.offset() < 0) { clear(); return; }
        if (several) return;
        if (old != null) {
            if (at.absolute(at.start()) > from) return;
            old = null;
            several = true;
            return;
        }
        Word word = last(at);
        if (word == null || !complete && word.to() == at.start()) return;
        old = word.value();
        from = at.absolute(word.from());
        swiped = wasSwiped.test(word);
    }

    /** Call for more than one deleted word, or a deleted selection. */
    public void deletingMore() { old = null; several = true; }

    /** Call before a suggestion replaces {@code word}. If only its separator was deleted, nothing was retyped. */
    public void picking(EditorContext at, Word word) {
        if (word.value().equals(old) && at.absolute(word.from()) == from) clear();
    }

    /** Call right behind a new word. Null unless it replaced the deleted one. */
    public Rewrite finished(EditorContext at) {
        String got = old;
        clear();
        Word word = got == null ? null : last(at);
        if (word == null || at.absolute(word.from()) != from || word.value().equals(got)) return null;
        // A swipe can end up anywhere. Different letters on the keys mean a change of mind.
        if (!swiped && !close(got, word.value())) return null;
        return new Rewrite(got, word.value(), swiped);
    }

    private static boolean close(String a, String b) {
        String x = Spelling.path(a), y = Spelling.path(b);
        return TapProfile.Builder.costs(x, y)[x.length()][y.length()] <= Math.max(1, Math.max(x.length(), y.length()) / 3);
    }
}
