package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import dev.steady.keys.core.Crossing.Sample;
import java.util.*;

/** Two views of one stroke. Time spent nearly still is evidence, not extra path length. */
public record Swipe(List<Point> points, List<Sample> samples) {
    public Swipe {
        points = List.copyOf(points);
        samples = List.copyOf(samples);
    }

    public static final class Builder {
        private final List<Point> path = new ArrayList<>();
        private final List<Sample> samples = new ArrayList<>();
        private boolean gliding;

        /** Returns whether the drawn path changed. Times are relative to touch-down. */
        public boolean add(Sample sample) {
            samples.add(sample);
            Point p = new Point(sample.x(), sample.y());
            if (!path.isEmpty() && path.get(path.size()-1).distance2(p) < .0004f) return false;
            path.add(p);
            gliding |= p.distance2(path.get(0)) >= .68f * .68f;
            return true;
        }

        public boolean gliding() { return gliding; }
        public boolean empty() { return path.isEmpty(); }
        public Swipe finish() { return new Swipe(path, samples); }
        public void clear() {
            samples.clear();
            path.clear();
            gliding = false;
        }
    }
}
