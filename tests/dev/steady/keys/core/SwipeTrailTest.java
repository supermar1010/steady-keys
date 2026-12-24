package dev.steady.keys.core;

import java.util.ArrayList;
import java.util.List;

public final class SwipeTrailTest {
    private record Point(float x, float y, float radius) {}
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private static List<Point> draw(SwipeTrail trail, long now) {
        List<Point> points = new ArrayList<>();
        trail.render(now, (x,y,r) -> {
            check(Float.isFinite(x + y + r) && r > 0, "finite positive geometry");
            points.add(new Point(x,y,r));
        });
        return points;
    }

    private static float tip(int ms, float density) {
        SwipeTrail trail = new SwipeTrail(density);
        for (int i=0; i<=12; i++) trail.add(10*i*density, 0, i*ms);
        List<Point> line = draw(trail, 12L*ms);
        Point head = line.get(line.size()-1);
        check(head.x == 120*density && head.y == 0, "tip follows finger");
        check(line.get(0).radius < .3f*head.radius, "tail taper");
        return head.radius/density;
    }

    public static void main(String[] args) {
        float slow = tip(25,1), fast = tip(4,1);
        check(slow > fast*1.5f, "faster strokes should be finer");
        check(Math.abs(slow-tip(25,3.5f)) < .01f, "consistent dp across densities");
        SwipeTrail trail = new SwipeTrail(1);
        for (int n=0; n<=500; n++) trail.add(n, 0, n*5L);
        List<Point> longLine = draw(trail, 2500);
        check(longLine.get(0).x == 432 && longLine.size() < 96, "bounded recent history");
        trail.release(2500);
        List<Point> fading = draw(trail, 2560);
        check(fading.get(0).x > 432 && fading.get(fading.size()-1).x == 500, "retract toward tip");
        check(draw(trail, 2620).isEmpty() && !trail.releasing(), "end animation");
        trail.add(0,0,0);
        trail.add(0,0,1);
        trail.add(65,0,0);
        trail.add(65,65,0);
        List<Point> corner = draw(trail,10);
        check(corner.stream().anyMatch(p -> p.x < 65 && p.y > 0), "round corner on duplicate timestamps");
        trail.clear();
        check(draw(trail,20).isEmpty(), "cancelled trail");
        System.out.println("Passed speed, density, taper, corner smoothing, bounded trail and fade checks");
    }
}
