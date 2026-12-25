package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.function.BooleanSupplier;

/** Stateful, confined to a single background worker. Smaller costs are better. */
public final class Decoder {
    public record Choice(String word, float pathCost, float languageBonus) {
        public float cost() { return pathCost - languageBonus; }
    }

    /** The numbers of the word in the English and German lists, or -1. */
    private record Template(String word, String letters, float length, int en, int de) {}
    /** Opens a bundled file by name. */
    public interface Assets { InputStream open(String name) throws IOException; }
    private record Proposal(Template template, float cost) {}
    private static final Comparator<Proposal> LOWEST =
            Comparator.comparingDouble(Proposal::cost).thenComparing(p -> p.template.word);
    private static final Pattern WORD = Pattern.compile("[" + Spelling.LOWER + "]+(?:'[" + Spelling.LOWER + "]+)*");
    private static final double LANGUAGE_SCALE = .116;
    private static final int N = 24, BAND = 4;
    // Even the most probable word can't make up a larger deficit in gesture fit.
    public static final float MAX_BONUS = .22f;
    static final int SHORTLIST = 128;
    private static final int PATH_BEAM = 192, LANGUAGE_BEAM = 96; // Per language
    private SwipeProfile profile = SwipeProfile.GENERIC;

    public void setProfile(SwipeProfile profile) { this.profile = Objects.requireNonNull(profile); }

    private final List<List<Template>> buckets = new ArrayList<>();
    private final Languages languages;
    private int size, beams = 1;
    private final TapSuggestions taps;
    private final List<Template> custom = new ArrayList<>();
    private Set<String> personal = Set.of();

    /** English alone, for the games. */
    public Decoder(InputStream weights, InputStream dictionary) throws IOException {
        this(new Languages(weights, dictionary));
    }

    /** Every language together. */
    public Decoder(Assets assets) throws IOException { this(new Languages(assets)); }

    private Decoder(Languages languages) {
        this.languages = languages;
        taps = new TapSuggestions(languages);
        for (int i = 0; i < 26 * 26; i++) buckets.add(new ArrayList<>());
        Language en = languages.english, de = languages.german;
        for (int i = 0; i < en.size(); i++) add(en.text(i), i, de == null ? -1 : Languages.exact(de, en.text(i)));
        if (de == null) return;
        beams = 2;
        for (int i = 0; i < de.size(); i++) if (Languages.exact(en, de.text(i)) < 0) add(de.text(i), -1, i);
    }

    /** How likely the next word is to be German. The only method that is safe on any thread. */
    public float germanShare(String before) { return languages.share(before); }

    public static boolean validWord(String word) {
        if (word.length() > 30 || !WORD.matcher(word.toLowerCase(Locale.ROOT)).matches()) return false;
        String letters = Spelling.path(word);
        return letters.length() >= 2 && letters.length() <= 24
                && letters.chars().anyMatch(c -> c != letters.charAt(0));
    }

    /** Explicitly saved spellings only. Do not derive entries from an editor's text. */
    public void setPersonalWords(Set<String> words) {
        if (personal.equals(words)) return;
        for (Template t : custom) {
            bucket(t.letters).remove(t);
            size--;
        }
        custom.clear();
        personal = Set.copyOf(words);
        languages.personal(personal);
        for (String word : personal) {
            if (!validWord(word)) continue;
            List<Template> group = bucket(Spelling.path(word));
            if (group.stream().noneMatch(t -> t.word.equals(word))) {
                add(word, -1, -1);
                custom.add(group.get(group.size() - 1));
            }
        }
    }

    private List<Template> bucket(String letters) {
        int first = letters.charAt(0) - 'a', last = letters.charAt(letters.length() - 1) - 'a';
        return buckets.get(first * 26 + last);
    }

    private void add(String word, int en, int de) {
        String letters = Spelling.path(word);
        if (letters.length() < 2 || letters.length() > 24) return;
        float length = 0;
        for (int i = 1; i < letters.length(); i++)
            length += distance(Board.center(letters.charAt(i - 1)), Board.center(letters.charAt(i)));
        if (length == 0) return;
        bucket(letters).add(new Template(word, letters.equals(word) ? word : letters, length, en, de));
        size++;
    }

    public int size() { return size; }
    public void clearContext() { languages.reset(); }
    public void prepare(String context) { languages.at(context); }

    private static float distance(Point a, Point b) { return (float) Math.sqrt(a.distance2(b)); }

