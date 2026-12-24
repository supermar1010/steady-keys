package dev.steady.keys.core;

import java.util.*;
import dev.steady.keys.core.Board.Point;
import dev.steady.keys.core.Crossing.*;

/** Only the filtered stroke and already completed words go to the keyboard. */
public record GameGuess(String route, List<String> words) {
    public GameGuess { words = List.copyOf(words); }

    public record Stroke(String route, Swipe swipe) {}

    public static Stroke filter(Trace trace) {
        Swipe.Builder builder = new Swipe.Builder();
        for (Sample sample : trace.samples()) builder.add(sample);
        Swipe swipe = builder.finish();
        Point first = swipe.points().get(0);
        Board.Key key = Board.LETTERS.hit(first.x(), first.y());
        // The game only asks for swipes, so distance is enough here. SwipeGate has to rule out taps.
        String route = key == null || !key.letter() ? "nonletter" : trace.excursion() >= .68f ? "swipe" : "tap";
        return new Stroke(route, swipe);
    }

    public static GameGuess recognize(Decoder decoder, Trace trace, String before) {
        if (trace == null) return new GameGuess("skip", List.of());
        Stroke stroke = filter(trace);
        List<String> words = new ArrayList<>();
        if (stroke.route.equals("swipe")) {
            for (Decoder.Choice choice : decoder.decode(stroke.swipe, before, true)) words.add(choice.word());
        } else if (stroke.route.equals("tap")) {
            Point p = stroke.swipe.points().get(0);
            words.add(Board.LETTERS.hit(p.x(), p.y()).value());
        }
        return new GameGuess(stroke.route, words);
    }
}
