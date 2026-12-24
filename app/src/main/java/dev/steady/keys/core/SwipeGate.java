package dev.steady.keys.core;

/**
 * Tells a swipe from a tap that slipped. Neighboring keys are about 41 dp apart, so distance alone cannot.
 * A stroke well past the next key is a swipe. A shorter one has to lift from another letter
 * and take the time of a deliberate movement. Everything else is a tap where it began.
 */
public final class SwipeGate {
    /** dp from touch-down before a stroke can be a swipe, and dp of path that settle it. */
    static final float START = 30, CLEAR = 56;
    /** A slip leaves the first few dp only just before the lift. */
    static final float STILL = 8;
    static final long TRAVEL_MS = 70;
    private final float density;
    private float x, y, lastX, lastY, path;
    private long left, last;
    private boolean started;

    public SwipeGate(float density) { this.density = density; }

    public void start(float x, float y, long time) {
        this.x = lastX = x;
        this.y = lastY = y;
        last = time;
        left = -1;
        path = 0;
        started = false;
    }

    public void move(float x, float y, long time) {
        float reach = (float)Math.hypot(x-this.x, y-this.y) / density;
        path += (float)Math.hypot(x-lastX, y-lastY) / density;
        lastX = x;
        lastY = y;
        last = time;
        if (left < 0 && reach >= STILL) left = time;
        started |= reach >= START;
    }

    /** Far enough to draw a trail. The lift can still make it a tap. */
    public boolean started() { return started; }
    /** Certainly a swipe, whatever follows. */
    public boolean clear() { return started && path >= CLEAR; }
    /** The verdict at lift, given whether the finger is over another letter by then. */
    public boolean swipe(boolean elsewhere) {
        return clear() || started && elsewhere && last-left >= TRAVEL_MS;
    }
}
