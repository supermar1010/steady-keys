package dev.steady.keys;

import android.content.Context;
import android.content.SharedPreferences;
import dev.steady.keys.core.Outcomes;
import dev.steady.keys.core.Vocabulary;
import java.time.LocalDate;
import java.util.List;

/**
 * The words behind {@link Vocabulary}, in private app storage excluded from Android backup. Shared by the
 * keyboard and the settings, like {@link TypingProfile}. Main thread only.
 */
final class WordLog implements Outcomes.Learner {
    private static WordLog shared;
    private final Context context;
    private final SharedPreferences prefs;
    private final Vocabulary words;
    private boolean dirty;

    static WordLog of(Context context) {
        if (shared == null) shared = new WordLog(context.getApplicationContext());
        return shared;
    }

    private WordLog(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("words", Context.MODE_PRIVATE);
        words = Vocabulary.load(prefs.getString("words", null));
    }

    private static long today() { return LocalDate.now().toEpochDay(); }
    boolean enabled() { return KeyboardSettings.rememberWords(context); }

    @Override public void rejected(String result, String keys, boolean kept) {
        fixed(Vocabulary.How.UNDONE, result, kept ? keys : "");
    }

    @Override public void unknown(String word, boolean startsSentence) {
        if (!enabled()) return;
        words.seen(word, startsSentence, today());
        dirty = true;
    }

    void fixed(Vocabulary.How how, String got, String wanted) {
        if (!enabled()) return;
        words.fixed(how, got, wanted, today());
        dirty = true;
    }

    String due(String word) { return enabled() ? words.due(word, today()) : null; }
    void offered(String word) { words.offered(word); dirty = true; }
    void added(String word) { words.added(word); dirty = true; flush(); }

    List<Vocabulary.Fix> fixes() { return words.fixes(); }
    int waiting() { return words.waiting(); }
    String export() { return words.export(); }

    void flush() {
        if (!dirty) return;
        dirty = false;
        prefs.edit().putString("words", words.save()).apply();
    }

    void forget() {
        words.clear();
        dirty = false;
        prefs.edit().clear().apply();
    }
}
