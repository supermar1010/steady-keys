package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import java.nio.file.*;
import java.util.*;

/** Everyday messages with the usual slips: "category|typed|wanted" per line, one row of counts per category. */
public class ChatTaps {
    private static final java.util.regex.Pattern AUTOMATIC=java.util.regex.Pattern.compile("^\\p{Lu}|(?<=[.!?] )\\p{Lu}|\\bI\\b(?!')");
    /** The keyboard capitalizes the first word and a lone "I" outside of what the replays cover. "I'm" is a correction. */
    private static String settle(String s) { return AUTOMATIC.matcher(s).replaceAll(m->m.group().toLowerCase(Locale.ROOT)); }
    private static Point center(char c) {
        return c==' ' ? new Point(5.4f,3.5f) : c<'a' || c>'z' ? null : Board.center(c);
    }

    /** Key centers. With {@code edge}, a substituted key is hit close to the key that was meant. */
    private static Point[] points(String typed,String wanted,boolean edge) {
        Point[] p=new Point[typed.length()];
        for (int i=0;i<p.length;i++) p[i]=center(Character.toLowerCase(typed.charAt(i)));
        String[] a=typed.split(" "), b=wanted.split(" ");
        if (edge && a.length==b.length) for (int w=0, at=0;w<a.length;at+=a[w++].length()+1) {
            String meant=b[w].replace("'","").toLowerCase(Locale.ROOT);
            if (meant.length()==a[w].length()) for (int i=0;i<meant.length();i++) {
                Point hit=p[at+i], aim=center(meant.charAt(i));
                if (hit==null || aim==null || hit.distance2(aim)>2.3f) continue;
                p[at+i]=new Point(hit.x()+.38f*(aim.x()-hit.x()),hit.y()+.38f*(aim.y()-hit.y()));
            }
        }
        return p;
    }

    public static void main(String[] args) throws Exception {
        Decoder d=CompareTaps.decoder();
        boolean show=List.of(args).contains("--all");
        for (String file:args) if (file.endsWith(".txt")) {
            Map<String,int[]> counts=new LinkedHashMap<>();
            for (String line:Files.readAllLines(Path.of(file))) {
                String[] f=line.split("\\|");
                int[] c=counts.computeIfAbsent(f[0],k->new int[7]);
                c[6]++;
                for (int level=1;level<=3;level++) for (int edge=0;edge<2;edge++) {
                    String got=CompareTaps.replay(d,f[1]+" ",level,points(f[1]+" ",f[2]+" ",edge==1)).strip();
                    if (settle(got).equals(settle(f[2]))) c[2*(level-1)+edge]++;
                    else if (show && level>1) System.out.println("  "+level+(edge==1 ? " edge   " : " center ")+f[1]+"  →  "+got+"  ("+f[2]+")");
                }
            }
            System.out.printf("%s%n%-24s %5s | %s%n",file,"exact, center/edge","of","Careful   Balanced  Bold");
            int[] sum=new int[7];
            for (var e:counts.entrySet()) { print(e.getKey(),e.getValue()); for (int i=0;i<7;i++) sum[i]+=e.getValue()[i]; }
            print("all",sum);
        }
    }
    private static void print(String name,int[] c) {
        System.out.printf("%-24s %5d | %3d/%-5d %3d/%-5d %3d/%-5d%n",name,c[6],c[0],c[1],c[2],c[3],c[4],c[5]);
    }
}
