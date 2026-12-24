package dev.steady.keys.core;

import java.util.*;

/** Fixed prompts give every attempt an intended label independent of recognition. */
public final class Crossing {
    public static final String[] LEGS = {"The harbor", "Open water", "The beacon", "First light"};
    public static final String[] LINES = {
        "We met beside the quiet ferry jetty.",
        "Our friends were waiting on the pier.",
        "Tonight we'll meet them across the bay.",
        "Everyone aboard can feel the wind pick up.",
        "Cold rain fell before the sky went dark.",
        "An unexpected current pushes us sideways.",
        "Watch the waves break against the rocks.",
        "The lighthouse sweeps its beam across the water.",
        "We think it's safe to cross the channel.",
        "Beyond the cliffs we're finally out of danger.",
        "Every window reflects the hazy purple sunrise.",
        "The sleepy fishing village wakes up too."
    };
    public record Prompt(int line, int start, int end, String text) {
        public String word() { return text().substring(start, end).toLowerCase(Locale.ROOT); }
        public String before() { return text().substring(0, start); }
        public int leg() { return line / 3; }
    }
    public static final List<Prompt> PROMPTS = prompts(List.of(LINES));
    public static List<Prompt> prompts(List<String> lines) {
        ArrayList<Prompt> prompts = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            int start = 0;
            for (String word : lines.get(i).replace(".", "").replace("?", "").split(" ")) {
                prompts.add(new Prompt(i, start, start + word.length(), lines.get(i)));
                start += word.length() + 1;
            }
        }
        return List.copyOf(prompts);
    }

    /** Coordinates in the same ten-column, four-row space as Board. Times relative to touch-down. */
    public record Sample(float x, float y, long ms) {}
    public record Trace(float columnPx, float rowPx, List<Sample> samples) {
        public Trace {
            samples = List.copyOf(samples);
        }
        public float excursion() {
            Sample start = samples.get(0);
            float max = 0;
            for (Sample p : samples) max = Math.max(max, (float) Math.hypot(p.x - start.x, p.y - start.y));
            return max;
        }
    }

    // A null entry means an explicit skip. Undo removes the entry, including its trace.
    private final List<Trace> attempts = new ArrayList<>();
    public int position() { return attempts.size(); }
    public int collected() { return (int) attempts.stream().filter(Objects::nonNull).count(); }
    public boolean complete() { return position() == PROMPTS.size(); }
    public Prompt current() { return PROMPTS.get(position()); }
    public Trace at(int index) { return attempts.get(index); }

    public boolean advance(Trace trace) {
        if (complete()) return false;
        // Keep strokes much shorter than the regular keyboard's swipe threshold.
        if (trace != null && (trace.samples.size() < 2 || trace.excursion() < .18f)) return false;
        attempts.add(trace);
        return true;
    }

    public void undo() {
        if (!attempts.isEmpty()) attempts.remove(position() - 1);
    }
}