    // Draw evenly spaced samples along a polyline, independent of finger speed.
    private static void sample(Point[] points, int count, float length, float[] out) {
        int k = 0;
        float traveled = 0;
        for (int i = 1; i < count && k < N; i++) {
            Point a = points[i - 1], b = points[i];
            float span = distance(a, b);
            if (span == 0) continue; // adjacent repeat, e.g. the two o's in book
            while (k < N && k * length / (N - 1) <= traveled + span) {
                float f = (k * length / (N - 1) - traveled) / span;
                out[2 * k] = a.x() + f * (b.x() - a.x());
                out[2 * k + 1] = a.y() + f * (b.y() - a.y());
                k++;
            }
            traveled += span;
        }
        for (; k < N; k++) {
            out[k * 2] = points[count - 1].x();
            out[k * 2 + 1] = points[count - 1].y();
        }
    }

    private static void headings(float[] curve, float[] out) {
        for (int i = 0; i < 2*N; i+=2) {
            int a = Math.max(0, i-2), b = Math.min(2*N-2, i+2);
            float dx = curve[b] - curve[a], dy = curve[b+1] - curve[a+1];
            // Smoothly discount the direction of short or nearly stationary segments.
            float norm = (float)Math.sqrt(dx*dx + dy*dy + .045f);
            out[i] = dx/norm;
            out[i+1] = dy/norm;
        }
    }

    // Banded dynamic time warping. Absolute coordinates preserve key locations.
    private static float alignment(float[] trace, float[] ideal, float[] direction, float[] target,
                                   float[] prev, float[] row) {
        headings(ideal, target);
        Arrays.fill(prev, Float.POSITIVE_INFINITY);
        prev[0] = 0;
        for (int i = 1; i <= N; i++) {
            int lo = Math.max(1, i - BAND), hi = Math.min(N, i + BAND);
            row[lo - 1] = Float.POSITIVE_INFINITY;
            if (hi < N) row[hi + 1] = Float.POSITIVE_INFINITY;
            for (int j = lo; j <= hi; j++) {
                float dx = trace[2 * i - 2] - ideal[2 * j - 2], dy = trace[2 * i - 1] - ideal[2 * j - 1];
                float best = Math.min(prev[j - 1], .035f + Math.min(prev[j], row[j - 1]));
                float error = dx * dx + 1.6f * dy * dy;
                float angle = square(direction[2*i-2]-target[2*j-2]) + square(direction[2*i-1]-target[2*j-1]);
                row[j] = best + error / (1 + .30f * error) + .12f*angle;
            }
            float[] tmp = prev;
            prev = row;
            row = tmp;
        }
        return prev[N] / N;
    }

    private static final Comparator<Choice> ORDER =
            Comparator.comparingDouble(Choice::cost).thenComparing(Choice::word);

    public List<Choice> decode(List<Point> stroke, String context, boolean useLanguage) {
        return visible(rankCandidates(stroke, context, useLanguage));
    }

    public List<Choice> decode(Swipe stroke, String context, boolean useLanguage) {
        return visible(rankCandidates(stroke, context, useLanguage));
    }

    /** Rank complete words only. Special tokens and subword fragments have no display slot. */
    public String[] nextWords(String left) { return nextWords(left, () -> false); }

    public String[] nextWords(String left, BooleanSupplier cancelled) {
        languages.at(left);
        return languages.next(3, cancelled);
    }

    public List<String> suggestTaps(String typed, String left) {
        return rankTaps(typed, left).choices();
    }

    /**
     * Level 4 means suggestion only, even at the highest slider position. The replacement is what
     * Space would apply. It can differ from the first choice, which may be a completion.
     */
    public record TapResult(List<String> choices, int minimumLevel, String replacement,
                           CorrectionFeedback.Kind kind, float margin) {
        TapResult(List<String> choices, int minimumLevel) { this(choices,minimumLevel,null); }
        TapResult(List<String> choices, int minimumLevel, String replacement) {
            this(choices,minimumLevel,replacement,null,0);
        }
        public String correction(int level) { return correction(level,CorrectionFeedback.NEUTRAL); }
        /** The same decision, with the extra margin that this kind of change has earned by being undone. */
        public String correction(int level, CorrectionFeedback feedback) {
            if (level <= 0 || level > 3 || level < minimumLevel) return null;
            return margin >= feedback.required(kind) ? replacement : null;
        }
    }

    /** Whether this could be worth adding to the personal words. */
    public boolean unknown(String word) { return validWord(word.replace('’','\'')) && taps.unknown(word); }

