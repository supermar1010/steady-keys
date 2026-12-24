package dev.steady.keys.core;

import java.util.ArrayList;
import java.util.List;
import dev.steady.keys.core.EditorContext.Word;

/** In-memory only, scoped to a single editor. No surrounding message text is stored here. */
public final class SwipeHistory {
    private record Entry(int position, String word, Swipe stroke) {}
    private static final int LIMIT = 32;
    private final List<Entry> entries = new ArrayList<>();

    public boolean isEmpty() { return entries.isEmpty(); }
    public void clear() { entries.clear(); }

    public void remember(int position, String word, Swipe stroke) {
        if (position < 0 || stroke == null || stroke.samples().size() > 2048 || stroke.points().size() > 2048) return;
        entries.removeIf(entry -> entry.position == position);
        if (entries.size() == LIMIT) entries.remove(0);
        entries.add(new Entry(position, word, stroke));
    }

    /** Shift later entries for known edits. Editing a recorded word invalidates its gesture. */
    public void edit(int from, int to, int length) {
        if (from < 0) { clear(); return; }
        int delta = length - (to - from);
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry e = entries.get(i);
            if (e.position >= to) {
                if (delta != 0) entries.set(i, new Entry(e.position + delta, e.word, e.stroke));
            } else if (e.position + e.word.length() > from) entries.remove(i);
        }
    }

    /** Apps can change text independently of the keyboard. Discard visible mismatches. */
    public void verify(EditorContext at) {
        if (at.offset() < 0) return;
        entries.removeIf(e -> {
            int i = e.position - at.offset(), j = i + e.word.length();
            String s = at.text();
            return i >= 0 && j <= s.length() && (!s.startsWith(e.word, i)
                    || i > 0 && Character.isLetterOrDigit(s.charAt(i-1))
                    || j < s.length() && Character.isLetterOrDigit(s.charAt(j)));
        });
    }

    public Swipe get(EditorContext at, Word word) {
        int position = at.absolute(word.from());
        for (Entry e : entries)
            if (e.position == position && e.word.equals(word.value())) return e.stroke;
        return null;
    }
}
