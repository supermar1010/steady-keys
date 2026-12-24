package dev.steady.keys.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import dev.steady.keys.core.Board.Point;

/** Synthetic typists over text that is not in the games. Use it to look for false corrections and
 *  overfitting to one person. The noise model is simple, so treat the gains as relative. */
public class SimulateTaps {
    record Typist(String name,double dx,double dy,double sx,double sy,double slack) {}
    private static final List<Typist> TYPISTS=List.of(
            new Typist("careful",0,0,.17,.15,.2),
            new Typist("centered",0,0,.26,.22,1),
            new Typist("low",0,.16,.25,.21,1),
            new Typist("high left",-.13,-.12,.25,.21,1),
            new Typist("right",.15,.05,.25,.21,1),
            new Typist("sloppy",0,.05,.32,.27,2));

    record Typed(String keys,List<Point> points) {}

    static Typed type(String text,Typist t,Random r) {
        StringBuilder order=new StringBuilder(text);
        // Occasional timing mistakes: a dropped, doubled or swapped key.
        for (int i=1;i<order.length();i++) {
            double x=r.nextDouble()/t.slack;
            if (x<.004) order.deleteCharAt(i);
            else if (x<.006) order.insert(i,order.charAt(i));
            else if (x<.010 && i+1<order.length()) {
                char c=order.charAt(i);
                order.setCharAt(i,order.charAt(i+1));
                order.setCharAt(i+1,c);
                i++;
            }
        }
        StringBuilder keys=new StringBuilder();
        List<Point> points=new ArrayList<>();
        for (char c:order.toString().toCharArray()) {
            boolean letter=c>='a' && c<='z';
            if (!letter && c!=' ' && c!='.') {
                keys.append(c);
                points.add(null);
                continue;
            }
            Point center=letter ? Board.center(c) : new Point(c==' ' ? 6.1f : 8,3.5f);
            for (int tries=0;tries<20;tries++) {
                Point p=new Point((float)(center.x()+t.dx+r.nextGaussian()*t.sx*(c==' ' ? 1.8 : 1)),
                        (float)(center.y()+t.dy+r.nextGaussian()*t.sy));
                Board.Key hit=Board.LETTERS.hit(p.x(),p.y());
                // The simulated typist notices when a mode key opens and tries again.
                if (hit==null || !hit.letter() && !hit.value().equals(" ") && !hit.value().equals(".")) continue;
                keys.append(hit.value());
                points.add(p);
                break;
            }
        }
        return new Typed(keys.toString(),points);
    }

