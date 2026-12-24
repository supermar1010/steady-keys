package dev.steady.keys.core;

import java.util.function.Consumer;

/** Finger velocity changes the number of arrow steps per dp, never momentum after lift. */
public final class CursorDrag {
    public enum Direction { LEFT, RIGHT, UP, DOWN }
    private final float density;
    private final Axis horizontal = new Axis(11, 4.5f), vertical = new Axis(29, 2.25f);
    private float x, y;
    private long last;

    public CursorDrag(float density) { this.density = density; }

    public void start(float x, float y, long time) {
        this.x = x;
        this.y = y;
        last = time;
        horizontal.reset();
        vertical.reset();
    }

    private static final class Axis {
        final float pitch, maxGain;
        float speed, residual, run;

        Axis(float pitch, float maxGain) { this.pitch = pitch; this.maxGain = maxGain; }
        void reset() { speed = residual = run = 0; }

        int advance(float delta, long ms) {
            if (ms > 85 || run * delta < 0) reset();
            float alpha = 1 - (float)Math.exp(-ms / 26.0);
            speed += alpha * (Math.abs(delta) / ms - speed);
            // Leave short adjustments at the original pitch. Ramp up smoothly
            // past two characters and drop the extra gain immediately on reversal.
            float slow = Math.max(0, Math.min(1, (speed - .16f) / .58f));
            float gain = (maxGain - 1) * slow * slow * (3 - 2 * slow);
            float before = Math.abs(run);
            run += delta;
            float extra = accelerated(Math.abs(run)) - accelerated(before);
            residual += (delta + Math.copySign(extra * gain, delta)) / pitch;
            int steps = (int)residual;
            residual -= steps;
            return steps;
        }

        // Integral of a linear ramp from 24 to 56 dp. Works for sparse samples too.
        private static float accelerated(float distance) {
            float u = Math.max(0, distance - 24);
            return u < 32 ? u * u / 64 : u - 16;
        }
    }

    public void move(float x, float y, long time, Consumer<Direction> step) {
        moveBy(x, y, time, (direction, count) -> {
            for (int i=0; i<count; i++) step.accept(direction);
        });
    }

    public interface Movement { void move(Direction direction, int count); }

    public void moveBy(float x, float y, long time, Movement step) {
        if (time < last) return;
        long ms = Math.max(1, time - last);
        int dx = horizontal.advance((x - this.x) / density, ms);
        int dy = vertical.advance((y - this.y) / density, ms);
        this.x = x;
        this.y = y;
        last = time;
        if (dx == 0 && dy == 0) return;
        if (Math.abs(dx) >= Math.abs(dy)) {
            vertical.reset();
            step.move(dx < 0 ? Direction.LEFT : Direction.RIGHT, Math.abs(dx));
        } else {
            horizontal.reset();
            step.move(dy < 0 ? Direction.UP : Direction.DOWN, Math.abs(dy));
        }
    }
}
