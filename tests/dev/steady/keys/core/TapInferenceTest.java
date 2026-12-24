package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import java.io.*;
import java.util.*;

/** One check per class of tap mistake, with the literal spellings that look like it. */
public final class TapInferenceTest {
    private static Decoder d;
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Point[] centers(String keys) {
        Point[] p=new Point[keys.length()];
        for (int i=0;i<p.length;i++) {
            char c=keys.charAt(i);
            p[i]=c==' ' ? new Point(6,3.5f) : c=='.' ? new Point(8,3.5f) : c=='\'' ? null : Board.center(c);
        }
        return p;
    }
    /** Move one tap to a fraction of the way toward the center of the key that was meant. */
    private static Point[] toward(Point[] p,int i,Point meant,float part) {
        p[i]=new Point(p[i].x()+part*(meant.x()-p[i].x()),p[i].y()+part*(meant.y()-p[i].y()));
        return p;
    }
    private static void expect(String left,String keys,String result) {
        var r=d.rankTaps(keys,left,centers(keys),true);
        check(Objects.equals(result,r.correction(3)),left+"["+keys+"] expected "+result+" "+r);
    }

    public static void main(String[] args) throws Exception {
        String dir="app/src/main/assets/";
        d=new Decoder(name -> new FileInputStream(dir + name));

        // One word beats two words that happen to fit.
        expect("we can't leave ","wihtout","without");
        expect("i forgot to call ","themm","them");
        // A missing last letter is an edit, not a completion.
        expect("he already ","finishe","finished");
        expect("the food was ","fantasti","fantastic");
        check(d.rankTaps("becau","i left ").choices().get(0).equals("because"),"completions stay in the strip");

        // The next word settles an apostrophe.
        expect("","were leaving","we're leaving");
        expect("i think ","its raining","it's raining");
        expect("","lets eat","let's eat");
        for (String[] keep:new String[][]{{"","were you"},{"","its color"},{"she ","lets him"},{"they ","were leaving"},
                {"","well done"},{"i feel ","ill today"}}) expect(keep[0],keep[1],null);

        // The space can move by one letter or replace a letter.
        expect("she ","opene dthe","opened the");
        Point[] low=centers("ca  come");
        low[2]=new Point(6.9f,3.1f);
        check("can come".equals(d.rankTaps("ca  come","i hope you ",low).correction(3)),"n below its key");
        low=centers("the  at");
        for (String keep:List.of("the  dog","the  ants"))
            check(d.rankTaps(keep,"she fed ",centers(keep)).correction(3)==null,"a doubled space can be just that");
        low[4]=new Point(4.1f,3.1f);
        check("the cat".equals(d.rankTaps("the  at","she fed ",low).correction(3)),"c below its key");
        expect("the ","plan b",null);
        for (String s:List.of("in to","no one","a lot","any more")) expect("",s,null);
        // Even a centered Space can stand for a letter when the pieces make no sense.
        expect("","nor al","normal");
        expect("we were ","plannu g","planning");
        // At the start neither language is likelier, which leaves less room between the readings.
        expect("","novodybknows","nobody knows");
        // Three words can run together.
        Point[] joined=centers("aboutnthenbeach");
        for (int i:new int[]{5,9}) joined[i]=new Point(6.9f,2.9f);
        check("about the beach".equals(d.rankTaps("aboutnthenbeach","i was thinking ",joined).correction(3)),"three words");

        // A period is directly below M.
        low=centers("itm");
        low[2]=new Point(8,2.9f);
        check("it.".equals(d.rankTaps("itm","please send ",low,true).correction(3)),"low M before a space");
        check("it".equals(d.rankTaps("itm","please send ",low,false).correction(3)),"no doubled period");
        low=centers("s.all");
        low[1]=new Point(8,3.1f);
        check("small".equals(d.rankTaps("s.all","he has a ",low).correction(3)),"M below its key");
        for (String s:List.of("team","from","hello.com","e.g","go.to")) expect("",s,null);

        // Two-letter words need strong context and a plausible touch.
        check("in".equals(d.rankTaps("jn","they live ",toward(centers("jn"),0,Board.center('i'),.4f)).correction(3)),"jn");
        // An abbreviation waits for the next word.
        Point[] pair=toward(centers("hr said"),1,Board.center('e'),.45f);
        check(d.rankTaps("hr","yesterday ",Arrays.copyOf(pair,2)).correction(3)==null,"hr alone");
        check("he said".equals(d.rankTaps("hr said","yesterday ",pair).correction(3)),"hr in context");
        for (String[] keep:new String[][]{{"talk to the ","hr"},{"it starts at six ","pm"},{"is it ","ok"},{"he is ","on"},{"","my"}})
            expect(keep[0],keep[1],null);

        // Real words only change near the edge of a key.
        Point[] edge=toward(centers("fawn"),0,Board.center('d'),.45f);
        check("dawn".equals(d.rankTaps("fawn","we woke up at ",edge).correction(3)),"edge");
        check(d.rankTaps("fawn","we woke up at ",edge).correction(2)==null,"Bold only");
        expect("we woke up at ","fawn",null);
        check(d.rankTaps("fawn","the deer and her ",edge).correction(3)==null,"context");

        // Several taps can miss in the same direction.
        Point[] shifted=centers("zjr");
        for (int i=0;i<3;i++) toward(shifted,i,Board.center("the".charAt(i)),.45f);
        check("the".equals(d.rankTaps("zjr","close ",shifted).correction(3)),"shifted hand");

        // Shorthand is neither a typo nor a suggestion.
        for (String s:List.of("lol","omg","idk","btw","wifi")) expect("",s,null);
        check(!d.rankTaps("wif","the ").choices().contains("wifi"),"never suggested");

        // Backspace inside a word keeps the rest of the run.
        check(type("we talked fot⌫r abiut an hour. ").equals("we talked for about an hour. "),"erase");
        check(type("a beautidk⌫ul day ").equals("a beautiful day "),"erase within a typo");
        // Erasing a space before punctuation keeps the correction. Space restores the literal taps.
        check(type("we met yestetday ⌫. ").equals("we met yesterday. "),"space then period");
        check(type("we met yestetday ⌫ ").equals("we met yestetday "),"keep literal");
        check(type("we met yestetday ⌫.⌫.").equals("we met yestetday."),"second undo is final");
        // A corrected word can still trade its space.
        check(type("they walke dthe dog ").equals("they walked the dog "),"moved space after a correction");

        // Space in the middle of a word leaves a fragment that gets corrected. The rest of the
        // word brings back the original taps. 
        String[][] torn={{"she was very exci ted ","she was very excited "},
                {"i want to rwmem ber ","i want to remember "},{"that is imprt ant ","that is important "},
                {"we saw zhe dog ","we saw the dog "},{"i like zhe red one ","i like the red one "}};
        for (String[] t:torn) check(type(t[0]).equals(t[1]),t[0]+"became "+type(t[0]));
        // The same with a thumb that drifts left. N is hit on the top edge of Space.
        String drift="were lka bing ";
        Point[] p=centers(drift);
        float[][] off={{-.25f,-.48f},{.35f,.22f},{-.09f,.37f},{.44f,-.5f},{.40f,.30f},{-.15f,.07f},{-.31f,.07f},{.46f,.24f}};
        for (int i=0;i<off.length;i++) p[i+5]=new Point(p[i+5].x()+off[i][0],p[i+5].y()+off[i][1]);
        check(type("were lka ",p).equals("we're okay "),"the fragment alone "+type("were lka ",p));
        check(type(drift,p).equals("we're planning "),"the whole word "+type(drift,p));
        check(type("were lka ⌫⌫",p).equals("were lk"),"undo still returns the taps "+type("were lka ⌫⌫",p));

        // Unapplied or foreign edits end the run.
        TapRun run=new TapRun();
        EditorContext a=at("te"), b=at("tes");
        run.tapped(at(""),at("t"),"t");
        run.tapped(at("t"),a,"e");
        run.tapped(a,b,"s");
        run.deleted(b);
        check(run.active(),"waiting for the editor");
        run.verify(at("te"));
        check(run.word(at("te")).value().equals("te"),"applied");
        run.deleted(at("te"));
        run.verify(at("te"));
        check(run.word(at("te"))==null,"not applied");
        System.out.println("Passed boundary, apostrophe, period, short-word, edge, backspace and undo classes");
    }

