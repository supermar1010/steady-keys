package dev.steady.keys.core;

import dev.steady.keys.core.Crossing.*;
import java.util.*;
import java.io.*;

public final class SkyRoutesTest {
    private static void check(boolean test, String reason) {
        if (!test) throw new AssertionError(reason);
    }

    public static void main(String[] args) throws IOException {
        check(TapRoutes.distance("Hello World.", "hello world.")==0,"case insensitive");
        check(TapRoutes.distance("normal","nor al")==1,"space substitution");
        check(TapRoutes.distance("What would","whatwoukd")==2,"space and letter");
        check(TapRoutes.distance("next?", "next")==1,"punctuation");
        check(TapRoutes.accuracy(1,235).equals("99.6%"),"partial accuracy");
        check(TapRoutes.accuracy(0,235).equals("100%"),"exact accuracy");
        for (int n=1;n<=SkyRoutes.ROUNDS;n++) {
            List<String> lines=SkyRoutes.lines(n);
            List<Prompt> labels=TapRoutes.prompts(lines);
            check(labels.size()==6,"sentence count");
            for (int i=0;i<6;i++)
                check(labels.get(i).word().equals(lines.get(i).toLowerCase(Locale.ROOT)), "whole sentence");
        }
        Set<String> unique = new HashSet<>(List.of(Crossing.LINES));
        Set<String> words = new TreeSet<>();
        String assets = "app/src/main/assets/";
        WordModel model = new WordModel(new FileInputStream(assets+"en_context.wmlm"),WordModel.Export.ENGLISH);
        Set<String> dictionary = new HashSet<>(model.ids.keySet());
        try (BufferedReader reader = new BufferedReader(new FileReader(assets+"english.txt"))) {
            reader.lines().forEach(dictionary::add);
        }
        for (int number = 1; number <= SkyRoutes.ROUNDS; number++) {
            List<String> lines = SkyRoutes.lines(number);
            check(lines.size() == 6, "wrong round size");
            for (String line : lines) check(unique.add(line), "early repeat " + line);
            for (Prompt p : Crossing.prompts(lines)) {
                check(Decoder.validWord(p.word()), "unswipable " + p.word());
                check((p.before()+p.word()).equalsIgnoreCase(p.text().substring(0,p.end())), "wrong context");
                words.add(p.word());
            }
        }
        check(SkyRoutes.lines(1).equals(SkyRoutes.lines(SkyRoutes.ROUNDS+1)), "bad wrap");
        System.out.println("Checked " + (unique.size()-Crossing.LINES.length) + " distinct sentences, " + words.size() + " words");
        words.removeAll(dictionary);
        check(words.isEmpty(), "unrecognizable words " + words);
        Trace stroke = new Trace(100,120,List.of(new Sample(1.5f,.5f,0),new Sample(1.8f,.5f,60)));
        check(GameGuess.recognize(null,stroke,"").words().equals(List.of("w")), "tap gate");
        check(GameGuess.recognize(null,null,"").route().equals("skip"), "skip");
        Trace off = new Trace(100,120,List.of(new Sample(0,1.5f,0),new Sample(2,1.5f,100)));
        check(GameGuess.recognize(null,off,"").route().equals("nonletter"), "off-board start");
    }
}