    /** What someone taps who leaves the capitals, umlauts and ß to the keyboard. */
    static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ä','a').replace('ö','o').replace('ü','u').replace("ß","ss");
    }
    // The keyboard capitalizes sentences and "I" by itself, outside of what the replays cover.
    private static final java.util.regex.Pattern AUTOMATIC=java.util.regex.Pattern.compile("^\\p{Lu}|(?<=[.!?] )\\p{Lu}|\\bI\\b");
    static String settle(String s) { return AUTOMATIC.matcher(s).replaceAll(m->m.group().toLowerCase(Locale.ROOT)); }

    /** Edits, with a capital in the wrong place or a missing umlaut as one each. */
    static int distance(String a,String b) {
        int edits=TapRoutes.distance(a,b);
        // Capitals only line up if no letter is missing. A sentence with other mistakes may count too few.
        if (a.length()==b.length()) for (int i=0;i<a.length();i++)
            if (a.charAt(i)!=b.charAt(i) && Character.toLowerCase(a.charAt(i))==Character.toLowerCase(b.charAt(i))) edits++;
        return edits;
    }

    public static void main(String[] args) throws Exception {
        String dir="app/src/main/assets/";
        Decoder d=new Decoder(name -> new FileInputStream(dir + name));
        boolean show=List.of(args).contains("--all"), fresh=List.of(args).contains("--deck");
        int level=args.length>0 && args[args.length-1].matches("[1-3]") ? Integer.parseInt(args[args.length-1]) : 3;
        List<String> lines=new ArrayList<>();
        if (fresh) for (int i=200;i<218;i++) for (String s:SkyRoutes.lines(i)) lines.add(s.toLowerCase(Locale.ROOT));
        else lines.addAll(Files.readAllLines(Path.of("tools/tap-corpus.txt")));
        List<String> chosen=Arrays.stream(args).filter(a->a.endsWith(".txt")).toList();
        if (!chosen.isEmpty()) {
            lines.clear();
            for (String f:chosen) for (String s:Files.readAllLines(Path.of(f))) lines.add(settle(s));
        }
        long seed=fresh ? 1009 : 7;
        System.out.println("Typed exactly as intended, taps on key centers, strength "+level);
        int changed=0;
        List<String> clean=new ArrayList<>(lines);
        if (chosen.isEmpty()) clean.addAll(Files.readAllLines(Path.of("tools/tap-literals.txt")));
        for (String want:clean) {
            String s=plain(want);
            Point[] pts=new Point[s.length()];
            for (int i=0;i<pts.length;i++) if (Character.isLetter(s.charAt(i))) pts[i]=Board.center(s.charAt(i));
            String out=settle(CompareTaps.replay(d,s,level,pts)), plain=settle(CompareTaps.replay(d,s,level,null));
            for (String o:new LinkedHashSet<>(List.of(out,plain))) if (!o.equals(want)) {
                changed++;
                System.out.println("  "+want+"  →  "+o);
            }
        }
        System.out.println(changed+" clean replays differ from the text out of "+2*clean.size());
        System.out.printf("%-10s %-10s %7s %7s %7s %7s %7s%n","typist","profile","chars","typed","fixed","exact","broke");
        // Each run owns a decoder, so they can share the machine's cores.
        List<java.util.concurrent.Callable<String>> jobs=new ArrayList<>();
        for (Typist t:TYPISTS) for (boolean fit:new boolean[]{false,true}) jobs.add(()->run(t,fit,lines,level,show,seed));
        var pool=java.util.concurrent.Executors.newFixedThreadPool(Math.max(1,Math.min(6,Runtime.getRuntime().availableProcessors()/2)));
        try { for (var f:pool.invokeAll(jobs)) System.out.print(f.get()); }
        finally { pool.shutdown(); }
    }

    private static String run(Typist t,boolean fit,List<String> lines,int level,boolean show,long seed) throws Exception {
        String dir="app/src/main/assets/";
        Decoder d=new Decoder(name -> new FileInputStream(dir + name));
        StringBuilder report=new StringBuilder();
        {
            Random r=new Random(41);
            var builder=new TapProfile.Builder();
            if (fit) for (int i=1;i<=6;i++) for (String s:SkyRoutes.lines(i)) {
                var sample=type(s.toLowerCase(Locale.ROOT),t,r);
                builder.add(s,sample.keys,sample.points);
            }
            d.setTapProfile(builder.build());
            r=new Random(seed);
            int chars=0, before=0, after=0, exact=0, broke=0;
            for (String s:lines) {
                var input=type(plain(s),t,r);
                String out=settle(CompareTaps.replay(d,input.keys,level,input.points.toArray(new Point[0])));
                int raw=distance(s,input.keys), end=distance(s,out);
                chars+=s.length(); before+=raw; after+=end;
                if (end==0) exact++;
                if (end>raw) broke++;
                if (show && end>0) report.append("  "+t.name+(fit ? "*" : "")+" "+raw+"→"+end+"  "+s+" | "+input.keys+" | "+out+"\n");
            }
            report.append(String.format("%-10s %-10s %7d %7d %7d %3d/%3d %7d%n",t.name,fit ? "fitted" : "generic",chars,before,after,exact,lines.size(),broke));
        }
        return report.toString();
    }
}
