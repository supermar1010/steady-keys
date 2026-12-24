package dev.steady.keys.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import dev.steady.keys.core.Board.Point;

/** Replay ordinary end-of-field taps. Fit records and test keystrokes are separate. */
public class CompareTaps {
    private static EditorContext cursor(String text) {
        return new EditorContext(text,0,text.length(),text.length());
    }
    static Decoder decoder() throws IOException {
        return new Decoder(name -> new FileInputStream("app/src/main/assets/"+name));
    }
    private static final char DELETE_WORD='\u0001';
    static String replay(Decoder decoder,String keys,int level,Point[] points) {
        String text="";
        TapRun run=new TapRun();
        for (int i=0;i<keys.length();i++) {
            char c=keys.charAt(i);
            Point point=points==null ? null : points[i];
            String k=String.valueOf(c);
            var at=cursor(text);
            if (c=='\b') {
                var undo=run.undo(at);
                if (undo!=null) {
                    text=text.substring(0,undo.from())+undo.value();
                    run.undone(cursor(text));
                } else {
                    run.deleted(at);
                    if (!text.isEmpty()) text=text.substring(0,text.length()-1);
                }
                continue;
            }
            if (c==DELETE_WORD) {
                text=text.replaceAll("\\S*\\s*$","");
                run.clear();
                continue;
            }
            var again=run.again(at,k);
            if (again!=null) {
                text=text.substring(0,again.word().from())+again.result()+k;
                run.corrected(cursor(text),again.word().value(),again.result()+k,point);
                continue;
            }
            if (level>0 && " .!?;:,".contains(k)) {
                var tail=run.word(at);
                var pair=run.pair(at);
                if (tail==null || !tail.value().endsWith("'")) {
                    var decision=TapRun.decide(decoder,at,tail,pair,level,run.touches(tail,pair),c==' ');
                    if (decision.candidate()!=null) {
                        var word=decision.word();
                        String replacement=word.matchCase(decision.candidate())+k;
                        text=text.substring(0,word.from())+replacement;
                        run.corrected(cursor(text),word.value(),replacement,point);
                        continue;
                    }
                }
            }
            text+=k;
            run.tapped(at,cursor(text),k,point);
        }
        return text;
    }

    private static Point[] points(String values) {
        if (values.isEmpty()) return new Point[0];
        String[] pairs=values.split(" ");
        Point[] result=new Point[pairs.length];
        for (int i=0;i<pairs.length;i++) {
            if (pairs[i].equals("-")) continue;
            String[] xy=pairs[i].split(",");
            result[i]=new Point(Float.parseFloat(xy[0]),Float.parseFloat(xy[1]));
        }
        return result;
    }

    public static void main(String[] args) throws Exception {
        Decoder decoder=decoder();
        BufferedReader in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8));
        TapProfile.Builder builder=new TapProfile.Builder();
        for (String line;(line=in.readLine())!=null;) {
            String[] r=line.split("\t",-1);
            switch (r[0]) {
                case "fit" -> builder.add(r[1],r[2],Arrays.asList(points(r[3])));
                case "freeze" -> {
                    decoder.setTapProfile(builder.build());
                    builder=new TapProfile.Builder();
                }
                case "test" -> {
                    String literal=replay(decoder,r[2],Integer.parseInt(r[1]),null);
                    String spatial=replay(decoder,r[2],Integer.parseInt(r[1]),points(r[3]));
                    System.out.println(literal+"\t"+spatial);
                }
                default -> throw new IOException("Unknown replay command");
            }
        }
    }
}