    public void setTapProfile(TapProfile profile) { taps.profile=Objects.requireNonNull(profile); }

    public TapResult rankTaps(String typed, String left) {
        return rankTaps(typed,left,null);
    }
    public TapResult rankTaps(String typed, String left, Point[] points) {
        return rankTaps(typed,left,points,false);
    }
    /** A trailing M can only stand for a period when a space follows it. */
    public TapResult rankTaps(String typed, String left, Point[] points, boolean space) {
        if (points!=null && points.length!=typed.length()) points=null;
        // Skip a second context pass unless these taps can actually form a word.
        if (typed.indexOf(' ')>=0) return taps.joins(typed,left,points);
        languages.at(left);
        return taps.suggest(typed, left, points, space);
    }

    /** Only explicit revisits may look ahead. Ordinary decoding and game scores stay causal. */
    public List<Choice> revisit(Swipe stroke, String left, String right, BooleanSupplier cancelled) {
        List<Choice> ranked = rankCandidates(stroke, left, true);
        if (ranked.size() < 2 || cancelled.getAsBoolean()) return visible(ranked);
        List<Choice> close = new ArrayList<>();
        for (Choice choice : ranked) {
            if (close.size() == 5 || choice.cost() > ranked.get(0).cost() + .40f) break;
            close.add(choice);
        }
        if (close.size() < 2) return visible(ranked);
        // Include the candidate's own probability. P(following | candidate) alone
        // can favor a fluent phrase that makes no sense after the left prefix.
        List<String> words = new ArrayList<>();
        for (Choice c : close) words.add(c.word);
        float[] scores = languages.between(left, words, right, cancelled);
        if (cancelled.getAsBoolean()) return List.of();
        if (scores.length == 0) return visible(ranked);
        float best = Float.NEGATIVE_INFINITY;
        for (float score : scores) best = Math.max(best, score);
        for (int i = 0; i < close.size(); i++) {
            Choice c = close.get(i);
            // A fluent continuation can break a tie without overruling a very different path.
            float penalty = Math.min(.16f, .018f * (best - scores[i]));
            close.set(i, new Choice(c.word, c.pathCost, c.languageBonus - penalty));
        }
        close.sort(ORDER);
        return visible(close);
    }

    private static float square(float x) { return x * x; }

    // Negative log of a heavy-tailed location kernel. A large miss is costly,
    // but no fixed circle around the first or last letter vetoes a word.
    private float endpoint(Point p, char letter, int side, GestureTiming timing) {
        Point mu = profile.predicted(letter, side);
        float dx = p.x()-mu.x(), dy = p.y()-mu.y();
        float z2 = side == 2 ? timing.liftError(dx, dy, profile.spread(2), profile.spread(3))
                : square(dx/profile.spread(0)) + square(dy/profile.spread(1));
        return (side == 0 ? .086f : .072f) * (float)Math.log1p(z2 / 2);
    }

    private static void offer(PriorityQueue<Proposal> q, int capacity, Template t, float cost) {
        if (q.size() == capacity && cost > q.peek().cost) return;
        q.offer(new Proposal(t, cost));
        if (q.size() > capacity) q.poll();
    }

    // Two independent routes into exact alignment: plausible geometry alone,
    // and a language-assisted beam that can rescue a word with a poor lift.
    private Collection<Template> retrieve(float[] trace, float length, float[] starts, float[] ends,
                                          boolean language) {
        int pathBeam = PATH_BEAM * beams, languageBeam = LANGUAGE_BEAM * beams;
        PriorityQueue<Proposal> paths = new PriorityQueue<>(pathBeam, LOWEST.reversed());
        PriorityQueue<Proposal> joint = new PriorityQueue<>(languageBeam, LOWEST.reversed());
        float[] near = new float[26];
        for (int i = 0; i < 26; i++) {
            Point key = profile.predicted((char)('a'+i), 1);
            float min = Float.POSITIVE_INFINITY;
            for (int j = 0; j < N; j++) {
                float d = square(trace[2*j]-key.x()) + 1.6f*square(trace[2*j+1]-key.y());
                min = Math.min(min, d);
            }
            near[i] = min / (1 + min * .25f);
        }
        for (int f = 0; f < 26; f++) {
            for (int l = 0; l < 26; l++) {
                float edge = starts[f] + ends[l];
                if (edge > .56f) continue;
                for (Template t : buckets.get(f*26+l)) {
                    int n = t.letters.length();
                    float delta = (t.length-length)/(length+t.length+1);
                    float cost = edge + 1.25f * square(delta);
                    if (paths.size() == pathBeam && cost > paths.peek().cost + MAX_BONUS) continue;
                    // Discount one missed interior letter. Order is checked in the second pass.
                    float sum = 0, worst = 0;
                    for (int k = 1; k < n-1; k++) {
                        float d = near[t.letters.charAt(k)-'a'];
                        sum += d;
                        worst = Math.max(worst, d);
                    }
                    cost += .39f * (sum - .6f*worst) / Math.max(1,n-2);
                    offer(paths, pathBeam, t, cost);
                    if (language && (modeled(t) || personal.contains(t.word))
                            && (joint.size() < languageBeam || cost <= joint.peek().cost + MAX_BONUS))
                        offer(joint, languageBeam, t, cost - bonus(t));
                }
            }
        }
        Set<Template> result = new LinkedHashSet<>();
        for (Proposal p : paths) result.add(p.template);
        for (Proposal p : joint) result.add(p.template);
        return result;
    }

