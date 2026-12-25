package dev.steady.keys.core;

import java.text.BreakIterator;
import java.util.Locale;
import static dev.steady.keys.core.CursorDrag.Direction;

/** All positions are UTF-16 offsets within one editor window. */
public final class TextEdits {
    private TextEdits() {}

    /** Slow enough to stop after one word, then ease up to about fourteen per second. */
    public static int repeatDelay(long heldMs) {
        double t = Math.max(0, Math.min(1, (heldMs - 400) / 900.0));
        return 240 - (int)Math.round(167 * t * t * (3 - 2*t));
    }

    public static String prefix(EditorContext at) {
        if (at == null || !at.collapsed() || at.start() == 0) return "";
        char last = at.text().charAt(at.start()-1);
        return Character.isWhitespace(last) || "([{\"/-".indexOf(last) >= 0 ? "" : " ";
    }

    /** An address field also takes searches. Words get a space between them, the parts of an address don't. */
    public static String webPrefix(EditorContext at) {
        return at != null && at.start() > 0 && Character.isLetterOrDigit(at.text().charAt(at.start()-1)) ? prefix(at) : "";
    }

    public record Range(int from, int to) {}

    /** One pending action per editor. Never apply it after a caret or content change. */
    public static final class Pending {
        private EditorContext after;
        private Range swipe;

        public void clear() { after = null; swipe = null; }

        public void verify(EditorContext at) {
            if (after != null && !after.equals(at)) clear();
        }

        public void prediction(EditorContext at) {
            clear();
            if (at != null && at.collapsed()) after = at;
        }

        /** Include any separators inserted on either side, but never pre-existing ones. */
        public void swiped(EditorContext at, String inserted, String suffix) {
            clear();
            if (at == null || !at.collapsed() || !at.before().endsWith(inserted) ||
                    !at.text().startsWith(suffix, at.end())) return;
            after = at;
            swipe = new Range(at.start()-inserted.length(), at.end()+suffix.length());
        }

        public boolean active() { return after != null; }

        public String tap(EditorContext at, String value) {
            boolean space = after != null && after.equals(at) && swipe == null &&
                    !value.isEmpty() && Character.isLetterOrDigit(value.codePointAt(0));
            clear();
            return space ? prefix(at) + value : value;
        }

        /** Null delegates single-character deletion to the editor. */
        public Range backspace(EditorContext at, boolean byWord) {
            verify(at);
            Range undo = swipe;
            clear();
            if (!byWord || at == null) return undo;
            if (!at.collapsed()) return new Range(at.start(), at.end());
            return new Range(wordStart(at.before()), at.start());
        }
    }

    private static boolean word(int c) {
        return Character.isLetterOrDigit(c) || c == '_' ||
                Character.getType(c) == Character.NON_SPACING_MARK;
    }

    /** Delete trailing blanks together with the preceding token. Keep line breaks distinct. */
    public static int wordStart(String before) {
        int i = before.length();
        while (i > 0 && Character.isSpaceChar(before.codePointBefore(i)))
            i -= Character.charCount(before.codePointBefore(i));
        if (i == 0) return 0;
        if (!word(before.codePointBefore(i))) {
            BreakIterator boundaries = BreakIterator.getCharacterInstance(Locale.ROOT);
            boundaries.setText(before);
            return boundaries.preceding(i);
        }
        while (i > 0) {
            int c = before.codePointBefore(i);
            if (word(c)) i -= Character.charCount(c);
            else if ((c == '\'' || c == '’') && i > 1 && word(before.codePointBefore(i-1))) i--;
            else break;
        }
        return i;
    }

    public static int move(String text, int start, int end, Direction direction, int count) {
        boolean backward = direction == Direction.LEFT || direction == Direction.UP;
        int pos = backward ? start : end;
        if (start != end) count--;
        BreakIterator chars = BreakIterator.getCharacterInstance(Locale.ROOT);
        chars.setText(text);
        if (direction == Direction.LEFT || direction == Direction.RIGHT) {
            while (count-- > 0) {
                int next = backward ? chars.preceding(pos) : chars.following(pos);
                if (next == BreakIterator.DONE) break;
                pos = next;
            }
        } else {
            int column = pos - text.lastIndexOf('\n', pos-1) - 1;
            while (count-- > 0) {
                int from, to;
                if (backward) {
                    to = text.lastIndexOf('\n', pos-1);
                    if (to < 0) return 0;
                    from = text.lastIndexOf('\n', to-1) + 1;
                } else {
                    from = text.indexOf('\n', pos) + 1;
                    if (from == 0) return text.length();
                    to = text.indexOf('\n', from);
                    if (to < 0) to = text.length();
                }
                pos = Math.min(from+column, to);
            }
            if (!chars.isBoundary(pos)) pos = chars.preceding(pos);
        }
        return pos;
    }
}
