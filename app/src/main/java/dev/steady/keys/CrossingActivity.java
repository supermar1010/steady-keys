package dev.steady.keys;

import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import dev.steady.keys.core.*;
import dev.steady.keys.CrossingFile.Round;
import java.util.List;
import java.util.Set;
import dev.steady.keys.core.Crossing.*;
import java.io.*;
import org.json.JSONException;
import static android.view.ViewGroup.LayoutParams.*;
import static dev.steady.keys.core.Crossing.*;

/** Game input stays in this activity. Only the embedded keyboard sees the local sentence editor. */
public final class CrossingActivity extends Activity {
    private int INK, PURPLE, MUTED, TEAL, AMBER;
    private CrossingFile file;
    private Round run;
    private CrossingFile.Stats stats;
    private String game;
    private LinearLayout page, body;
    private TextView chapter, count, sentence, last, score;
    private Button undo;
    private SeaView sea;
    private SkyView sky;
    private KeysView keys;
    private boolean playing;
    private int generation;
    private Decoder decoder; // IO thread only
    private int profileCount;
    private Typing typing;
    private EditText pad;
    private InputConnection connection;
    private CrossingFile.Draft draft=CrossingFile.Draft.EMPTY;
    private boolean saving;
    private boolean taps() { return CrossingFile.TAPS.equals(game); }
    private String title() { return CrossingFile.title(game); }
    private boolean isSky() { return CrossingFile.SKY.equals(game); }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        INK = getColor(R.color.key_ink);
        PURPLE = getColor(R.color.key_accent);
        MUTED = getColor(R.color.key_secondary);
        TEAL = getColor(R.color.success);
        AMBER = getColor(R.color.warn);
        file = new CrossingFile(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(b.left, b.top, b.right, b.bottom);
            return insets;
        });
        setContentView(page);
        game = getIntent().getBooleanExtra("taps",false) ? CrossingFile.TAPS : getIntent().getBooleanExtra("sky", false) ? CrossingFile.SKY : CrossingFile.NIGHT;
        load(state != null && state.getBoolean("playing"), false);
    }

    private void load(boolean play, boolean next) {
        closeEditor();
        saving=false;
        int request = ++generation;
        playing = false;
        page.removeAllViews();
        TextView loading = text("Opening " + title() + "…", 18, MUTED, true);
        loading.setGravity(Gravity.CENTER);
        page.addView(loading, MATCH_PARENT, MATCH_PARENT);
        Set<String> personal = MyWords.read(this);
        CrossingFile.IO.execute(() -> {
            try {
                Round restored = file.latest(game, next);
                CrossingFile.Stats summary = file.stats();
                boolean start = play && restored != null && !restored.complete();
                CrossingFile.Draft partial=taps() && restored!=null && !restored.complete()
                        ? file.draft(restored) : CrossingFile.Draft.EMPTY;
                if (start && !taps()) {
                    if (decoder == null) decoder = new Decoder(getAssets().open("en_context.wmlm"),
                            getAssets().open("english.txt"));
                    SwipeProfile profile = file.profileBefore(restored.id());
                    profileCount = profile.count;
                    decoder.setProfile(profile);
                    decoder.setPersonalWords(personal);
                    decoder.prepare(restored.prompts().get(restored.guesses().size()).before());
                }
                runOnUiThread(() -> {
                    if (isDestroyed() || request != generation) return;
                    run = restored;
                    stats = summary;
                    draft=partial;
                    if (start && taps()) playTaps();
                    else if (start) play();
                    else menu();
                });
            } catch (IOException | JSONException | RuntimeException e) {
                runOnUiThread(() -> {
                    if (isDestroyed() || request != generation) return;
                    screen(false);
                    add(text("Couldn’t open this round. Your saved games are still in place.", 18, INK, true), 0, 16);
                    add(button("Try again", true, () -> load(false, false)), 48, 12);
                });
            }
        });
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("playing", playing);
        super.onSaveInstanceState(out);
    }

    private TextView text(String label, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(label);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setLineSpacing(dp(2), 1);
        return v;
    }

    private Button button(String label, boolean filled, Runnable action) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(16);
        b.setTextColor(filled ? getColor(R.color.on_accent) : PURPLE);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(filled ? PURPLE : getColor(R.color.tint));
        b.setBackground(bg);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void add(View child, int h, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, h == 0 ? WRAP_CONTENT : dp(h));
        lp.topMargin = dp(gap);
        body.addView(child, lp);
    }

    private void screen(boolean active) {
        playing = active;
        page.removeAllViews();
        keys = null;
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(6), dp(16), dp(6));
        top.addView(button(active ? "Pause" : "Back", false, active ? this::pauseRound : this::finish),
                WRAP_CONTENT, MATCH_PARENT);
        count = text("", 15, INK, true);
        count.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        top.addView(count, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        page.addView(top, MATCH_PARENT, dp(58));
        ScrollView scroll = new ScrollView(this);
        page.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, MATCH_PARENT, WRAP_CONTENT);
        int height = getResources().getDisplayMetrics().heightPixels;
        int banner = Math.min(dp(active ? 110 : 186), (int)(height * (active ? .13f : .24f)));
        if (isSky() || taps()) {
            sky = new SkyView(this);
            content.addView(sky, MATCH_PARENT, banner);
        } else {
            sea = new SeaView(this);
            content.addView(sea, MATCH_PARENT, banner);
        }
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22), dp(16), dp(22), dp(16));
        content.addView(body, MATCH_PARENT, WRAP_CONTENT);
    }

    private void progress(boolean animate) {
        float fraction = run == null ? 0 : (float)run.guesses().size() / run.prompts().size();
        if (isSky() || taps()) sky.fly(fraction, animate);
        else sea.sail(fraction, animate);
    }

    private void menu() {
        screen(false);
        progress(false);
        boolean done = run != null && run.complete();
        boolean started = run != null && !run.guesses().isEmpty();
        int number = run == null ? 1 : run.number();
        String rounds = getResources().getQuantityString(R.plurals.saved_rounds, stats.completed(), stats.completed());
        String swipes = getResources().getQuantityString(R.plurals.saved_swipes, stats.swipes(), stats.swipes());
        count.setText(taps() ? stats.sentences()+(stats.sentences()==1 ? " sentence saved" : " sentences saved")
                : getString(R.string.game_totals,rounds,swipes));
        add(text("ROUND " + number + "    /    " + (done ? "COMPLETE" : (isSky() || taps() ? "6 SENTENCES" : "12 SENTENCES")),
                13, TEAL, true), 0, 2);
        add(text(done ? (taps() ? "Round complete" : isSky() ? "Touchdown!" : "Landfall!") : title(), 30, INK, true), 0, 4);
        if (started) {
            add(text(tally(run), 17, INK, true), 0, 10);
            add(text(feedback(run, run.guesses().size()-1), 16, MUTED, false), 0, 6);
        } else {
            add(text(taps() ? "Type six sentences at your usual pace. Capitalization doesn’t count." : isSky() ? "Fly over the mountains, one word at a time." :
                    "Sail across the bay, one word at a time.", 18, INK, false), 0, 8);
        }
        String label = done ? (isSky() ? "Next flight   →" : "Next crossing   →") :
                started ? "Resume round" : isSky() ? "Start flight   →" : "Start crossing   →";
        if (taps()) label=done ? "Next round   →" : started || !draft.segments().equals("[]")
                ? "Resume round" : "Start typing   →";
        add(button(label, true, () -> load(true, true)), 52, 16);
        if (done) {
            add(text("Round saved automatically. Start another whenever you like.", 15, MUTED, false), 0, 10);
        } else if (taps()) {
            add(text("Include spaces and punctuation. Suggestions and corrections work as usual. Press Next even if you missed something.",16,MUTED,false),0,12);
            add(text("This game saves the sentence, touches, timing, suggestions and edits on this phone. Pausing keeps your draft.",15,MUTED,false),0,10);
        } else {
            add(text("Swipe the highlighted word and lift. The middle suggestion is the keyboard’s guess. Every swipe advances, even a miss.", 16, MUTED, false), 0, 14);
            add(text("Rounds save automatically on this phone. Undo marks a retry and leaves it out of your score.", 15, MUTED, false), 0, 10);
        }
        if (started) {
            add(button("Review round " + number, false, () -> review(run)), 46, 12);
            if (done && !taps()) add(button("Retry last word", false, this::retryLast), 46, 10);
        }
        if (stats.sentences() > 0 || stats.swipes() > 0 || stats.completed() > 0)
            add(button("Round history", false, this::history), 46, 10);
        if (stats.swipes() > 0 || stats.sentences()>0) add(button("Export all rounds", false, () ->
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("application/x-ndjson")
                        .putExtra(Intent.EXTRA_TITLE, "steady-rounds.jsonl"), 1)), 46, 10);
    }

    private void history() {
        CrossingFile.IO.execute(() -> {
            try {
                List<CrossingFile.Entry> entries = file.history();
                String[] options = entries.stream().map(CrossingFile.Entry::label).toArray(String[]::new);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    new AlertDialog.Builder(this).setTitle("Round history")
                            .setItems(options, (dialog, index) -> openReview(entries.get(index)))
                            .setNegativeButton("Close", null).show();
                });
            } catch (IOException | JSONException | RuntimeException e) { message("Couldn’t open round history."); }
        });
    }

    private void openReview(CrossingFile.Entry entry) {
        CrossingFile.IO.execute(() -> {
            try {
                Round past = file.readRound(entry.game(), entry.number(), false);
                runOnUiThread(() -> {
                    if (past != null && !isDestroyed() && !isFinishing()) review(past);
                });
            } catch (IOException | JSONException | RuntimeException e) { message("Couldn’t open this round."); }
        });
    }

    private void review(Round run) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(22), dp(8), dp(18), dp(12));
        scroll.addView(list);
        TextView totals = text(tally(run), 15, MUTED, true);
        totals.setPadding(0,0,0,dp(12));
        list.addView(totals);
        for (int i=0; i<run.guesses().size(); i++) {
            Prompt p = run.prompts().get(i);
            if (p.start() == 0) list.addView(text(p.text(), 17, INK, true));
            GameGuess guess = run.guesses().get(i);
            TextView v = text(feedback(run, i), 15, color(run, i), false);
            v.setPadding(0,dp(5),0,dp(5));
            list.addView(v);
            if (guess.words().size() > 1)
                list.addView(text("Also  " + String.join("  ·  ", guess.words().subList(1,guess.words().size())), 13, MUTED, false));
            if (i+1 < run.guesses().size() && run.prompts().get(i+1).start()==0)
                list.addView(new View(this), MATCH_PARENT, dp(14));
        }
        new AlertDialog.Builder(this).setTitle("Round " + run.number() + "  ·  " + CrossingFile.title(run.game())).setView(scroll)
                .setPositiveButton("Done", null).show();
    }

    private void retryLast() {
        Round old = run;
        CrossingFile.IO.execute(() -> {
            try {
                file.undo(old.id(), old.prompts().size()-1);
                runOnUiThread(() -> { if (!isDestroyed()) load(true, false); });
            } catch (IOException | JSONException | RuntimeException e) { message("Couldn’t reopen this word."); }
        });
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != 1 || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        CrossingFile.IO.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IOException();
                file.exportTo(out);
                message("Copy saved");
            } catch (IOException | JSONException | RuntimeException e) { message("Couldn’t save the copy"); }
        });
    }

    private void message(String text) {
        runOnUiThread(() -> Toast.makeText(getApplicationContext(), text, Toast.LENGTH_LONG).show());
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        // Keep touches during commit out of both sentences.
        if (saving && e.getActionMasked()==MotionEvent.ACTION_DOWN) return true;
        return super.dispatchTouchEvent(e);
    }

    private void playTaps() {
        screen(true);
        chapter=text("",14,TEAL,true);
        add(chapter,0,0);
        sentence=text("",22,INK,true);
        sentence.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        add(sentence,0,6);
        pad=new EditText(this) {
            @Override protected void onSelectionChanged(int start,int end) {
                super.onSelectionChanged(start,end);
                if (typing!=null) typing.selectionChanged(start,end);
            }
            @Override public boolean onTextContextMenuItem(int id) { return false; }
        };
        pad.setShowSoftInputOnFocus(false);
        pad.setSaveEnabled(false);
        pad.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        pad.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pad.setTextSize(21);
        pad.setTextColor(INK);
        pad.setHint("Tap the sentence here");
        pad.setHintTextColor(MUTED);
        pad.setMinLines(2);
        pad.setMaxLines(4);
        pad.setPadding(dp(12),dp(10),dp(12),dp(10));
        GradientDrawable surface=new GradientDrawable();
        surface.setCornerRadius(dp(12));
        surface.setColor(getColor(R.color.panel));
        pad.setBackground(surface);
        add(pad,0,12);
        last=text("",15,MUTED,false);
        add(last,0,8);
        LinearLayout controls=new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(dp(22),0,dp(22),dp(8));
        score=text("",15,MUTED,true);
        controls.addView(score,new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
        controls.addView(button("Save & next",true,this::submitSentence),WRAP_CONTENT,MATCH_PARENT);
        page.addView(controls,MATCH_PARENT,dp(54));
        typing=new Typing(this,()->connection,()->{},false);
        page.addView(typing.view,MATCH_PARENT,WRAP_CONTENT);
        pad.requestFocus();
        connection=pad.onCreateInputConnection(new EditorInfo());
        nextSentence(false);
    }

    private void nextSentence(boolean animate) {
        saving=false;
        int i=run.guesses().size();
        progress(animate);
        count.setText(getString(R.string.crossing_progress,title(),i,run.lines().size()));
        chapter.setText(getString(R.string.crossing_sentence,"Round "+run.number(),i+1,run.lines().size()));
        sentence.setText(run.lines().get(i));
        pad.setText(draft.text());
        pad.setSelection(draft.caret());
        last.setText(i==0 ? "Include punctuation. Mistakes are welcome." :
                "Last   "+feedback(run,i-1));
        last.setTextColor(color(run,i-1));
        score.setText(tally(run));
        typing.startSentence(this::submitSentence);
    }

    private TapCapture capture() {
        return new TapCapture(pad.getText().toString(),pad.getSelectionStart(),draft.segments(),typing.segment());
    }

    private void submitSentence() {
        if (saving || typing==null) return;
        saving=true;
        typing.afterInput(() -> {
            TapCapture data=capture();
            if (data.text().isBlank()) {
                saving=false;
                message("Type a sentence first");
                return;
            }
            int request=generation, step=run.guesses().size();
            Round round=run;
            CrossingFile.IO.execute(() -> {
                try {
                    file.saveSentence(round,step,data,true);
                    runOnUiThread(() -> {
                        if (isDestroyed() || request!=generation) return;
                        round.guesses().add(new GameGuess("sentence",List.of(data.text())));
                        draft=CrossingFile.Draft.EMPTY;
                        if (round.complete()) load(false,false);
                        else nextSentence(true);
                    });
                } catch (IOException | JSONException | RuntimeException e) {
                    runOnUiThread(() -> {
                        if (request!=generation) return;
                        saving=false;
                        message("Couldn’t save this sentence. Check storage and try again.");
                    });
                }
            });
        });
    }

    private void saveDraft() {
        if (typing==null || saving) return;
        TapCapture data=capture();
        if (data.current().actions().isEmpty()) return;
        Round round=run;
        int step=round.guesses().size();
        CrossingFile.IO.execute(() -> {
            try { file.saveSentence(round,step,data,false); }
            catch (IOException | JSONException | RuntimeException e) { message("Couldn’t save the draft."); }
        });
    }

    private void pauseRound() {
        if (typing==null) load(false,false);
        else if (!saving) typing.afterInput(() -> {
            saveDraft();
            load(false,false);
        });
    }

    private void closeEditor() {
        if (typing!=null) typing.close();
        typing=null;
        pad=null;
        connection=null;
    }

    @Override protected void onPause() {
        saveDraft();
        super.onPause();
    }

    @Override protected void onDestroy() {
        closeEditor();
        super.onDestroy();
    }

    private void play() {
        screen(true);
        chapter = text("", 14, TEAL, true);
        add(chapter, 0, 0);
        sentence = text("", 24, INK, true);
        sentence.setLineSpacing(dp(4),1);
        sentence.setMinLines(3);
        sentence.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        add(sentence, 0, 6);
        last = text("", 18, INK, true);
        last.setPadding(dp(13),dp(9),dp(12),dp(9));
        add(last, 0, 6);
        score = text("",14,MUTED,false);
        add(score,0,6);
        LinearLayout row = new LinearLayout(this);
        undo = button("Undo", false, this::undo);
        row.addView(undo, new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0,MATCH_PARENT,1);
        right.leftMargin = dp(12);
        row.addView(button("Skip word", false, () -> accept(null)), right);
        add(row,46,10);
        keys = new KeysView(this, new KeysView.Recorder(this::accept, this::undo));
        page.addView(keys,MATCH_PARENT,WRAP_CONTENT);
        update(false);
    }

    private void failed(int request) {
        runOnUiThread(() -> {
            if (request != generation || isDestroyed()) return;
            message("Couldn’t save that change. Check storage and resume from the last saved word.");
            load(false, false);
        });
    }

    private void accept(Trace trace) {
        if (!playing || run.complete()) return;
        if (trace != null && (trace.samples().size() < 2 || trace.excursion() < .18f)) {
            keys.show("Swipe the whole word in one stroke");
            return;
        }
        Round round = run;
        int index = round.guesses().size(), request = generation;
        Prompt prompt = round.prompts().get(index);
        GameGuess pending = new GameGuess("pending", List.of());
        round.guesses().add(pending);
        update(true);
        CrossingFile.IO.execute(() -> {
            try {
                GameGuess guess = recognize(trace, prompt.before());
                file.append(round, index, trace, guess, profileCount);
                runOnUiThread(() -> {
                    if (isDestroyed() || generation != request || index >= round.guesses().size()
                            || round.guesses().get(index) != pending) return;
                    round.guesses().set(index, guess);
                    if (round.complete() && index == round.prompts().size()-1) load(false, false);
                    else showLast();
                });
            } catch (IOException | JSONException | RuntimeException e) { failed(request); }
        });
    }

    private GameGuess recognize(Trace trace, String before) {
        try {
            return GameGuess.recognize(decoder, trace, before);
        } catch (RuntimeException e) {
            // Preserve the labeled trace even if the model cannot make a prediction.
            return new GameGuess("unavailable", List.of());
        }
    }

    private void undo() {
        if (!playing || run.guesses().isEmpty()) return;
        int index = run.guesses().size()-1, request = generation;
        long id = run.id();
        run.guesses().remove(index);
        CrossingFile.IO.execute(() -> {
            try { file.undo(id, index); }
            catch (IOException | JSONException | RuntimeException e) { failed(request); }
        });
        update(true);
    }

    private String tally(Round run) {
        if (CrossingFile.TAPS.equals(run.game())) {
            int exact=0, total=0, edits=0;
            for (int i=0;i<run.guesses().size();i++) {
                String target=run.lines().get(i);
                int n=TapRoutes.distance(target, run.guesses().get(i).words().get(0));
                if (n==0) exact++;
                edits+=n;
                total+=target.length();
            }
            return total==0 ? "Case doesn’t count" : TapRoutes.accuracy(edits,total)+" accuracy    ·    "+
                    exact+"/"+run.guesses().size()+" exact";
        }
        int first = 0, strip = 0, scored = 0, skipped = 0;
        for (int i=0; i<run.guesses().size(); i++) {
            GameGuess guess = run.guesses().get(i);
            if (guess.route().equals("skip")) { skipped++; continue; }
            if (guess.route().equals("legacy") || guess.route().equals("pending")) continue;
            int place = guess.words().indexOf(run.prompts().get(i).word());
            if (place == 0) first++;
            if (place >= 0) strip++;
            scored++;
        }
        if (scored == 0 && run.complete() && skipped < run.guesses().size())
            return (run.guesses().size()-skipped) + " swipes saved before live scoring";
        if (scored == 0) return "Scores update after each swipe";
        return first + "/" + scored + " first choice    ·    " + strip + "/" + scored + " in top three";
    }

    private int color(Round run, int index) {
        if (index < 0) return MUTED;
        GameGuess guess = run.guesses().get(index);
        if (guess.route().equals("sentence"))
            return run.lines().get(index).equalsIgnoreCase(guess.words().get(0)) ? TEAL : AMBER;
        return switch (guess.route()) {
            case "legacy", "pending", "skip" -> MUTED;
            default -> guess.words().indexOf(run.prompts().get(index).word()) == 0 ? TEAL : AMBER;
        };
    }

    private String feedback(Round run, int i) {
        if (i < 0) return "Your swipe results will appear here";
        GameGuess guess = run.guesses().get(i);
        String word = run.prompts().get(i).word();
        if (guess.route().equals("sentence")) {
            String typed=guess.words().get(0);
            return (typed.equalsIgnoreCase(word) ? "✓   " : "You typed   ") + typed;
        }
        String result = switch (guess.route()) {
            case "skip" -> "skipped";
            case "pending" -> "reading swipe…";
            case "legacy" -> "saved without a guess";
            case "unavailable" -> "saved · recognition unavailable";
            case "nonletter" -> "started off the letters";
            case "tap" -> "tap on " + guess.words().get(0);
            default -> guess.words().isEmpty() ? "no match" : guess.words().get(0);
        };
        int place = guess.words().indexOf(word);
        return place == 0 ? "✓   " + word + "   ·   first choice"
                : word + "   →   " + result + (place > 0 ? "    (#" + (place+1) + ")" : "");
    }

    private void showLast() {
        int i = run.guesses().size()-1;
        last.setText(feedback(run, i));
        int tone = color(run, i);
        last.setTextColor(tone);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(getColor(tone == TEAL ? R.color.success_bg : tone == AMBER ? R.color.warn_bg : R.color.panel));
        last.setBackground(bg);
        score.setText(tally(run));
        List<String> words = i < 0 ? List.of() : run.guesses().get(i).words();
        keys.show(i < 0 ? "Swipe the highlighted word" : "Keep going with the highlighted word",
                words.toArray(new String[0]));
    }

    private void update(boolean animate) {
        progress(animate);
        count.setText(getString(R.string.crossing_progress, title(), run.guesses().size(), run.prompts().size()));
        if (!run.complete()) {
            Prompt prompt = run.prompts().get(run.guesses().size());
            String section = isSky() ? "Flight " + run.number() : Crossing.LEGS[prompt.leg()];
            chapter.setText(getString(R.string.crossing_sentence, section, prompt.line()+1, run.lines().size()));
            SpannableString line = new SpannableString(prompt.text());
            int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
            if (prompt.start() > 0) line.setSpan(new ForegroundColorSpan(getColor(R.color.hint_done)),0,prompt.start(),flags);
            line.setSpan(new BackgroundColorSpan(PURPLE),prompt.start(),prompt.end(),flags);
            line.setSpan(new ForegroundColorSpan(getColor(R.color.on_accent)),prompt.start(),prompt.end(),flags);
            sentence.setText(line);
        }
        undo.setEnabled(!run.guesses().isEmpty());
        undo.setAlpha(undo.isEnabled() ? 1 : .45f);
        showLast();
    }
}