    private boolean modeled(Template t) {
        return t.en >= 0 && languages.english.token(t.en) >= 0
                || t.de >= 0 && (languages.german.token(t.de) >= 0 || languages.german.common(t.de) > -11);
    }

    private float bonus(Template t) {
        float evidence = languages.evidence(t.en, t.de);
        // Smooth saturation preserves differences among highly likely words.
        float preference = personal.contains(t.word) ? .095f : 0;
        return Math.min(MAX_BONUS, preference + MAX_BONUS *
                (float)Math.tanh(Math.max(0, evidence+1) * LANGUAGE_SCALE));
    }

    // Scratch space reused for all candidate paths in a stroke.
    private final class Alignment {
        final float[] trace = new float[N*2], ideal = new float[N*2];
        final float[] direction = new float[N*2], target = new float[N*2];
        final float[] prev = new float[N+1], row = new float[N+1];
        final Point[] vertices = new Point[24];
        final Point[] rounded = new Point[48];
        final float length;
        final GestureTiming timing;

        Alignment(Point[] path, int count, float length, GestureTiming timing) {
            this.timing = timing;
            this.length = length;
            sample(path, count, length, trace);
            headings(trace, direction);
        }

        float fit(Point[] points, int n) {
            float span = 0;
            for (int j = 1; j < n; j++) span += distance(points[j-1],points[j]);
            if (span < .01f) return Float.POSITIVE_INFINITY;
            sample(points,n,span,ideal);
            float delta = (length-span)/(length+span+1);
            return .53f * alignment(trace,ideal,direction,target,prev,row) + .85f*delta*delta;
        }

        private Point toward(Point from, Point to) {
            float f = Math.min(.36f, .55f / Math.max(.01f, distance(from,to)));
            return new Point(from.x()+f*(to.x()-from.x()), from.y()+f*(to.y()-from.y()));
        }

        float score(String letters, float edge, boolean edits) {
            int n = 0;
            for (int j = 0; j < letters.length(); j++) {
                char c = letters.charAt(j);
                if (j > 0 && letters.charAt(j-1)==c) continue;
                vertices[n] = profile.predicted(c, n == 0 ? 0 : 1);
                n++;
            }
            vertices[n-1] = profile.predicted(letters.charAt(letters.length()-1), 2);
            float best = fit(vertices,n);
            if (n > 2) {
                int m = 0;
                rounded[m++] = vertices[0];
                for (int k = 1; k < n-1; k++) {
                    rounded[m++] = toward(vertices[k],vertices[k-1]);
                    rounded[m++] = toward(vertices[k],vertices[k+1]);
                }
                rounded[m++] = vertices[n-1];
                best = Math.min(best, .007f + fit(rounded,m));
            }
            // Allow a short or long final movement along the incoming segment.
            // Shrink the projected miss toward zero and charge for the extra freedom.
            Point end = vertices[n-1], from = vertices[n-2];
            float dx = end.x()-from.x(), dy = end.y()-from.y();
            float span = distance(from, end);
            if (span > .25f) {
                float amount = ((trace[2*N-2]-end.x())*dx + (trace[2*N-1]-end.y())*dy) / span;
                amount = Math.max(Math.max(-.75f*span, -1.5f), Math.min(1.5f, .82f*amount));
                if (Math.abs(amount) > .3f) {
                    vertices[n-1] = new Point(end.x()+dx*amount/span, end.y()+dy*amount/span);
                    best = Math.min(best, .012f + .022f*amount*amount + fit(vertices,n));
                    vertices[n-1] = end;
                }
            }
            if (edits && best > .125f) {
                // Viterbi approximation over one latent interior deletion or transposition.
                // Penalize the extra freedom so a literal match remains preferable.
                for (int k = 1; k < n-1; k++) {
                    System.arraycopy(vertices,0,rounded,0,n);
                    if (k+2 < n) {
                        rounded[k] = vertices[k+1];
                        rounded[k+1] = vertices[k];
                        best = Math.min(best, .125f + fit(rounded,n));
                    }
                    System.arraycopy(vertices,k+1,rounded,k,n-k-1);
                    best = Math.min(best, .145f + fit(rounded,n-1));
                }
            }
            return edge + best + timing.cost(vertices,n);
        }
    }

