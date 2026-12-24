package dev.steady.keys.core;

import dev.steady.keys.core.Board.*;
import dev.steady.keys.core.Crossing.Sample;
import java.util.*;

/** Synthetic touches. The rates compare rules with each other and say little about a real hand. */
public final class SwipeGateTest {
    private static final float COL=41.1f, ROW=59; // dp
    private static final int COUNT=20000;

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    private static boolean swipe(List<Sample> path, boolean secondFinger) {
        SwipeGate gate=new SwipeGate(1);
        Sample a=path.get(0), z=path.get(path.size()-1);
        gate.start(a.x()*COL,a.y()*ROW,a.ms());
        for (Sample p:path) gate.move(p.x()*COL,p.y()*ROW,p.ms());
        Key from=Board.LETTERS.hit(a.x(),a.y()), to=Board.LETTERS.hit(z.x(),z.y());
        return gate.swipe(!secondFinger && to!=null && to!=from && to.letter());
    }

    /** The earlier rule: any point at least .68 key units away. */
    private static boolean distanceOnly(List<Sample> path) {
        return new Crossing.Trace(1,1,path).excursion()>=.68f;
    }

    /** Minimum-jerk movement between two times, reported every 8 ms, still before and after. */
    private static List<Sample> move(Point a, Point b, double from, double to, double lift) {
        List<Sample> path=new ArrayList<>();
        for (int t=0;;t+=8) {
            double at=Math.min(t,lift), u=Math.max(0,Math.min(1,(at-from)/(to-from)));
            float f=(float)(u*u*u*(10-15*u+6*u*u));
            path.add(new Sample(a.x()+f*(b.x()-a.x()),a.y()+f*(b.y()-a.y()),(long)at));
            if (t>=lift) return path;
        }
    }

    private static double between(Random r, double a, double b) { return a+(b-a)*r.nextDouble(); }

    private static Point near(Point p, double noise, Random r) {
        return new Point(p.x()+(float)(noise*1.15*r.nextGaussian()),p.y()+(float)(noise*r.nextGaussian()));
    }

    private enum Slip { ROLL, SMEAR, SKID }

    // Roll off at the end, smear throughout, or skid on landing.
    private static List<Sample> tap(Random r, Slip kind, double min, double max) {
        Point a;
        Key key;
        do {
            a=near(Board.center((char)('a'+r.nextInt(26))),.15,r);
            key=Board.LETTERS.hit(a.x(),a.y());
        } while (key==null || !key.letter());
        double angle=between(r,0,2*Math.PI), dp=between(r,min,max), lift=between(r,45,130);
        Point b=new Point(a.x()+(float)(dp*Math.cos(angle))/COL,a.y()+(float)(dp*Math.sin(angle))/ROW);
        return switch (kind) {
            case ROLL -> move(a,b,lift*.5,lift*1.05,lift);
            case SMEAR -> move(a,b,0,lift,lift);
            case SKID -> move(a,b,0,lift*.5,lift);
        };
    }

    private static List<Sample> word(Random r, String word, double fast, double slow) {
        double time=between(r,fast,slow);
        return move(near(Board.center(word.charAt(0)),.15,r),near(Board.center(word.charAt(1)),.15,r),0,time,time+between(r,0,30));
    }

    private interface Touch { List<Sample> next(Random r); }

    private static void rate(String name, boolean intended, boolean secondFinger, double limit, Touch touch) {
        Random r=new Random(41);
        int before=0, after=0;
        for (int i=0;i<COUNT;i++) {
            List<Sample> path=touch.next(r);
            if (distanceOnly(path)!=intended) before++;
            if (swipe(path,secondFinger)!=intended) after++;
        }
        System.out.printf("%-38s %-6s %5.1f%% -> %5.1f%%%n",name,intended ? "missed" : "false",100.0*before/COUNT,100.0*after/COUNT);
        check(100.0*after/COUNT<=limit,name);
    }

    private static void rates() {
        // Rolls leave a key only at lift. Movement during the whole contact is harder to tell apart.
        double[] near={0,3,7}, far={0,18,35};
        for (Slip kind:Slip.values()) {
            String name="slip, "+kind.name().toLowerCase(Locale.ROOT);
            rate(name+" 5-35 dp",false,false,near[kind.ordinal()],r -> tap(r,kind,5,35));
            rate(name+" 25-50 dp",false,false,far[kind.ordinal()],r -> tap(r,kind,25,50));
        }
        rate("next finger lands, 5-50 dp",false,true,0,r -> tap(r,Slip.values()[r.nextInt(3)],5,50));
        // Every pair of neighbors in a row has the same geometry.
        rate("swipe er, 120-260 ms",true,false,12,r -> word(r,"er",120,260));
        rate("swipe er, 80-120 ms",true,false,33,r -> word(r,"er",80,120));
        rate("swipe es, 120-260 ms",true,false,1,r -> word(r,"es",120,260));
        rate("swipe es, 80-120 ms",true,false,8,r -> word(r,"es",80,120));
        rate("swipe da, 80-260 ms",true,false,.1,r -> word(r,"da",80,260));
    }

    /** Milliseconds, then dp right and down of touch-down. */
    private static SwipeGate stroke(float density, float... points) {
        SwipeGate gate=new SwipeGate(density);
        gate.start(100*density,100*density,5000);
        for (int i=0;i<points.length;i+=3)
            gate.move((100+points[i+1])*density,(100+points[i+2])*density,5000+(long)points[i]);
        return gate;
    }

    private static void rule() {
        for (float d:new float[]{1,2.625f,3.5f}) {
            check(!stroke(d,0,0,0,700,0,0).started(),"still");
            check(!stroke(d,20,9,0,300,29,0).started() && !stroke(d,20,0,9,300,0,29).started(),"same distance both ways");
            SwipeGate er=stroke(d,20,9,0,60,25,0,100,41,0);
            check(er.started() && !er.clear() && er.swipe(true),"short swipe");
            check(!er.swipe(false),"same key or another finger");
            check(!stroke(d,60,0,0,85,20,0,100,41,0).swipe(true),"rolled off");
            check(stroke(d,20,30,0,40,57,0).clear() && stroke(d,20,30,0,40,57,0).swipe(false),"past the next key");
            check(stroke(d,40,41,0,80,20,0).clear(),"there and back");
            check(!stroke(d,20,20,0,40,0,0,60,20,0,80,0,0).swipe(true),"rubbing in place");
            SwipeGate again=stroke(d,20,60,0);
            again.start(0,0,0);
            check(!again.started() && !again.swipe(true),"reset");
        }
    }

    public static void main(String[] args) {
        rule();
        rates();
        System.out.println("Passed swipe gate rules and synthetic false and missed swipes, distance alone -> gate");
    }
}
