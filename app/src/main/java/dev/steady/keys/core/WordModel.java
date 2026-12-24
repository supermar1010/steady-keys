package dev.steady.keys.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import java.util.function.BooleanSupplier;

/**
 * Single-worker inference for a pinned WMLM v1 export, one model per language. Each token advances
 * six causal transformer layers. Gestures score a shortlist. Next-word prediction scores all displayable words.
 */
final class WordModel {
    private static final int WIDTH = 256, HEAD = 64, FF = 768, WINDOW = 40;
    static final int WORDS = 24576;
    /** Both exports have the same shapes and tensor order. */
    enum Export {
        ENGLISH("fef5aae9cbf11bd290ea5dd2817cc65d098072f4585f073f9c557d2ce674f040", 4000),
        GERMAN("4fe6d6b44af85eafcda1458f6e30f991033cd96177d9f77ddf5695d294845beb", 8000);
        final String sha256;
        final int common; // Everyday words come first, though the German order leans toward news.
        Export(String sha256, int common) {
            this.sha256 = sha256;
            this.common = common;
        }
    }
    private final int common;
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+(?:['-][\\p{L}\\p{N}]+)*");

    final Map<String, Integer> ids = new HashMap<>();
    private final BitSet pieces = new BitSet();
    private final Matrix embedding;
    private final float[] positions, bias;
    private final Layer[] layers = new Layer[6];
    private final Norm output;
    private int[] previous = {}, current = {}; // cached attention state, active output
    private final float[] hidden = new float[WIDTH], normalized = new float[WIDTH];
    private final float[] projected = new float[3 * WIDTH], attended = new float[WIDTH];
    private final float[] expanded = new float[FF], weights = new float[WINDOW];
    private float background, total = Float.NaN;
    private static final int STRIDE = 8, RECENT = 24;

    // Comparing word boundaries alternates between a few contexts. Keep their outputs.
    private record Key(int[] tokens) {
        @Override public boolean equals(Object o) { return o instanceof Key k && Arrays.equals(tokens, k.tokens); }
        @Override public int hashCode() { return Arrays.hashCode(tokens); }
    }
    private static final class Output {
        final float[] normalized;
        final float background;
        float total = Float.NaN;
        Output(float[] normalized, float background) {
            this.normalized = normalized;
            this.background = background;
        }
    }
    private final Map<Key, Output> recent = new LinkedHashMap<>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Key, Output> eldest) { return size() > RECENT; }
    };

