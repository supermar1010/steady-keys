package dev.steady.keys.core;

import java.util.ArrayList;
import java.util.List;

/** Word stops before the caret, taken from one snapshot. Offsets passed in and out are absolute. */
public final class DeleteRange {
    private final EditorContext at;
    private final List<Integer> stops;

    private DeleteRange(EditorContext at, List<Integer> stops) { this.at = at; this.stops = stops; }

    /** Null without a document offset or a whole word to delete. */
    public static DeleteRange of(EditorContext at) {
        if (at == null || at.offset() < 0) return null;
        List<Integer> stops = new ArrayList<>();
        // Text selected beforehand is the first stop. Words before it follow.
        if (!at.collapsed()) stops.add(at.start());
        for (int i = at.start(); i > 0;) {
            i = TextEdits.wordStart(at.text().substring(0, i));
            // The window can cut its first word in half.
            if (i > 0 || at.offset() == 0) stops.add(i);
        }
        return stops.isEmpty() ? null : new DeleteRange(at, List.copyOf(stops));
    }

    public int clamp(int words) { return Math.max(0, Math.min(words, stops.size())); }

    /** Zero words is the original caret or selection. */
    public int from(int words) { return at.absolute(words == 0 ? at.start() : stops.get(words-1)); }
    public int to() { return at.absolute(at.end()); }
    /** UTF-16 units removed before the original caret or selection. */
    public int before(int words) { return at.absolute(at.start()) - from(words); }

    /** The editor still has this range selected, and the same text wherever the two windows meet. */
    public boolean shown(EditorContext now, int words) {
        if (now == null || now.offset() < 0 || now.absolute(now.start()) != from(words) ||
                now.absolute(now.end()) != to()) return false;
        int a = Math.max(at.offset(), now.offset());
        int b = Math.min(at.absolute(at.text().length()), now.absolute(now.text().length()));
        return b >= to() && at.text().regionMatches(a-at.offset(), now.text(), a-now.offset(), b-a);
    }
}