    List<Choice> rankCandidates(List<Point> stroke, String context, boolean useLanguage) {
        return rankCandidates(new Swipe(stroke,List.of()), context, useLanguage);
    }

    List<Choice> rankCandidates(Swipe swipe, String context, boolean useLanguage) {
        return rankCandidates(swipe, context, useLanguage, Ranking.CONTRAST);
    }

    // Replays can disable timing (empty samples) and select the earlier ranking rules.
    enum Ranking { BASE, ADAPTIVE, CONTRAST }

    List<Choice> rankCandidates(Swipe swipe, String context, boolean useLanguage, Ranking ranking) {
        boolean adaptive = ranking != Ranking.BASE;
        List<Point> stroke = swipe.points();
        if (stroke.size() < 2) return List.of();
        Point start = stroke.get(0), end = stroke.get(stroke.size()-1);
        Point[] path = new Point[stroke.size()];
        path[0] = start;
        float length = 0;
        int count = 1;
        for (int i = 1; i < stroke.size(); i++) {
            Point p = stroke.get(i);
            float d = distance(p, path[count-1]);
            if (d >= .075f || i == stroke.size()-1) {
                path[count++] = p;
                length += d;
            }
        }
        if (!Float.isFinite(length) || length < .6f || length > 200) return List.of();
        if (useLanguage) languages.at(context);
        GestureTiming timing = GestureTiming.measure(swipe.samples());
        Alignment match = new Alignment(path, count, length, timing);
        float[] starts = new float[26], ends = new float[26];
        for (int i = 0; i < 26; i++) {
            char c = (char) ('a'+i);
            starts[i] = endpoint(start,c,0,timing);
            ends[i] = endpoint(end,c,2,timing);
        }
        List<Choice> ranked = new ArrayList<>();
        float min = Float.POSITIVE_INFINITY;
        Map<String, Float> fits = new HashMap<>(); // Many German words differ only in case or an umlaut.
        for (Template t : retrieve(match.trace,length,starts,ends,useLanguage)) {
            float score = fits.computeIfAbsent(t.letters, letters -> {
                float edge = starts[letters.charAt(0)-'a'] + ends[letters.charAt(letters.length()-1)-'a'];
                return match.score(letters, edge, edge < .30f);
            });
            min = Math.min(score, min);
            ranked.add(new Choice(t.word, score, useLanguage ? bonus(t) : 0));
        }
        // Reduce prior strength for an unusually precise stroke, retain it on noisy paths.
        float straightPause = adaptive ? timing.straightPause(distance(start,end),length) : 0;
        float trust = Math.min(1, .28f + Math.max(5.5f*min, .62f*straightPause));
        if (trust < 1 && useLanguage) {
            ranked.replaceAll(c -> new Choice(c.word, c.pathCost, c.languageBonus * trust));
        }
        if (useLanguage && adaptive) adjustConfidence(ranked, min);
        ranked.sort(ORDER);
        List<Choice> finalists = ranked.subList(0, Math.min(ranked.size(), SHORTLIST));
        if (useLanguage && ranking == Ranking.CONTRAST)
            resolveCloseCalls(finalists, languages::evidence, personal);
        if (useLanguage && beams > 1) orderForms(finalists);
        return finalists;
    }