    private static EditorContext at(String s) { return new EditorContext(s,0,s.length(),s.length()); }

    /** The same steps as the keyboard, one tap at a time. */
    private static String type(String keys) { return type(keys,null); }
    private static String type(String keys,Point[] touches) {
        String text="";
        TapRun run=new TapRun();
        for (int i=0;i<keys.length();i++) {
            char c=keys.charAt(i);
            var here=at(text);
            String k=String.valueOf(c);
            if (c=='⌫') {
                var undo=run.undo(here);
                if (undo!=null) {
                    text=text.substring(0,undo.from())+undo.value();
                    run.undone(at(text));
                } else {
                    run.deleted(here);
                    text=text.substring(0,text.length()-1);
                }
                continue;
            }
            Point p=touches!=null ? touches[i] : c==' ' ? new Point(6,3.5f) : c=='.' ? new Point(8,3.5f) : Board.center(c);
            var again=run.again(here,k);
            if (again!=null) {
                text=text.substring(0,again.word().from())+again.result()+k;
                run.corrected(at(text),again.word().value(),again.result()+k,p);
                continue;
            }
            if (c==' ' || c=='.') {
                var tail=run.word(here);
                var pair=run.pair(here);
                var decision=TapRun.decide(d,here,tail,pair,3,run.touches(tail,pair),c==' ');
                if (decision.candidate()!=null) {
                    text=text.substring(0,decision.word().from())+decision.candidate()+k;
                    run.corrected(at(text),decision.word().value(),decision.candidate()+k,p);
                    continue;
                }
            }
            text+=k;
            run.tapped(here,at(text),k,p);
        }
        return text;
    }
}
