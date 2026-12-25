package dev.steady.keys.core;

import java.util.*;

/** Symbol page arrangement, coverage of the grid and reachability of every character. */
public final class BoardTest {
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }

    /** The keys of each row from left to right, after checking that none overlap. */
    private static List<String> rows(Board board, boolean full) {
        List<String> rows = new ArrayList<>();
        for (int row = 0; row < board.rows; row++) {
            int r = row;
            float edge = 0;
            List<String> values = new ArrayList<>();
            for (Board.Key key : board.keys.stream().filter(k -> k.row() == r)
                    .sorted(Comparator.comparingDouble(Board.Key::left)).toList()) {
                check(full ? Math.abs(key.left() - edge) < 1e-4 : key.left() > edge - 1e-4,
                        "gap or overlap before " + key);
                edge = key.left() + key.width();
                values.add(key.value());
            }
            check(full ? Math.abs(edge - 10) < 1e-4 : edge < 10 + 1e-4, "row " + row + " ends at " + edge);
            rows.add(String.join(" ", values));
        }
        return rows;
    }

    private static void layout() {
        List<String> first = rows(Board.SYMBOLS, true);
        check(first.equals(List.of("1 2 3 4 5 6 7 8 9 0", "@ # € _ & - + ( ) /",
                "more * \" ' : ; ! ? delete", "mode , pad   . enter")), first.toString());
        for (Board.Key key : Board.SYMBOLS.keys) {
            float width = switch (key.value()) {
                case Board.MORE, Board.DELETE, Board.MODE, Board.ENTER -> 1.5f;
                case " " -> 4;
                default -> 1;
            };
            check(key.width() == width, "width of " + key);
        }
        // The second page has nine keys in its middle row, with half a key of margin.
        List<String> second = rows(Board.EXTRA, false);
        check(second.equals(List.of("~ ` | • √ π ÷ × ¶ ∆", "£ ¢ $ ¥ ^ ° = { }",
                "more \\ % < > [ ] § delete", "mode , emoji   . enter")), second.toString());
        List<String> pad = rows(Board.NUMBERS, true);
        check(pad.equals(List.of("+ 1 2 3 delete", "- 4 5 6  ", ", 7 8 9 /", "mode more 0 . enter")), pad.toString());
    }

    private static void letters() {
        List<String> rows = rows(Board.LETTERS, false);
        check(rows.equals(List.of("q w e r t z u i o p", "a s d f g h j k l", "shift y x c v b n m delete",
                "mode , emoji   . enter")), rows.toString());
        check(rows(Board.OLD_LETTERS, false).get(0).equals("q w e r t y u i o p"), "old replays");
        // The umlaut comes first, so a short hold is enough. Digits and accents stay.
        for (String key : List.of("aä", "oö", "uü", "sß", "Sß", "AÄ", "OÖ", "UÜ")) {
            String base = key.substring(0, 1);
            check(Variants.forKey(base.toLowerCase(), Character.isUpperCase(base.charAt(0)), false).charAt(0) == key.charAt(1), key);
        }
        check(Variants.forKey("s", true, true).startsWith("ẞ"), "caps lock");
        check(Variants.forKey("o", false).startsWith("ö9") && Variants.forKey("u", false).startsWith("ü7"), "digits");
        check(Variants.hint("u", false).equals("ü7") && Variants.hint("a", true).equals("Ä") &&
                Variants.hint("z", false).equals("6") && Variants.hint("h", false).isEmpty(), "corners");
        for (char c = 'a'; c <= 'z'; c++) check(Board.kept(c) == (c != 'y' && c != 'z'), "moved " + c);
        check(Board.center('ü').equals(Board.center('u')) && Board.center('ß').equals(Board.center('s')), "one key each");
    }

    private static void password() {
        List<String> rows = rows(Board.PASSWORD, false);
        check(rows.equals(List.of("1 2 3 4 5 6 7 8 9 0", "q w e r t z u i o p", "a s d f g h j k l",
                "shift y x c v b n m delete", "mode , emoji   . enter")), rows.toString());
        StringBuilder shifted = new StringBuilder();
        for (char c : "1234567890".toCharArray()) shifted.append(Board.shifted("" + c));
        check(shifted.toString().equals("!@#$%^&*()"), shifted.toString());
        for (String key : List.of("a", ",", ".", " ", Board.SHIFT, Board.DELETE, ""))
            check(Board.shifted(key).equals(key), "shifted " + key);
        // The other keys stay where they are on the letters, one row further down.
        for (Board.Key key : Board.LETTERS.keys)
            check(Board.PASSWORD.keys.contains(new Board.Key(key.value(), key.left(), key.row() + 1, key.width())), "moved " + key);
        check(Board.PASSWORD.hit(.5f, .5f).value().equals("1") && Board.PASSWORD.hit(9.5f, 4.5f).value().equals(Board.ENTER), "hits");
    }

    private static void marks() {
        for (String mark : List.of(".", ",", ":", "-", "/")) check(Board.joinsDigits(mark), "number " + mark);
        for (String mark : List.of("!", "?", ";", "'", "€", "%", "@", "(", "5", " ", "", Board.ENTER)) check(!Board.joinsDigits(mark), "no number " + mark);
    }

    private static void reachable() {
        StringBuilder all = new StringBuilder();
        for (Board board : List.of(Board.SYMBOLS, Board.EXTRA))
            for (Board.Key key : board.keys)
                if (key.value().length() == 1) all.append(key.value()).append(Variants.forKey(key.value(), false));
        for (Board old : List.of(Board.OLD_SYMBOLS, Board.OLD_EXTRA))
            for (Board.Key key : old.keys)
                if (key.value().length() == 1)
                    for (char c : (key.value() + Variants.forKey(key.value(), false)).toCharArray())
                        check(all.indexOf("" + c) >= 0, "unreachable from the symbol pages: " + c);
        for (char c : "✓©®™".toCharArray()) check(all.indexOf("" + c) >= 0, "missing " + c);
    }

    /** These numbers are in saved replays. */
    private static void layers() {
        List<Board> boards = List.of(Board.OLD_LETTERS, Board.OLD_SYMBOLS, Board.OLD_EXTRA,
                Board.SYMBOLS, Board.EXTRA, Board.NUMBERS, Board.LETTERS);
        for (int i = 0; i < boards.size(); i++) {
            check(Board.LAYERS.get(i) == boards.get(i), "replay layer " + i);
            check(boards.get(i).layer() == i, "recorded layer " + i);
        }
        check(Board.EMAIL.layer() == 6, "unlisted layer");
    }

    public static void main(String[] args) {
        layout();
        letters();
        password();
        marks();
        reachable();
        layers();
        System.out.println("Symbol pages, number pad, password digits, reachability and replay layers passed.");
    }
}
