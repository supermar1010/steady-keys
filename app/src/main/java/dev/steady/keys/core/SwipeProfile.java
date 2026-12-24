package dev.steady.keys.core;

import java.util.*;
import dev.steady.keys.core.Board.Point;
import dev.steady.keys.core.Crossing.*;

/**
 * A model of observed finger positions given intended key centers. This never
 * transforms a touch or mutates the board. Four small fits, no word counts.
 */
public final class SwipeProfile {
    public static final int MIN_TRACES = 20;
    public static final SwipeProfile GENERIC = new SwipeProfile(0, new Axis[]{
            new Axis(1, 0, .44f), new Axis(1, 0, .36f),
            new Axis(1, 0, .58f), new Axis(1, 0, .42f)});

    public final int count;
    private final Axis[] axes;
    private final Point[][] expected = new Point[3][26];

    private record Axis(float slope, float offset, float sigma) {
        float mean(float key) { return slope * key + offset; }
    }

    private SwipeProfile(int count, Axis[] axes) {
        this.count = count;
        this.axes = axes;
        for (int i = 0; i < 26; i++) {
            Point c = Board.center((char)('a' + i));
            expected[0][i] = new Point(axes[0].mean(c.x()), axes[1].mean(c.y()));
            expected[2][i] = new Point(axes[2].mean(c.x()), axes[3].mean(c.y()));
            // There are no labels for mid-stroke contacts. Shrink toward the true centers.
            Point a = expected[0][i], b = expected[2][i];
            expected[1][i] = new Point((2*c.x()+a.x()+b.x())/4, (2*c.y()+a.y()+b.y())/4);
        }
    }

    Point predicted(char c, int position) { return expected[position][c - 'a']; }
    float spread(int axis) { return axes[axis].sigma; }

    public static SwipeProfile fit(Crossing game) { return fit(game, -1); }

    // Exclusion is by entire sentence, including repeated words and skips.
    static SwipeProfile fit(Crossing game, int excludedLine) {
        List<Observation> observations = new ArrayList<>();
        for (int i = 0; i < game.position(); i++) {
            Prompt prompt = Crossing.PROMPTS.get(i);
            Trace trace = game.at(i);
            if (prompt.line() != excludedLine && trace != null && trace.excursion() >= .68f)
                observations.add(Observation.from(prompt.word(), trace));
        }
        return fit(observations);
    }

    public record Observation(String word, float x0, float y0, float x1, float y1) {
        public static Observation from(String word, Trace trace) {
            List<Sample> points = trace.samples();
            Sample a = points.get(0), b = points.get(points.size()-1);
            return new Observation(word, a.x(), a.y(), b.x(), b.y());
        }
    }

    public static SwipeProfile fit(List<Observation> observations) {
        int n = observations.size();
        float[][] keys = new float[4][n], observed = new float[4][n];
        for (int i = 0; i < n; i++) {
            Observation o = observations.get(i);
            Point first = Board.center(o.word.charAt(0)), last = Board.center(o.word.charAt(o.word.length()-1));
            keys[0][i] = first.x();
            keys[1][i] = first.y();
            keys[2][i] = last.x();
            keys[3][i] = last.y();
            observed[0][i] = o.x0;
            observed[1][i] = o.y0;
            observed[2][i] = o.x1;
            observed[3][i] = o.y1;
        }
        if (n < MIN_TRACES) return GENERIC;
        Axis[] result = new Axis[4];
        for (int j = 0; j < 4; j++) result[j] = estimate(keys[j], observed[j], n, j);
        return new SwipeProfile(n, result);
    }

    private static Axis estimate(float[] x, float[] y, int n, int j) {
        float center = j % 2 == 0 ? 5 : 1.5f;
        float prior = GENERIC.spread(j);
        double slope = 1, shift = 0;
        // Three Huber-weighted fits with a weak identity prior. A few wildly
        // missed words should not drag the entire expected trajectory sideways.
        for (int pass = 0; pass < 3; pass++) {
            double w = 8, sx = 0, sy = 0, xx = (j % 2 == 0 ? 48 : 6), xy = xx;
            for (int i = 0; i < n; i++) {
                double u = x[i] - center, v = y[i] - center;
                double residual = Math.abs(v - (slope*u + shift));
                double weight = Math.min(1, 1.6 * prior / Math.max(residual, 1e-6));
                w += weight;
                sx += weight*u;
                sy += weight*v;
                xx += weight*u*u;
                xy += weight*u*v;
            }
            slope = Math.max(.65, Math.min(1.15, (xy-sx*sy/w)/(xx-sx*sx/w)));
            shift = Math.max(-.5, Math.min(.5, (sy-slope*sx)/w));
        }
        float bias = (float) (center*(1-slope) + shift);
        float[] errors = new float[n];
        for (int i = 0; i < n; i++) errors[i] = Math.abs(y[i] - ((float)slope*x[i]+bias));
        Arrays.sort(errors);
        float sigma = (1.4826f * errors[n/2] * n + 12 * prior) / (n + 12);
        return new Axis((float)slope, bias, Math.max(.23f, Math.min(.95f, sigma)));
    }
}
