package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import dev.steady.keys.core.Crossing.Sample;
import java.util.*;

/** Time-dependent evidence for a single swipe. All distances use the fixed keyboard grid. */
final class GestureTiming {
    private static final int STEP_MS = 10;
    static final GestureTiming NONE = new GestureTiming(List.of(), 0, 0, 0);
    private record Pause(Point center, float progress, float weight) {}
    private final List<Pause> pauses;
    private final float dx, dy, release;

    private GestureTiming(List<Pause> pauses, float dx, float dy, float release) {
        this.pauses = pauses;
        this.dx = dx;
        this.dy = dy;
        this.release = release;
    }

    private static float unit(float x) { return Math.max(0, Math.min(1, x)); }
    private static float dist(Point a, Point b) { return (float)Math.sqrt(a.distance2(b)); }

    static GestureTiming measure(List<Sample> samples) {
        if (samples.size() < 4) return NONE;
        long start = samples.get(0).ms(), end = samples.get(samples.size()-1).ms();
        if (start < 0 || end-start < 110 || end-start > 15000) return NONE;
        long previous = start;
        for (Sample s : samples) {
            if (s.ms() < previous || !Float.isFinite(s.x()) || !Float.isFinite(s.y())) return NONE;
            previous = s.ms();
        }
        // Sample backward from lift on an even time grid. Batched, duplicated or
        // higher-frequency Android events shouldn't count as longer pauses.
        int last = (int)((end-start) / STEP_MS);
        Point[] p = new Point[last+1];
        float[] arc = new float[last+1];
        int j = 1;
        for (int i=0; i<=last; i++) {
            long time = end - (last-i)*STEP_MS;
            while (j+1 < samples.size() && samples.get(j).ms() <= time) j++;
            Sample a = samples.get(j-1), b = samples.get(j);
            float f = b.ms()==a.ms() ? 1 : (float)(time-a.ms()) / (b.ms()-a.ms());
            p[i] = new Point(a.x()+f*(b.x()-a.x()),a.y()+f*(b.y()-a.y()));
            if (i>0) arc[i] = arc[i-1] + dist(p[i],p[i-1]);
        }
        List<Pause> holds = new ArrayList<>();
        int begin = -1;
        for (int i=3; i<=last-2; i++) {
            // Check each side of a low-speed interval separately. A quick reversal
            // can end where it began without ever having slowed down.
            boolean slow = i+3 <= last && p[i].distance2(p[i-3]) < .045f && p[i].distance2(p[i+3]) < .045f;
            if (slow && begin < 0) begin = i;
            if (slow || begin < 0) continue;
            int middle = (begin+i-1)/2;
            float duration = (i-begin+5)*STEP_MS;
            int before = Math.max(0,begin-9), after = Math.min(last,i+8);
            begin = -1;
            if (arc[middle] < .75f || arc[last]-arc[middle] < .75f) continue;
            Point a = p[before], b = p[middle], c = p[after];
            float in = dist(a,b), out = dist(b,c);
            if (Math.min(in,out) < .36f) continue;
            float cosine = ((b.x()-a.x())*(c.x()-b.x())+(b.y()-a.y())*(c.y()-b.y())) / (in*out);
            // A stop on a straight stretch adds information. A corner has
            // already contributed evidence via the direction-aware path score.
            float weight = unit((duration-50)/75) * (.35f + .65f*unit(cosine));
            if (weight > .05f) holds.add(new Pause(b,arc[middle]/arc[last],weight));
        }
        // A short settling period at lift is common even after overshooting.
        // Compare 60 and 100 ms displacements to avoid missing this motion.
        Point lift = p[last], recent = p[last-6];
        float fast = dist(lift,recent), longLeg = dist(lift,p[last-10]);
        float confidence = unit((fast-.35f)/1.05f);
        if (longLeg > fast && longLeg > .85f) {
            recent = p[last-10];
            confidence = Math.max(confidence, .8f*unit((longLeg-.85f)/1.25f));
        }
        float speed = dist(lift,recent);
        if (confidence == 0 && holds.isEmpty()) return NONE;
        return new GestureTiming(holds,(lift.x()-recent.x())/Math.max(.01f,speed),
                (lift.y()-recent.y())/Math.max(.01f,speed), confidence);
    }

    /** Reduce error only along the direction of a fast release. Errors across
     * the motion and settled endpoints keep their usual weight. */
    private float releaseOffset(float errorX, float errorY) {
        float parallel = errorX*dx + errorY*dy;
        return release * Math.max(-.85f, Math.min(1.15f, parallel*.65f));
    }

    // On a nearly straight glide multiple collinear spellings can all fit the
    // same curve exactly. A deliberate pause helps identify a visit without
    // specifying how many other letters were intended along the line.
    float straightPause(float chord, float length) {
        float strongest = 0;
        for (Pause hold : pauses) strongest = Math.max(strongest,hold.weight);
        return strongest * unit((chord/length-.88f)/.10f);
    }

    float liftError(float x, float y, float sx, float sy) {
        float plain = squared(x/sx) + squared(y/sy);
        float shift = releaseOffset(x,y);
        // Account for different horizontal/vertical spreads. The alternative
        // release hypothesis must never make a settled fit worse.
        return Math.min(plain, squared((x-shift*dx)/sx) + squared((y-shift*dy)/sy));
    }

    private static float squared(float x) { return x*x; }

    /** A pause should be near a letter at the corresponding point in the word.
     * Saturation allows accidental hesitations and caps the total contribution. */
    float cost(Point[] vertices, int n) {
        if (pauses.isEmpty()) return 0;
        float total = 0;
        for (int i=1; i<n; i++) total += dist(vertices[i-1],vertices[i]);
        if (total < .01f) return 0;
        float cost = 0;
        for (Pause hold : pauses) {
            float nearest = 1, progress = 0;
            for (int i=0; i<n; i++) {
                if (i > 0) progress += dist(vertices[i-1],vertices[i])/total;
                float delta = Math.max(0, Math.abs(progress-hold.progress)-.13f);
                nearest = Math.min(nearest, vertices[i].distance2(hold.center) + 5*delta*delta);
            }
            cost += .14f * hold.weight * nearest;
        }
        return Math.min(.16f,cost);
    }
}
