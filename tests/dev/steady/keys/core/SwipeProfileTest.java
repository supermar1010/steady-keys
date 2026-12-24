package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import dev.steady.keys.core.Crossing.*;
import java.io.*;
import java.util.*;

public final class SwipeProfileTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static List<Point> path(String letters, float offset) {
        List<Point> points = new ArrayList<>();
        for (char c : letters.toCharArray()) {
            if (c == '\'') continue;
            Point p = Board.center(c);
            points.add(new Point(p.x() + offset, p.y()));
        }
        return points;
    }

    private static Crossing training(int count, boolean corruptFirstLine) {
        Crossing game = new Crossing();
        while (game.position() < count) {
            Prompt prompt = game.current();
            float shift = corruptFirstLine && prompt.line() == 0 ? -2 : .47f;
            List<Sample> samples = new ArrayList<>();
            for (Point p : path(prompt.word(), shift))
                samples.add(new Sample(p.x(), p.y(), 80L*samples.size()));
            check(game.advance(new Trace(120, 180, samples)), "invalid test stroke");
        }
        return game;
    }

    private static String best(Decoder d, List<Point> path, String context) {
        List<Decoder.Choice> result = d.decode(path, context, true);
        return result.isEmpty() ? "" : result.get(0).word();
    }

    public static void main(String[] args) throws IOException {
        Crossing small = training(SwipeProfile.MIN_TRACES-1, false);
        small.advance(null);
        small.advance(new Trace(120, 180, List.of(new Sample(1,1,0), new Sample(1.4f,1,20))));
        check(SwipeProfile.fit(small) == SwipeProfile.GENERIC, "included a skip or near-tap");
        Crossing run = training(Crossing.PROMPTS.size(), false);
        SwipeProfile fitted = SwipeProfile.fit(run);
        check(fitted.count == run.position(), "missing training samples");
        SwipeProfile fold = SwipeProfile.fit(run, 0);
        SwipeProfile changed = SwipeProfile.fit(training(run.position(), true), 0);
        check(fold.count == 81, "whole sentence must be withheld");
        for (char c = 'a'; c <= 'z'; c++) {
            Point center = Board.center(c);
            for (int side : new int[]{0, 2}) {
                check(fold.predicted(c, side).equals(changed.predicted(c, side)), "label leakage");
                check(Math.abs(fitted.predicted(c, side).x() - center.x() - .47f) < .12f,
                        "missed spatial bias");
                check(Math.abs(fitted.predicted(c, side).y() - center.y()) < .001f, "vertical drift");
            }
        }
        for (int axis = 0; axis < 4; axis++)
            check(fold.spread(axis) == changed.spread(axis) && fold.spread(axis) > 0, "uncertainty leak");

        String dir = "app/src/main/assets/";
        Decoder d = new Decoder(new FileInputStream(dir+"en_context.wmlm"), new FileInputStream(dir+"english.txt"));
        // Context now resolves the .90-key shift even without calibration.
        check(best(d, path("were", .90f), "They").equals("were"), "missed the close contextual choice");
        List<Point> shifted = path("were", 1f);
        String baseline = best(d, shifted, "They");
        d.setProfile(fitted);
        check(!baseline.equals("were") && best(d, shifted, "They").equals("were"), "profile had no effect");
        check(Board.LETTERS.hit(shifted.get(0).x(), shifted.get(0).y()).value().equals("e"), "moving tap");
        d.setProfile(SwipeProfile.GENERIC);
        check(best(d, shifted, "They").equals(baseline), "profile reset failed");
        check(best(d, path("keybard", 0), "bring your").equals("keyboard"), "omitted letter");
        check(best(d, path("wtaer", 0), "drink some").equals("water"), "transposition");
        List<Point> shortLift = path("window", 0);
        shortLift.set(shortLift.size()-1, new Point(3.1f, .5f));
        check(best(d, shortLift, "open the").equals("window"), "early lift outside old radius");
        System.out.println("Passed profile fitting, withheld sentences, reset, fixed taps, edits and early lift");
    }
}
