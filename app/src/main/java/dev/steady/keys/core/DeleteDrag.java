package dev.steady.keys.core;

/** Distance left of touch-down picks a number of words. No acceleration, so sliding back is predictable. */
public final class DeleteDrag {
    /**
     * dp for the first word, for each further one, and back past a step to give it up. The first is most
     * of a key's width, more than a tap slips. A dozen words still fit between backspace and the left edge.
     */
    static final float FIRST = 34, PITCH = 28, SLACK = 10;
    private final float density;
    private float origin;
    private int count;

    public DeleteDrag(float density) { this.density = density; }

    public void start(float x) { origin = x; count = 0; }

    private static float step(int words) { return FIRST + (words-1) * PITCH; }

    public int move(float x) {
        float left = (origin - x) / density;
        while (left >= step(count+1)) count++;
        // Give up a word only once the finger is clearly back past its step.
        while (count > 0 && left < step(count) - SLACK) count--;
        return count;
    }
}