    // "fur" and "für" or "essen" and "Essen" have the same path, so only the language can choose between
    // them. The capped bonus may have made them equal. Hand out their places by the uncapped score.
    private void orderForms(List<Choice> ranked) {
        Map<String, List<Integer>> places = new HashMap<>();
        for (int i = 0; i < ranked.size(); i++)
            places.computeIfAbsent(Spelling.path(ranked.get(i).word), w -> new ArrayList<>()).add(i);
        for (List<Integer> group : places.values()) {
            if (group.size() < 2) continue;
            List<Choice> forms = new ArrayList<>();
            for (int i : group) forms.add(ranked.get(i));
            if (forms.stream().anyMatch(c -> personal.contains(c.word))) continue;
            Map<String, Float> scores = new HashMap<>();
            for (Choice c : forms) scores.put(c.word, languages.score(c.word));
            List<Choice> sorted = new ArrayList<>(forms);
            sorted.sort(Comparator.comparing(c -> -scores.get(c.word)));
            for (int i = 0; i < forms.size(); i++) {
                Choice place = forms.get(i);
                ranked.set(group.get(i), new Choice(sorted.get(i).word, place.pathCost, place.languageBonus));
            }
        }
    }

    // The bounded prior can compress two highly probable words into a tie.
    // Only reopen a close decision when the raw model strongly disagrees.
    // Recenter on the strongest nearby word, retaining the same absolute cap.
    interface Evidence { float of(String word); } // NaN without a model output.

    static void resolveCloseCalls(List<Choice> ranked, Evidence model, Set<String> personal) {
        if (ranked.size() < 2) return;
        Choice winner = ranked.get(0);
        float limit = winner.cost() + .10f;
        if (winner.pathCost <= .025f || ranked.get(1).cost() > limit || Float.isNaN(model.of(winner.word))) return;
        float leader = model.of(winner.word), best = leader;
        if (personal.contains(winner.word)) return;
        int end = 1;
        while (end < ranked.size() && ranked.get(end).cost() <= limit) {
            String word = ranked.get(end++).word;
            // A user-supplied preference has no comparable model logit.
            if (personal.contains(word)) return;
            float value = model.of(word);
            if (!Float.isNaN(value)) best = Math.max(best, value);
        }
        if (best - leader < 3f) return;
        for (int i = 0; i < end; i++) {
            Choice c = ranked.get(i);
            float gap = best - model.of(c.word);
            if (Float.isNaN(gap)) continue;
            float bonus = MAX_BONUS * (float)Math.max(0, 1 - LANGUAGE_SCALE * gap);
            ranked.set(i, new Choice(c.word, c.pathCost, bonus));
        }
        ranked.sort(ORDER);
    }

    // The initial margin measures conflict between the curve and the language
    // model. Only close races on imperfect strokes warrant a stronger prior.
    static void adjustConfidence(List<Choice> ranked, float minPath) {
        if (ranked.size() < 2) return;
        float first = Float.POSITIVE_INFINITY, second = Float.POSITIVE_INFINITY;
        for (Choice c : ranked) {
            float cost = c.cost();
            if (cost < first) { second = first; first = cost; }
            else if (cost < second) second = cost;
        }
        float ambiguity = Math.max(0, Math.min(1, (.09f-(second-first))/.06f));
        float noise = Math.max(0, Math.min(1, (minPath-.025f)/.08f));
        float gain = .5f * ambiguity * noise;
        if (gain <= 0) return;
        // Expand differences, shifting the scale down if necessary to preserve
        // the path cap without tying all the most likely candidates.
        float peak = 0;
        for (Choice c : ranked)
            if (c.cost() <= first + .10f) peak = Math.max(peak,c.languageBonus);
        float shift = Math.max(0, (1+gain)*peak - MAX_BONUS);
        ranked.replaceAll(c -> new Choice(c.word, c.pathCost,
                Math.min(MAX_BONUS, Math.max(0, c.languageBonus*(1+gain)-shift))));
    }

    static List<Choice> visible(List<Choice> ranked) {
        if (ranked.isEmpty()) return List.of();
        Choice winner = ranked.get(0);
        if (winner.pathCost > .91f) return List.of();
        // Don't fill the strip with unrelated words just to display three. A form that only differs in
        // its capital comes last, because the strip is short and Shift is easy.
        List<Choice> shown = new ArrayList<>(), forms = new ArrayList<>();
        for (Choice c : ranked) {
            if (shown.size() == 3 || c.cost() > winner.cost() + .40f) break;
            (shown.stream().anyMatch(s -> s.word.equalsIgnoreCase(c.word)) ? forms : shown).add(c);
        }
        for (Choice c : forms) if (shown.size() < 3) shown.add(c);
        return List.copyOf(shown);
    }
}
