package dev.steady.keys.core;

/** Distance left of touch-down picks a number of words. No acceleration, so sliding back is predictable. */
public final class DeleteDrag {
    /** dp per word. The first step is well past the wobble of a tap. */
    static final float PITCH = 20, SLACK = 7;
    private final float density;
    private float origin;
    private int count;

    public DeleteDrag(float density) { this.density = density; }

    public void start(float x) { origin = x; count = 0; }

    public int move(float x) {
        float left = (origin - x) / density;
        count = Math.max(count, (int)(left / PITCH));
        // Give up a word only once the finger is clearly back past its step.
        while (count > 0 && left < count * PITCH - SLACK) count--;
        return count;
    }
}
