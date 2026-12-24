package dev.steady.keys.core;

import java.io.*;
import java.util.*;

public final class RevisitTest {
    private static void check(boolean ok, String detail) { if (!ok) throw new AssertionError(detail); }

    private static Swipe trace(String letters) {
        return new Swipe(letters.chars().mapToObj(c -> Board.center((char)c)).toList(), List.of());
    }

    private static void expect(Decoder d, String shape, String left, String right, String expected) {
        var ranked = d.revisit(trace(shape), left, right, () -> false);
        check(!ranked.isEmpty() && ranked.get(0).word().equals(expected), left+" "+expected+" "+right+" "+ranked);
    }

    private static void history() {
        SwipeHistory h = new SwipeHistory();
        Swipe first = trace("met"), second = trace("meet");
        h.remember(3,"met", first);
        h.remember(11,"met", second);
        EditorContext c = new EditorContext("We met and met.", 0, 4, 4);
        check(h.get(c, c.word()) == first, "first occurrence");
        c = new EditorContext("and met.", 7, 4, 7);
        check(h.get(c, c.word()) == second, "same word, different position");
        h.edit(3, 6, 4);
        c = new EditorContext("We meet and met.", 0, 13, 13);
        check(h.get(c, c.word()) == second, "length-changing replacement shifts next word");
        h.verify(new EditorContext("We meet and pet.", 0, 13, 13));
        check(h.isEmpty(), "modified word invalidated");
        for (int i=0; i<=32; i++) h.remember(i*4,"met",first);
        c = new EditorContext("met and met", 0, 1, 1);
        check(h.get(c,c.word()) == null, "bounded history");
        c = new EditorContext(" met ", -1, 2, 2);
        check(h.get(c,c.word()) == null, "unknown document offset");
        h.clear();
        check(h.isEmpty(), "end of editor");
        check(new EditorContext("Were next", 0, 1, 3).word() == null, "partial selection");
        check(new EditorContext("Were next", 0, 0, 9).word() == null, "multiple words");
        check(new EditorContext("👋 WE’RE here", 0, 5, 5).word().matchCase("were").equals("WERE"), "all caps");
        check(new EditorContext("It's late", 0, 0, 4).word().matchCase("its").equals("Its"), "title case");
        check(new EditorContext("a123", 0, 1, 1).word() == null, "partial token");
    }

