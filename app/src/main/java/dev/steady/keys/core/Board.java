package dev.steady.keys.core;

import java.util.ArrayList;
import java.util.List;

/** The only key geometry, expressed in columns and rows. No prediction inputs. */
public final class Board {
    public record Point(float x, float y) {
        public float distance2(Point other) {
            float dx = x - other.x, dy = y - other.y;
            return dx * dx + dy * dy;
        }
    }

    public record Key(String value, float left, int row, float width) {
        public Point center() { return new Point(left + width / 2, row + .5f); }
        public boolean letter() {
            return value.length() == 1 && value.charAt(0) >= 'a' && value.charAt(0) <= 'z';
        }
    }

    public static final String DELETE_WORD = "delete_word", SHIFT = "shift", DELETE = "delete", MODE = "mode",
            EMOJI = "emoji", ENTER = "enter", MORE = "more", PAD = "pad";
    public static final Board LETTERS = new Board("qwertzuiop", "asdfghjkl", "yxcvbnm", SHIFT);
    public static final Board EMAIL = new Board("qwertzuiop", "asdfghjkl", "yxcvbnm", SHIFT, "_", "@");
    /** The letters below a row of digits, so a password rarely needs the symbol pages. */
    public static final Board PASSWORD = new Board(new String[]{"1234567890", "qwertzuiop", "asdfghjkl", "yxcvbnm"},
            SHIFT, ",", EMOJI);
    /** The letters up to 0.15.2. Only for drawing replays recorded on them. */
    public static final Board OLD_LETTERS = new Board("qwertyuiop", "asdfghjkl", "zxcvbnm", SHIFT);
    public static final Board PHONE = new Board(new String[][]{
            {"1","2","3",DELETE}, {"4","5","6","+"}, {"7","8","9","*"}, {"#","0",MODE,ENTER}});
    /** Matches the first symbol page of Gboard's German layout. */
    public static final Board SYMBOLS = new Board("1234567890", "@#€_&-+()/", "*\"':;!?", MORE, ",", PAD);
    public static final Board EXTRA = new Board("~`|•√π÷×¶∆", "£¢$¥^°={}","\\%<>[]§", MORE);
    public static final Board NUMBERS = new Board(new String[][]{
            {"+","1","2","3",DELETE}, {"-","4","5","6"," "}, {",","7","8","9","/"}, {MODE,MORE,"0",".",ENTER}});
    /** The symbol pages up to 0.15.2. Only for drawing replays recorded on them. */
    public static final Board OLD_SYMBOLS = new Board("1234567890", "@#$%&-+()", "!?'/\":;", MORE);
    public static final Board OLD_EXTRA = new Board("~`|•√π÷×¶∆", "£¢€¥^°={}","\\_<>[]*", MORE);

    /** Replays and exported rounds store the position in this list. Only ever append to it. */
    public static final List<Board> LAYERS = List.of(OLD_LETTERS, OLD_SYMBOLS, OLD_EXTRA, SYMBOLS, EXTRA, NUMBERS, LETTERS);
    public int layer() { return LAYERS.contains(this) ? LAYERS.indexOf(this) : LAYERS.indexOf(LETTERS); }
    /** Names the letter positions in saved game rounds. Rounds without a name come from the older one. */
    public static final String LAYOUT = "steady-de-qwertz-v1", OLD_LAYOUT = "steady-en-qwerty-v1";
    /** Whether a round recorded on the older letters says something about this key's position. */
    public static boolean kept(char c) { return c != 'y' && c != 'z'; }

    /** What Shift makes of a digit above the letters, as on a US keyboard. Other keys stay as they are. */
    public static String shifted(String key) {
        int digit = key.length() == 1 ? "1234567890".indexOf(key) : -1;
        return digit < 0 ? key : "!@#$%^&*()".substring(digit, digit + 1);
    }

    /** Marks that can sit between two digits, as in 9:30, 3,50 or 24/7. */
    public static boolean joinsDigits(String mark) { return mark.length() == 1 && ".,:-+*/=×÷".contains(mark); }

    public final List<Key> keys;
    public final int rows;
    private final Point[] centers = new Point[26];

    private Board(String top, String middle, String lower, String modifier) {
        this(top, middle, lower, modifier, ",", EMOJI);
    }

    private Board(String top, String middle, String lower, String modifier, String comma, String shortcut) {
        this(new String[]{top, middle, lower}, modifier, comma, shortcut);
    }

    private Board(String[] rows, String modifier, String comma, String shortcut) {
        List<Key> all = new ArrayList<>();
        int bottom = rows.length;
        for (int row = 0; row < rows.length; row++) {
            float offset = (10 - rows[row].length()) / 2f;
            for (int i = 0; i < rows[row].length(); i++) {
                Key key = new Key(rows[row].substring(i, i + 1), offset + i, row, 1);
                all.add(key);
                if (key.letter()) centers[key.value.charAt(0) - 'a'] = key.center();
            }
        }
        all.add(new Key(modifier, 0, bottom - 1, 1.5f));
        all.add(new Key(DELETE, 8.5f, bottom - 1, 1.5f));
        all.add(new Key(MODE, 0, bottom, 1.5f));
        all.add(new Key(comma, 1.5f, bottom, 1));
        all.add(new Key(shortcut, 2.5f, bottom, 1));
        boolean email = "@".equals(shortcut);
        all.add(new Key(" ", 3.5f, bottom, email ? 2.5f : 4));
        if (email) all.add(new Key(".com", 6, bottom, 1.5f));
        all.add(new Key(".", 7.5f, bottom, 1));
        all.add(new Key(ENTER, 8.5f, bottom, 1.5f));
        keys = List.copyOf(all);
        this.rows = bottom + 1;
    }

    public static Board number(boolean signed, boolean decimal) {
        List<String> last = new ArrayList<>();
        last.add(DELETE);
        if (signed) last.add("-");
        last.add("0");
        if (decimal) last.add(".");
        last.add(ENTER);
        return new Board(new String[][]{
                {"1","2","3"}, {"4","5","6"}, {"7","8","9"}, last.toArray(new String[0])});
    }

    private Board(String[][] rows) {
        List<Key> all = new ArrayList<>();
        for (int row = 0; row < rows.length; row++) {
            float span = 10f / rows[row].length;
            for (int i = 0; i < rows[row].length; i++)
                all.add(new Key(rows[row][i], i*span, row, span));
        }
        keys = List.copyOf(all);
        this.rows = rows.length;
    }

    public Key hit(float x, float y) {
        for (Key key : keys) {
            if (x >= key.left && x < key.left + key.width && y >= key.row && y < key.row + 1)
                return key;
        }
        return null;
    }

    public static Point center(char c) { return LETTERS.centers[Spelling.base(c) - 'a']; }
}
