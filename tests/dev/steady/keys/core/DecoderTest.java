package dev.steady.keys.core;

import java.io.*;
import java.util.*;
import dev.steady.keys.core.Board.Point;
import dev.steady.keys.core.Decoder.Choice;

public final class DecoderTest {
    private static final String ASSETS = "app/src/main/assets/";
    private static final String[][] PAIRS = {
        {"were", "They", "were", "I think", "we're"},
        {"its", "The dog wagged", "its", "I think", "it's"},
        {"met", "Yesterday I", "met", "Tomorrow we will", "meet"},
        {"to", "I need", "to", "I love you", "too"},
        {"lose", "Do not", "lose", "This shirt is", "loose"},
        {"fel", "I", "feel", "Yesterday I", "fell"},
        {"wel", "They did", "well", "I think", "we'll"}
    };

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }

    private static void board() {
        for (Board b : List.of(Board.LETTERS, Board.SYMBOLS, Board.EXTRA, Board.NUMBERS, Board.EMAIL, Board.PHONE,
                Board.number(false,false), Board.number(false,true), Board.number(true,true), Board.number(true,false))) {
            for (Board.Key key : b.keys) {
                Point p = key.center();
                check(b.hit(p.x(), p.y()) == key, key.toString());
                check(b.hit(key.left(), key.row()) == key, "left boundary " + key);
                check(b.hit(key.left() + key.width() - .0001f, key.row() + .9999f) == key, "right edge " + key);
                if (key.letter()) check(p.equals(Board.center(key.value().charAt(0))), "center mismatch");
            }
        }
        check(Board.LETTERS.hit(.99f, .5f).value().equals("q"), "q boundary");
        check(Board.LETTERS.hit(1, .5f).value().equals("w"), "w boundary");
        check(Board.LETTERS.hit(.49f, 1.1f) == null, "inactive margin");
        check(Board.LETTERS.hit(10, 0) == null, "off keyboard");
    }

    private static void model() throws IOException {
        WordModel m = new WordModel(new FileInputStream(ASSETS + "en_context.wmlm"), WordModel.Export.ENGLISH);
        // Golden f32 logits from a separate NumPy evaluation of the quantized export.
        Object[][] cases = {{"they", "are", 6.987f}, {"I need to", "write", 5.648f},
                {"I ate an", "apple", 13.039f}, {"The dog wagged", "its", 3.976f},
                {"a different sentence. They ", "are", 6.987f}};
        for (Object[] c : cases) {
            m.prepare((String) c[0]);
            float logit = m.logit(m.ids.get(c[1]));
            check(Math.abs(logit - (float) c[2]) < .005, "unexpected logit " + Arrays.toString(c) + " " + logit);
        }
        m.prepare("I need to");
        m.prepare("I need");
        float shortened = m.evidence("help");
        m.reset();
        m.prepare("I need");
        check(Math.abs(m.evidence("help") - shortened) < 1e-4, "stale cache after backspace");
        m.prepare("new ".repeat(100) + "I need");
        check(Float.isFinite(m.evidence("help")), "long context");
        closeCalls(m);
    }

    private static void closeCalls(WordModel m) {
        m.prepare("Have ");
        Decoder.Evidence model = w -> m.ids.containsKey(w) ? m.evidence(w) : Float.NaN;
        Choice first = new Choice("your", .26f, .20f), second = new Choice("you", .32f, .22f);
        Choice far = new Choice("it", .45f, .20f);
        List<Choice> close = List.of(first, second, far);
        var ranked = new ArrayList<>(close);
        Decoder.resolveCloseCalls(ranked, model, Set.of());
        check(ranked.get(0).word().equals("you") && ranked.get(2).equals(far), "contrast or window");
        for (Choice c : ranked) check(c.languageBonus() >= 0 && c.languageBonus() <= Decoder.MAX_BONUS, "contrast cap");
        ranked = new ArrayList<>(close);
        Decoder.resolveCloseCalls(ranked, model, Set.of("your"));
        check(ranked.equals(close), "lost personal preference");
        for (List<Choice> pair : List.of(
                List.of(first, new Choice("you", .40f, .22f)),
                List.of(new Choice("your", .01f, .02f), new Choice("you", .12f, .05f)),
                List.of(new Choice("zzqx", .26f, .20f), second))) {
            ranked = new ArrayList<>(pair);
            Decoder.resolveCloseCalls(ranked, model, Set.of());
            check(ranked.equals(pair), "changed a clear, exact, or unmodeled winner");
        }
        m.prepare("Try ");
        List<Choice> weak = List.of(new Choice("adding",.11f,.13f), new Choice("asking",.13f,.14f));
        ranked = new ArrayList<>(weak);
        Decoder.resolveCloseCalls(ranked, model, Set.of());
        check(ranked.equals(weak), "weak language difference displaced the gesture");
    }

    private static List<Point> trace(String letters) {
        List<Point> path = new ArrayList<>();
        for (char c : letters.toCharArray()) if (c != '\'') path.add(Board.center(c));
        return path;
    }

    private static void expect(Decoder decoder, String path, String context, String target) {
        List<Choice> result = decoder.decode(trace(path), context, true);
        check(!result.isEmpty() && result.get(0).word().equals(target), context + " [" + target + "] " + result);
        for (Choice c : result) check(c.languageBonus() >= 0 && c.languageBonus() <= Decoder.MAX_BONUS, "uncapped LM");
    }

    private static Point mix(Point a, Point b, float f) {
        return new Point(a.x() + f * (b.x() - a.x()), a.y() + f * (b.y() - a.y()));
    }

    // Deliberately miss key centers, round corners, and vary sampling density.
    private static List<Point> noisy(String word, Random random) {
        ArrayList<Point> p = new ArrayList<>();
        for (Point center : trace(word)) {
            if (!p.isEmpty() && p.get(p.size() - 1).distance2(center) < .25f) continue;
            p.add(new Point(center.x() + .19f * (float)random.nextGaussian(),
                    center.y() + .16f * (float)random.nextGaussian()));
        }
        ArrayList<Point> result = new ArrayList<>();
        result.add(p.get(0));
        for (int i = 1; i < p.size(); i++) {
            Point a = p.get(i - 1), b = p.get(i);
            float margin = Math.min(.30f, .32f / (float)Math.sqrt(a.distance2(b)));
            Point from = i == 1 ? a : mix(a, b, margin);
            Point to = i == p.size() - 1 ? b : mix(b, a, margin);
            int steps = 4 + random.nextInt(8);
            for (int s = 0; s <= steps; s++) result.add(mix(from, to, (float)s / steps));
        }
        return result;
    }

    private static void evaluate(Decoder d) {
        String[] phrases = {
            "I need to write", "I already wrote", "they came from", "fill out the form",
            "we should meet", "Yesterday I met", "They were", "I think we're", "I need to",
            "I love you too", "Do not lose", "This shirt is loose", "the dog wagged its",
            "I think it's", "open the window", "have a wonderful", "please send the",
            "follow the instructions", "the wrong keyboard", "use a gesture", "they understand",
            "a complex algorithm", "swipe with precision", "need more context", "the exact location",
            "lost my phone", "just say hello", "around the world", "a good book",
            "improve accuracy", "a useful suggestion", "a moment of serendipity",
            "completely unpredictable", "her extraordinary", "a successful reconciliation",
            "dynamic predictive", "a different interpretation", "the multimodal", "an interesting problem",
            "we need to communicate", "another conversation", "the next generation", "please explain"
        };
        int count = 0, raw = 0, first = 0, three = 0;
        Random random = new Random(707);
        for (String phrase : phrases) {
            int split = phrase.lastIndexOf(' ');
            String context = phrase.substring(0, split), target = phrase.substring(split + 1);
            for (int i = 0; i < 8; i++) {
                List<Point> path = noisy(target, random);
                List<Choice> geometry = d.decode(path, "", false);
                List<Choice> fused = d.decode(path, context, true);
                count++;
                if (!geometry.isEmpty() && geometry.get(0).word().equals(target)) raw++;
                if (!fused.isEmpty() && fused.get(0).word().equals(target)) first++;
                if (fused.stream().anyMatch(c -> c.word().equals(target))) three++;
                if (!geometry.isEmpty() && !fused.isEmpty()) {
                    check(fused.get(0).pathCost() <= geometry.get(0).pathCost() + Decoder.MAX_BONUS + 1e-5f,
                            "language overrode a decisive gesture");
                }
            }
        }
        System.out.printf("Synthetic only, %d traces: geometry top-1 %d, fused top-1 %d, fused top-3 %d%n",
                count, raw, first, three);
        check(first > raw, "context regression on the fixture");
    }

    public static void main(String[] args) throws IOException {
        board();
        model();
        Decoder d = new Decoder(name -> new FileInputStream(ASSETS + name));
        check(d.size() > 80000, "missing extended lexicon");
        check(d.decode(List.of(), "", true).isEmpty(), "empty trace");
        check(d.decode(trace("eee"), "", true).isEmpty(), "stationary tap");
        check(d.decode(List.of(new Point(0, 0), new Point(80, 80)), "", true).isEmpty(), "off keyboard");
        for (String[] pair : PAIRS) {
            expect(d, pair[0], pair[1], pair[2]);
            expect(d, pair[0], pair[3], pair[4]);
        }
        for (String w : "keyboard serendipity reconciliation intelligence multimodal unpredictably".split(" "))
            expect(d, w, "I want to", w);
        System.out.printf("Passed geometry, inference, cache, rare-word and %d paired-context checks (%d words)%n",
                PAIRS.length, d.size());
        evaluate(d);
        int base = d.size();
        d.setPersonalWords(Set.of("nontrivially", "gesturally", "keyboard"));
        check(d.size() == base + 2, "personal list must not duplicate built-in entries");
        expect(d, "nontrivially", "they interact", "nontrivially");
        expect(d, "gesturally", "and", "gesturally");
        d.setPersonalWords(Set.of());
        check(d.size() == base, "personal list not cleared");
        check(!Decoder.validWord("111") && !Decoder.validWord("x") && !Decoder.validWord("zzz"), "invalid spellings");
        System.out.println("Personal word checks passed");
    }
}