    public static void main(String[] args) throws Exception {
        String dir = "app/src/main/assets/";
        Decoder d = new Decoder(new FileInputStream(dir+"en_context.wmlm"), new FileInputStream(dir+"english.txt"));
        expect(d,"met","We"," again last week","met");
        expect(d,"met","We"," every Friday","meet");
        expect(d,"met","We",". Every Friday","met");
        expect(d,"fel","I"," down the stairs","fell");
        expect(d,"fel","I"," a little tired","feel");
        expect(d,"were","They"," going home now","were");
        expect(d,"were",""," you there yesterday","were");
        expect(d,"were",""," going to be","we're");
        expect(d,"wel",""," be there soon","we'll");
        expect(d,"wel",""," done my friend","well");
        check(d.decode(trace("met"),"We",true).get(0).word().equals("met"), "no suffix leakage");
        for (String[] pair : new String[][]{{"teh","the"},{"dont","don't"},{"hellp","hello"},
                {"wrold","world"},{"recieve","receive"},{"writ","write"},{"hapoy","happy"}}) {
            var words = d.suggestTaps(pair[0],"");
            check(words.get(0).equals(pair[1]), Arrays.toString(pair)+words);
        }
        check(d.suggestTaps("me", "Yesterday I ").get(0).equals("met"), "past tense");
        check(d.suggestTaps("me", "Tomorrow we will ").get(0).equals("meet"), "future tense");
        check(d.nextWords("We ")[0].equals("have"), "next verb");
        check(d.nextWords("I ate an ")[0].equals("apple"), "next noun");
        check(d.nextWords("We meet ")[0].equals("at"), "next preposition");
        check(Set.of(d.nextWords("They ")).size() == 3, "three distinct predictions");
        d.setPersonalWords(Set.of("quuxville"));
        check(d.suggestTaps("quuxv","").contains("quuxville"), "personal completion");
        d.setPersonalWords(Set.of());
        check(!d.suggestTaps("quuxv","").contains("quuxville"), "remove personal completion");
        for (String sample : List.of("hellothere","hellobthere","hellonthere","hellomthere","hello.there")) {
            var result=d.rankTaps(sample,"");
            check("hello there".equals(result.correction(2)), sample+" "+result);
            check(result.correction(0)==null && result.choices().get(0).equals("hello there"), "off keeps suggestions");
        }
        check("good morning".equals(d.rankTaps("goodmorning","").correction(2)),"missing separator");
        for (String sample : List.of("hello.com","example.org","a.b.c","inside","iPhone","HELLOTHERE","writ","home","me"))
            check(d.rankTaps(sample,"").correction(3)==null,"leave literal "+sample);
        check("the".equals(d.rankTaps("teh","").correction(1)), "careful transposition");
        check(d.rankTaps("hapoy","").correction(1)==null && "happy".equals(d.rankTaps("hapoy","").correction(2)), "balanced");
        check(d.rankTaps("tge","").correction(2)==null && "the".equals(d.rankTaps("tge","").correction(3)), "bold");
        for (String[] sample:new String[][]{
                {"novodybknows","","nobody knows"},
                {"aboutbthebnew","they're enthusiastic ","about the new"},
                {"thenprocesssion","everyone watched ","the procession"},
                {"thrnporrisge","try adding some cinnamon to ","the porridge"},
                {"weekwnd","remember to pack your backpack for the ","weekend"},
                {"aroun d","some students gathered ","around"},
                {"plannu g","were ","planning"},
                {"badwment","we could hear the thunder from the ","basement"},
                {"carefukky","our manager ","carefully"},
                {"yhe","please leave ","the"},
                {"nor al","","normal"},{"di ner","","dinner"},{"hel lo","","hello"},
                {"whatwoukd","but ","what would"},{"whqtwould","but ","what would"},
                {"do.next","I wonder what astra will ","do next"}}) {
            var result=d.rankTaps(sample[0],sample[1]);
            check(sample[2].equals(result.correction(3)),Arrays.toString(sample)+" "+result);
            check(result.correction(0)==null && sample[2].equals(result.choices().get(0)),"manual repair");
        }
        for (String sample:List.of("in to","no one","good night","we are","can not","may be","go.to","do.com","do.next.org"))
            check(d.rankTaps(sample,"").correction(3)==null, "protected: "+sample);
        for (String word:List.of("well","were","worm","its","we a","plan b","new i","a.com","the.new.org"))
            check(d.rankTaps(word,"").correction(3)==null,"ambiguous literal "+word);
        check(d.rankTaps("badwment","from the ").correction(2)==null,"two nearby slips require Bold");
        d.setPersonalWords(Set.of("badwment","novodybknows","yhe"));
        for (String word:List.of("badwment","novodybknows","yhe"))
            check(d.rankTaps(word,"please leave ").correction(3)==null,"keep personal "+word);
        d.setPersonalWords(Set.of());
        // Try all consecutive word pairs in the game deck with a neutral prefix.
        Set<String> pairs=new HashSet<>();
        for (int i=1;i<=SkyRoutes.ROUNDS;i++) for (String line:SkyRoutes.lines(i)) {
            String[] terms=line.toLowerCase(Locale.ROOT).replaceAll("[.?]","").split(" ");
            for (int j=1;j<terms.length;j++) pairs.add(terms[j-1]+" "+terms[j]);
        }
        // Without its real context "were waiting" does look like "we're waiting".
        for (String pair:pairs) {
            String result=d.rankTaps(pair,"").correction(3);
            check(result==null || pair.equals(result.replace("'","")),"false join: "+pair+" "+result);
        }
        int inContext=0;
        for (int i=1;i<=SkyRoutes.ROUNDS;i+=9) for (String line:SkyRoutes.lines(i)) {
            String[] terms=line.toLowerCase(Locale.ROOT).replaceAll("[.?]","").split(" ");
            String left="";
            for (int j=1;j<terms.length;j++) {
                String pair=terms[j-1]+" "+terms[j], result=d.rankTaps(pair,left).correction(3);
                check(result==null,"changed "+left+"["+pair+"] to "+result);
                check(d.rankTaps(terms[j-1],left).correction(3)==null,"changed "+left+"["+terms[j-1]+"]");
                left+=terms[j-1]+" ";
                inContext++;
            }
        }
        System.out.println("No automatic changes across "+pairs.size()+" distinct game word pairs or "+inContext+" in context");
        d.setPersonalWords(Set.of("hellonthere"));
        check(d.rankTaps("hellonthere","").correction(3)==null,"personal word");
        TapRun taps=new TapRun();
        EditorContext at=new EditorContext("",0,0,0);
        for (String key: List.of("t","e","h")) {
            EditorContext after=new EditorContext(at.text()+key,0,at.start()+1,at.end()+1);
            taps.tapped(at,after,key);
            at=after;
        }
        check(taps.word(at).value().equals("teh"),"fresh taps");
        taps.verify(new EditorContext("teh",0,1,1));
        check(taps.word(at)==null,"navigation invalidates");
        taps.corrected(new EditorContext("the ",0,4,4),"teh","the ");
        check(taps.undo(new EditorContext("the ",0,4,4)).value().equals("teh"),"undo spelling");
        check(taps.undo(new EditorContext("then",0,4,4))==null,"stale undo");
        taps.clear();
        at=new EditorContext("",0,0,0);
        for (String key:List.of("n","o","r"," ","a","l")) {
            var after=new EditorContext(at.text()+key,0,at.start()+1,at.start()+1);
            taps.tapped(at,after,key);
            at=after;
        }
        check(taps.pair(at).value().equals("nor al"),"space kept for reconsideration");
        taps.verify(null);
        check(taps.pair(at)==null,"expired pair");
        for (String input:List.of("if i","for a")) {
            taps.clear();
            for (int i=0;i<input.length();i++)
                taps.tapped(new EditorContext(input.substring(0,i),0,i,i),
                        new EditorContext(input.substring(0,i+1),0,i+1,i+1),input.substring(i,i+1));
            check(taps.pair(new EditorContext(input,0,input.length(),input.length()))==null,
                    "single word must keep its separator: "+input);
        }
        var replay=ReplayText.EMPTY;
        for (String key:List.of("n","o","r"," ","a","l")) replay=replay.apply(new ReplayText.Edit(0,0,0,key));
        replay=replay.apply(new ReplayText.Edit(0,6,0,"normal "));
        check(replay.text().equals("normal ") && replay.caret()==7,"merge replay");
        replay=replay.apply(new ReplayText.Edit(0,7,0,"nor al"));
        check(replay.apply(new ReplayText.Edit(-2,1,0,"m")).text().equals("normal"),"replay move and replace");
        check(ReplayText.EMPTY.apply(new ReplayText.Edit(0,15,0,"hello")).text().equals("hello"),"limited window");
        check(ReplayText.EMPTY.legacy("Tap  ·  h").legacy("Tap  ·  i").legacy("Space").legacy("Swipe  ·  there")
                .text().equals("hi there"),"older capture");
        history();
        System.out.println("Verified bidirectional context, tap suggestions, swipe history and word boundaries");
    }
}
