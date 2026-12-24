package dev.steady.keys.core;

import java.io.*;
import java.util.*;
import dev.steady.keys.core.Board.Point;
import dev.steady.keys.core.Crossing.Sample;
import dev.steady.keys.core.Decoder.Choice;

public final class TimingTest {
    private static void check(boolean test, String message) {
        if (!test) throw new AssertionError(message);
    }

    // Identical positions, including stationary events. Only the intervals change.
    private static Swipe glide(int dwell, boolean doubled) {
        Swipe.Builder builder = new Swipe.Builder();
        for (int i=0; i<=60; i++) {
            Sample sample = new Sample(8.5f-.1f*i, .5f, 5L*i+(i>20?dwell:0));
            builder.add(sample);
            if (doubled) builder.add(sample);
            if (i==20) builder.add(new Sample(6.5f,.5f,100+dwell));
        }
        check(builder.gliding(), "swipe gate");
        Swipe result = builder.finish();
        builder.clear();
        check(builder.empty() && !builder.gliding() && !result.samples().isEmpty(), "stroke lifetime");
        return result;
    }

    private static float penalty(Swipe stroke, String letters) {
        Point[] p = letters.chars().mapToObj(c -> Board.center((char)c)).toArray(Point[]::new);
        return GestureTiming.measure(stroke.samples()).cost(p,p.length);
    }

    private static void timing() {
        Swipe held = glide(150,false), moving = glide(0,false), duplicates = glide(150,true);
        check(held.points().equals(moving.points()) && held.points().equals(duplicates.points()), "geometry drift");
        check(penalty(moving,"ore") == 0, "constant motion treated as pause");
        check(penalty(held,"ore") > penalty(held,"our")+.07f, "missed stationary evidence");
        check(penalty(held,"ore") == penalty(duplicates,"ore"), "duplicate event bias");
        check(GestureTiming.measure(held.samples()).straightPause(6,6) > .8f, "collinear ambiguity");
        GestureTiming fast = GestureTiming.measure(moving.samples());
        check(fast.liftError(1,0,1,1) < .5f && fast.liftError(-1,0,1,1) < .5f, "early or late release");
        check(fast.liftError(0,1,1,1) == 1, "altered cross-track error");
        List<Sample> settled = new ArrayList<>(moving.samples());
        settled.add(new Sample(2.5f,.5f,500));
        check(GestureTiming.measure(settled).liftError(1,0,1,1) == 1, "settled lift");
        settled.set(4,new Sample(8,.5f,1));
        check(GestureTiming.measure(settled) == GestureTiming.NONE, "bad time order");
        check(GestureTiming.measure(List.of()) == GestureTiming.NONE, "missing time");
        Swipe.Builder tap = new Swipe.Builder();
        tap.add(new Sample(1.98f,.5f,0));
        tap.add(new Sample(1.98f,.5f,700));
        check(!tap.gliding() && Board.LETTERS.hit(1.98f,.5f).value().equals("w"), "stationary tap changed");
    }

    private static void confidence() {
        Choice weak = new Choice("a",.15f,.03f), stronger = new Choice("b",.23f,.10f);
        List<Choice> pair = new ArrayList<>(List.of(weak,stronger));
        Decoder.adjustConfidence(pair,.15f);
        check(pair.get(1).cost()<pair.get(0).cost(),"close race");
        Choice exact = new Choice("rare",.001f,0);
        pair = new ArrayList<>(List.of(exact,new Choice("common",.05f,.045f)));
        List<Choice> original = List.copyOf(pair);
        Decoder.adjustConfidence(pair,.001f);
        check(pair.equals(original), "precise stroke lost protection");
        pair = new ArrayList<>(List.of(weak, new Choice("far",.4f,.05f)));
        original = List.copyOf(pair);
        Decoder.adjustConfidence(pair,.15f);
        check(pair.equals(original), "unambiguous result changed");
        pair = new ArrayList<>(List.of(new Choice("x",.25f,.21f),new Choice("y",.25f,.20f),
                new Choice("z",.4f,0)));
        Decoder.adjustConfidence(pair,.25f);
        check(pair.get(0).languageBonus() > pair.get(1).languageBonus(),"saturated to tie");
        for (Choice c:pair) check(c.languageBonus() >= 0 && c.languageBonus() <= Decoder.MAX_BONUS,"bonus bound");
    }

    public static void main(String[] args) throws IOException {
        timing();
        confidence();
        String base="app/src/main/assets/";
        Decoder decoder = new Decoder(new FileInputStream(base+"en_context.wmlm"),new FileInputStream(base+"english.txt"));
        Swipe held=glide(150,false);
        Crossing.Trace trace=new Crossing.Trace(100,150,held.samples());
        check(GameGuess.filter(trace).swipe().equals(held),"game and IME motion mismatch");
        List<Choice> live=decoder.decode(held,"",true);
        check(GameGuess.recognize(decoder,trace,"").words().equals(live.stream().map(Choice::word).toList()),"prediction mismatch");
        check(!live.equals(decoder.decode(glide(0,false),"",true)), "time never reached decoder");
        System.out.println("Passed timed motion, duplicate samples, release direction, confidence bounds, game and IME parity");
    }
}
