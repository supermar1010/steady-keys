package dev.steady.keys.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.function.Predicate;

/** Immutable local search index. Query terms match whole words or their prefixes, in any order. */
public final class EmojiIndex {
    public record Entry(String glyph, String label, String name, String german, String terms, boolean toned) {}
    private final List<List<Entry>> groups = new ArrayList<>();
    private final List<Entry> entries = new ArrayList<>();

    public EmojiIndex(InputStream input, Predicate<String> supported) throws IOException {
        for (int i = 0; i < 9; i++) groups.add(new ArrayList<>());
        try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                String[] f = line.split("\\t", -1);
                if (!supported.test(f[1])) continue;
                Entry entry = new Entry(f[1], f[2], f[3], f[4], " " + f[3] + " " + f[4] + " " + f[5] + " ",
                        f[3].contains("skin tone"));
                groups.get(Integer.parseInt(f[0])).add(entry);
                entries.add(entry);
            }
        }
        // Keep the base set easy to browse, with skin tone variations below it.
        for (List<Entry> group : groups) group.sort(Comparator.comparing(Entry::toned));
    }

    public List<Entry> group(int group) { return Collections.unmodifiableList(groups.get(group)); }

    /** The same folding as in tools/emoji_assets.py. */
    static String fold(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "").replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static int rank(String name, String text) {
        return name.equals(text) ? 0 : name.startsWith(text) ? 1 : name.endsWith(" " + text) ? 2 : 3;
    }

    public List<Entry> search(String query) {
        String text = fold(query);
        if (text.isEmpty()) return group(0);
        String[] tokens = text.split(" ");
        String[] prefixes = new String[tokens.length], exact = new String[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            prefixes[i] = " " + tokens[i];
            exact[i] = prefixes[i] + " ";
        }
        List<List<Entry>> buckets = new ArrayList<>();
        for (int i = 0; i < 10; i++) buckets.add(new ArrayList<>());
        outer: for (Entry entry : entries) {
            boolean whole = true;
            for (int i = 0; i < prefixes.length; i++) {
                if (!entry.terms.contains(prefixes[i])) continue outer;
                if (!entry.terms.contains(exact[i])) whole = false;
            }
            int rank = Math.min(rank(entry.name, text), rank(entry.german, text));
            if (rank == 3 && !whole) rank = 4;
            buckets.get(rank + (entry.toned ? 5 : 0)).add(entry);
        }
        List<Entry> result = new ArrayList<>();
        for (List<Entry> bucket : buckets) result.addAll(bucket);
        return result;
    }
}
