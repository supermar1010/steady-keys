package dev.steady.keys.core;

/** Short visual history in screen pixels. Never used to recognize or record a swipe. */
public final class SwipeTrail {
    @FunctionalInterface public interface Sink {
        void point(float x, float y, float radius);
    }

    private static final int LIMIT = 96;
    private static final int TAIL_MS = 340, LIFT_MS = 115;
    private final float[] xs = new float[LIMIT], ys = new float[LIMIT], radii = new float[LIMIT];
    private final long[] times = new long[LIMIT];
    private final float density;
    private int count, next;
    private long lift = -1;
    private float speed, distance;

    public SwipeTrail(float density) { this.density = density; }

    public void clear() {
        count = next = 0;
        speed = distance = 0;
        lift = -1;
    }

    public void add(float x, float y, long time) {
        if (count > 0) {
            int prev = (next + LIMIT - 1) % LIMIT;
            float dp = (float)Math.hypot(x - xs[prev], y - ys[prev]) / density;
            if (dp < .45f) return;
            long dt = Math.max(1, time - times[prev]);
            time = Math.max(time, times[prev]);
            // Smooth speed over time, not a fixed number of touch events.
            float blend = 1 - (float)Math.exp(-dt / 23.0);
            speed += blend * (Math.min(4f, dp / dt) - speed);
            distance += dp;
        }
        xs[next] = x;
        ys[next] = y;
        times[next] = time;
        float nib = 1.85f + 2.75f / (1 + 1.6f * speed * speed);
        radii[next] = density * nib * Math.min(1, .12f + distance / 42f);
        next = (next + 1) % LIMIT;
        count = Math.min(LIMIT, count + 1);
    }

    public void release(long now) { lift = now; }
    public boolean releasing() { return lift >= 0; }

    /** Emit a tapered centerline, then let the tail catch up to the tip after lift. */
    public float render(long now, Sink sink) {
        if (count < 2) { clear(); return 0; }
        float progress = releasing() ? Math.max(0, now - lift) / (float)LIFT_MS : 0;
        if (progress >= 1) { clear(); return 0; }
        int head = (next + LIMIT - 1) % LIMIT;
        int first = (next + LIMIT - count) % LIMIT;
        long span = Math.min(TAIL_MS, times[head] - times[first]);
        float cutoff = span * (1 - progress * progress);
        float scale = 1 - .55f * progress;
        float px = 0, py = 0, pr = 0;
        boolean started = false;
        for (int n = 0; n < count; n++) {
            int i = (first + n) % LIMIT;
            long age = times[head] - times[i];
            if (age > cutoff) continue;
            float u = age / Math.max(1, cutoff);
            float r = radii[i] * (1 - .9f*u*u) * scale;
            float x = xs[i], y = ys[i];
            if (!started) {
                if (n > 0 && age < cutoff) {
                    // Interpolate the tail rather than popping whole segments off at lift.
                    int prev = (i + LIMIT - 1) % LIMIT;
                    float t = (cutoff-age) / (times[i]-times[prev]);
                    sink.point(x + t*(xs[prev]-x), y + t*(ys[prev]-y), .15f*density*scale);
                }
                sink.point(x, y, r);
                started = true;
            } else if (i == head) {
                sink.point(x, y, r);
            } else {
                // Round the bend with a short quadratic. Limit its reach on sparse input.
                int b = (i + 1) % LIMIT;
                float ax = px-x, ay = py-y, bx = xs[b]-x, by = ys[b]-y;
                float lenA = (float)Math.hypot(ax, ay), lenB = (float)Math.hypot(bx, by);
                float bend = Math.min(12*density, .5f*Math.min(lenA, lenB));
                float a = bend/lenA, bWeight = bend/lenB;
                float dx = ax*a + bx*bWeight, dy = ay*a + by*bWeight;
                if (dx*dx + dy*dy < density*density) {
                    sink.point(x + .25f*dx, y + .25f*dy, r);
                } else {
                    float v = (times[head] - times[b]) / Math.max(1, cutoff);
                    float nextR = radii[b] * (1 - .9f*v*v) * scale;
                    for (int j = 0; j <= 4; j++) {
                        float t = j * .25f;
                        float l = (1-t)*(1-t)*a, h = t*t*bWeight;
                        sink.point(x + l*ax + h*bx, y + l*ay + h*by, r + l*(pr-r) + h*(nextR-r));
                    }
                }
            }
            px = x;
            py = y;
            pr = r;
        }
        return 1 - progress * progress;
    }
}
