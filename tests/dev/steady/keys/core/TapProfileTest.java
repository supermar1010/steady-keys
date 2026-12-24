package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import java.io.*;
import java.util.*;

public final class TapProfileTest {
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        var builder=new TapProfile.Builder();
        List<Point> samples=List.of(new Point(6.9f,2.66f),new Point(6.85f,3.27f),
                new Point(8,1.68f),new Point(8,2.62f),new Point(8.08f,3.32f));
        for (int i=0;i<32;i++) builder.add("N km.","n km.",samples);
        var profile=builder.build();
        check(profile.count==160,"game taps");
        var ambiguous=new TapProfile.Builder();
        ambiguous.add("book","bok",List.of(Board.center('b'),Board.center('o'),Board.center('k')));
        check(ambiguous.build().count==2,"repeated letters must have unique alignments");
        ambiguous.add("cat","cat",List.of(Board.center('c'),Board.center('f'),new Point(Float.NaN,0)));
        check(ambiguous.build().count==3,"reject wrong and malformed coordinates");
        Point low=new Point(6.83f,2.985f), center=new Point(7,2.5f);
        check(Board.LETTERS.hit(low.x(),low.y()).value().equals("n") &&
                Board.LETTERS.hit(center.x(),center.y()).value().equals("n"),"literal hits");
        check(profile.support('n',' ',low)>profile.support('n',' ',center),"space direction");
        check(profile.support(' ','n',new Point(6.9f,3.01f))>profile.support(' ','n',new Point(6.9f,3.6f)),"inverse space");
        check(profile.support('.',' ',new Point(7.53f,3.2f))>profile.support('.',' ',new Point(8.1f,3.32f)),"period");
        String dir="app/src/main/assets/";
        Decoder d=new Decoder(new FileInputStream(dir+"en_context.wmlm"),new FileInputStream(dir+"english.txt"));
        d.setTapProfile(profile);
        var run=new TapRun();
        String text="";
        for (char c:"we thenone".toCharArray()) {
            String after=text+c;
            run.tapped(cursor(text),cursor(after),String.valueOf(c),text.length()==6 ? low :
                    c==' ' ? samples.get(1) : Board.center(c));
            text=after;
        }
        var at=cursor(text);
        var touches=run.touches(run.word(at),run.pair(at));
        check(touches.tail()[3]==low && touches.pair()[6]==low,"aligned tail and pair");
        run.clear();
        check(run.touches(null,null).tail()==null && touches.tail()[3]==low,"worker snapshot survives reset");
        var pts=touches.tail().clone();
        check("the one".equals(d.rankTaps("thenone","",pts).correction(3)),"low N");
        pts[3]=center;
        check("then one".equals(d.rankTaps("thenone","",pts).correction(3)),"centered N");
        var worm=new Point[]{null,null,null,new Point(8,2.01f)};
        var result=d.rankTaps("worm","we should ",worm);
        check("work".equals(result.correction(3)) && result.correction(2)==null,"high-confidence Bold only");
        check(d.rankTaps("worm","we should ").correction(3)==null,"no coordinates");
        check(d.rankTaps("worm","a garden ",worm).correction(3)==null,"context veto");
        d.setPersonalWords(Set.of("worm"));
        check(d.rankTaps("worm","we should ",worm).correction(3)==null,"personal spelling");
        d.setPersonalWords(Set.of());
        worm[3]=Board.center('m');
        check(d.rankTaps("worm","we should ",worm).correction(3)==null,"literal center");
        System.out.println("Passed spatial taps, fixed hits, alignment, context and real-word guards");
    }

    private static EditorContext cursor(String s) { return new EditorContext(s,0,s.length(),s.length()); }
}