    WordModel(InputStream stream, Export export) throws IOException {
        common = export.common;
        MessageDigest hash;
        try {
            hash = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        try (DataInputStream in = new DataInputStream(new DigestInputStream(
                new BufferedInputStream(stream, 65536), hash))) {
            if (in.readInt() != 0x574d4c4d || Integer.reverseBytes(in.readInt()) != 1)
                throw new IOException("Expected WMLM v1");
            // This loader is specific to this export's shapes and tensor order.
            // Read through the header and padding so that the digest covers them.
            int headerLength = Integer.reverseBytes(in.readInt());
            if (headerLength < 0 || headerLength > 65536) throw new IOException("Bad header");
            in.readFully(new byte[headerLength]);
            if (Integer.reverseBytes(in.readInt()) != WORDS) throw new IOException("Bad vocabulary");
            int offset = 0;
            for (int i = 0; i < WORDS; i++) {
                byte[] bytes = new byte[Short.toUnsignedInt(Short.reverseBytes(in.readShort()))];
                in.readFully(bytes);
                String word = new String(bytes, StandardCharsets.UTF_8);
                ids.put(word, i);
                if (word.startsWith("▁") || word.startsWith("##")) pieces.set(i);
                offset += 2 + bytes.length;
            }
            in.readFully(new byte[(-offset) & 3]);
            embedding = new Matrix(in, WORDS, WIDTH);
            positions = floats(in, WINDOW * WIDTH);
            bias = floats(in, WORDS);
            for (int i = 0; i < layers.length; i++) layers[i] = new Layer(in);
            output = new Norm(in);
            if (in.read() != -1 || !new java.math.BigInteger(1, hash.digest()).equals(new java.math.BigInteger(export.sha256, 16)))
                throw new IOException("Unexpected " + export + " model. See tools/assets.py and tools/fetch-german");
        }
    }

    private static float[] floats(DataInputStream in, int n) throws IOException {
        float[] a = new float[n];
        for (int i = 0; i < n; i++) a[i] = Float.intBitsToFloat(Integer.reverseBytes(in.readInt()));
        return a;
    }

    private static final class Matrix {
        final byte[] data;
        final float[] scales;
        final int cols;
        Matrix(DataInputStream in, int rows, int cols) throws IOException {
            this.cols = cols;
            data = new byte[rows * cols];
            in.readFully(data);
            scales = floats(in, rows);
        }

        float dot(int row, float[] x) {
            int start = row * cols;
            // Four independent sums let the CPU overlap the additions.
            float a = 0, b = 0, c = 0, d = 0;
            for (int j = 0; j < cols; j += 4) {
                a += data[start + j] * x[j];
                b += data[start + j + 1] * x[j + 1];
                c += data[start + j + 2] * x[j + 2];
                d += data[start + j + 3] * x[j + 3];
            }
            return (a + b + c + d) * scales[row];
        }
    }

    private static final class Linear {
        final Matrix matrix;
        final float[] bias;
        Linear(DataInputStream in, int rows, int cols) throws IOException {
            matrix = new Matrix(in, rows, cols);
            bias = floats(in, rows);
        }
        void apply(float[] x, float[] dest, boolean residual) {
            for (int i = 0; i < bias.length; i++) {
                float y = matrix.dot(i, x) + bias[i];
                dest[i] = residual ? dest[i] + y : y;
            }
        }
    }

    private static final class Norm {
        final float[] gain, shift;
        Norm(DataInputStream in) throws IOException {
            gain = floats(in, WIDTH);
            shift = floats(in, WIDTH);
        }
        void apply(float[] x, float[] dest) {
            float mean = 0, variance = 0;
            for (float v : x) mean += v;
            mean /= WIDTH;
            for (float v : x) variance += (v - mean) * (v - mean);
            float inv = (float) (1 / Math.sqrt(variance / WIDTH + 1e-5));
            for (int j = 0; j < WIDTH; j++) dest[j] = (x[j] - mean) * inv * gain[j] + shift[j];
        }
    }

    private final class Layer {
        final Norm preAttention, preFeedForward;
        final Linear qkv, combine, up, down;
        final float[] keys = new float[WINDOW * WIDTH], values = new float[WINDOW * WIDTH];

        Layer(DataInputStream in) throws IOException {
            preAttention = new Norm(in);
            qkv = new Linear(in, 3 * WIDTH, WIDTH);
            combine = new Linear(in, WIDTH, WIDTH);
            preFeedForward = new Norm(in);
            up = new Linear(in, FF, WIDTH);
            down = new Linear(in, WIDTH, FF);
        }

        void step(int pos) {
            preAttention.apply(hidden, normalized);
            qkv.apply(normalized, projected, false);
            System.arraycopy(projected, WIDTH, keys, pos * WIDTH, WIDTH);
            System.arraycopy(projected, 2 * WIDTH, values, pos * WIDTH, WIDTH);
            Arrays.fill(attended, 0);
            for (int base = 0; base < WIDTH; base += HEAD) {
                float max = Float.NEGATIVE_INFINITY;
                for (int t = 0; t <= pos; t++) {
                    float dot = 0;
                    for (int j = base; j < base + HEAD; j++)
                        dot += projected[j] * keys[t * WIDTH + j];
                    weights[t] = dot / 8; // sqrt(head width)
                    max = Math.max(max, weights[t]);
                }
                float sum = 0;
                for (int t = 0; t <= pos; t++)
                    sum += weights[t] = (float) Math.exp(weights[t] - max);
                for (int t = 0; t <= pos; t++) {
                    float w = weights[t] / sum;
                    for (int j = base; j < base + HEAD; j++)
                        attended[j] += w * values[t * WIDTH + j];
                }
            }
            combine.apply(attended, hidden, true);
            preFeedForward.apply(hidden, normalized);
            up.apply(normalized, expanded, false);
            for (int i = 0; i < FF; i++) {
                float x = expanded[i];
                expanded[i] = (float) (0.5 * x * (1 + Math.tanh(0.79788456 * x * (1 + .044715 * x * x))));
            }
            down.apply(expanded, hidden, true);
        }
    }

    private int[] tokenize(String text) {
        int start = text.length();
        while (start > 0 && ".!?\n".indexOf(text.charAt(start - 1)) < 0) start--;
        return encode(text.substring(start), false);
    }

    private int[] encode(String text, boolean continuation) {
        Matcher matcher = TOKEN.matcher(text.toLowerCase(Locale.ROOT).replace('’', '\''));
        List<Integer> tokens = new ArrayList<>();
        while (matcher.find()) {
            String word = matcher.group();
            if (word.chars().anyMatch(Character::isDigit)) tokens.add(4);
            else if (ids.containsKey(word)) tokens.add(ids.get(word));
            else {
                int saved = tokens.size();
                for (int i = 0; i < word.length();) {
                    String mark = i == 0 ? "▁" : "##";
                    int end = Math.min(i + 5, word.length());
                    while (end > i && !ids.containsKey(mark + word.substring(i, end))) end--;
                    if (end == i) {
                        tokens.subList(saved, tokens.size()).clear();
                        tokens.add(3);
                        break;
                    }
                    tokens.add(ids.get(mark + word.substring(i, end)));
                    i = end;
                }
            }
        }
        if (continuation) return tokens.stream().limit(3).mapToInt(Integer::intValue).toArray();
        // Neutral register, general text field, the model's only language, start of sentence.
        int n = Math.min(WINDOW - 4, tokens.size());
        int[] result = Arrays.copyOf(new int[]{5, 8, 12, 1}, 4 + n);
        for (int i = 0; i < n; i++) result[i + 4] = tokens.get(tokens.size() - n + i);
        return result;
    }

    void prepare(String context) {
        prepare(tokenize(context));
    }

    private void prepare(int[] next) {
        if (Arrays.equals(current, next)) return;
        Output saved = recent.get(new Key(next));
        if (saved != null) {
            System.arraycopy(saved.normalized, 0, normalized, 0, WIDTH);
            background = saved.background;
            total = saved.total;
            current = next;
            return;
        }
        int common = 0;
        while (common < Math.min(previous.length, next.length) && previous[common] == next[common]) common++;
        // When deleting, recompute the final hidden state from cached keys and values.
        for (int t = Math.min(common, next.length - 1); t < next.length; t++) {
            int id = next[t];
            for (int j = 0; j < WIDTH; j++)
                hidden[j] = embedding.data[id * WIDTH + j] * embedding.scales[id] + positions[t * WIDTH + j];
            for (Layer layer : layers) layer.step(t);
        }
        output.apply(hidden, normalized);
        previous = next;
        // Estimate a typical word logit for this context without decoding all 24k outputs.
        float sum = 0;
        int count = 0;
        for (int i = 16; i < 19000; i += 149) {
            sum += logit(i);
            count++;
        }
        background = sum / count;
        total = Float.NaN;
        current = next;
        recent.put(new Key(next), new Output(normalized.clone(), background));
    }

    float logit(int id) { return embedding.dot(id, normalized) + bias[id]; }

    float evidence(String word) {
        Integer id = ids.get(word);
        // Extended dictionary words have no whole-word output row. Keep their path competitive.
        return id == null ? 0 : logit(id) - background;
    }

    // Alternatives with different numbers of words, or different left contexts, are
    // only comparable after normalizing. The vocabulary is ordered by frequency, so
    // sum the common words and sample the rest. The error is usually under 0.1.
    private float total() {
        if (Float.isNaN(total)) {
            double sum = 0, rest = 0;
            for (int id = 0; id < common; id++) sum += Math.exp(logit(id));
            for (int id = common; id < WORDS; id += STRIDE) rest += Math.exp(logit(id));
            total = (float)Math.log(sum + rest * STRIDE);
            Output saved = recent.get(new Key(current));
            if (saved != null) saved.total = total;
        }
        return total;
    }

    /** Natural log probability of an output. */
    float logProbability(int id) { return logit(id) - total(); }

    /** Turns log probabilities into evidence relative to a typical word. */
    float contrast() { return total() - background; }

    /** Whether an output is only the beginning of a word, or a later part of one. */
    boolean piece(int id) { return pieces.get(id); }

    // The model is causal. Compare how well each proposed spelling predicts
    // the same following tokens, stopping at sentence boundaries.
    int[] following(String right) {
        int end = 0;
        while (end < right.length() && ".!?\n".indexOf(right.charAt(end)) < 0) end++;
        return encode(right.substring(0, end), true);
    }

    float continuation(String left, String candidate, int[] suffix, BooleanSupplier cancelled) {
        int[] tokens = tokenize(left + " " + candidate);
        // Keep the special prefix and make room for the continuation once,
        // avoiding a full cache rebuild on every step in a long sentence.
        int drop = Math.max(0, tokens.length + suffix.length - 1 - WINDOW);
        if (drop > 0) {
            System.arraycopy(tokens, 4 + drop, tokens, 4, tokens.length - 4 - drop);
            tokens = Arrays.copyOf(tokens, tokens.length - drop);
        }
        float score = 0;
        for (int i = 0; i < suffix.length; i++) {
            if (cancelled.getAsBoolean()) return Float.NaN;
            if (i > 0) {
                tokens = Arrays.copyOf(tokens, tokens.length + 1);
                tokens[tokens.length - 1] = suffix[i-1];
            }
            prepare(tokens);
            // Logits from different contexts have different normalizers.
            double total = 0;
            for (int id = 0; id < WORDS; id++) total += Math.exp(logit(id));
            score += logit(suffix[i]) - (float)Math.log(total);
        }
        return score;
    }

    void reset() {
        previous = new int[0];
        current = new int[0];
        recent.clear();
        for (Layer layer : layers) {
            Arrays.fill(layer.keys, 0);
            Arrays.fill(layer.values, 0);
        }
        for (float[] a : new float[][]{hidden, normalized, projected, attended, expanded, weights})
            Arrays.fill(a, 0);
        background = 0;
        total = Float.NaN;
    }
}
