package dev.steady.keys.core;

import java.util.*;
import dev.steady.keys.core.Crossing.*;

public final class CrossingTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Crossing state or prompt mismatch");
    }

    public static void main(String[] args) {
        Crossing game = new Crossing();
        check(Crossing.PROMPTS.size() == 88);
        check(game.current().word().equals("we"));
        game.undo();
        List<Sample> path = new ArrayList<>(List.of(new Sample(1.5f,.5f,0), new Sample(1.53f,.5f,10)));
        check(!game.advance(new Trace(108, 155, path)));
        path.add(new Sample(1.87f,.55f,120));
        check(game.advance(new Trace(108, 155, path)));
        path.clear();
        check(game.at(0).samples().size() == 3);
        check(game.current().before().equals("We "));
        game.advance(null);
        check(game.position() == 2 && game.collected() == 1);
        game.undo();
        game.undo();
        check(game.collected() == 0);
        Set<Character> letters = new HashSet<>();
        for (Prompt p : Crossing.PROMPTS) {
            check(p.equals(game.current()));
            check(Decoder.validWord(p.word()));
            for (char c : p.word().toCharArray()) if (Character.isLetter(c)) letters.add(c);
            check(game.advance(null));
        }
        check(letters.size() == 26 && game.complete() && !game.advance(null));
        game.undo();
        check(game.current().word().equals("too") && game.advance(null));
        System.out.println("Crossing passed all prompts, skips, undo, trace lifetime and completion");
    }
}
