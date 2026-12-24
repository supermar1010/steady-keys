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
        for (int row = 0; row < 4; row++) {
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
        List<Board> boards = List.of(Board.LETTERS, Board.OLD_SYMBOLS, Board.OLD_EXTRA,
                Board.SYMBOLS, Board.EXTRA, Board.NUMBERS);
        for (int i = 0; i < boards.size(); i++) {
            check(Board.LAYERS.get(i) == boards.get(i), "replay layer " + i);
            check(boards.get(i).layer() == i, "recorded layer " + i);
        }
        check(Board.EMAIL.layer() == 0, "unlisted layer");
    }

    public static void main(String[] args) {
        layout();
        reachable();
        layers();
        System.out.println("Symbol pages, number pad, reachability and replay layers passed.");
    }
}
