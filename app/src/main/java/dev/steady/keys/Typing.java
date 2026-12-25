package dev.steady.keys;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.*;
import android.view.*;
import android.view.inputmethod.*;
import dev.steady.keys.core.Board;
import dev.steady.keys.core.TextEdits;
import dev.steady.keys.core.TapRun;
import dev.steady.keys.core.TapProfile;
import dev.steady.keys.core.EditorContext;
import dev.steady.keys.core.EditorContext.Word;
import dev.steady.keys.core.SwipeHistory;
import dev.steady.keys.core.CursorDrag;
import dev.steady.keys.core.DeleteRange;
import dev.steady.keys.core.ShiftState;
import dev.steady.keys.core.Spelling;
import dev.steady.keys.core.CorrectionFeedback;
import dev.steady.keys.core.Outcomes;
import dev.steady.keys.core.Rewrites;
import dev.steady.keys.core.Vocabulary;
import dev.steady.keys.core.Decoder;
import dev.steady.keys.core.SwipeProfile;
import dev.steady.keys.core.Swipe;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Owns one editor session. Only the main thread reads or writes the editor. */
final class Typing implements KeysView.Listener {
    /** {@code addIndex} is the choice that adds a word to My words. */
    private record Offer(EditorContext at, Word word, Swipe stroke, String[] choices, Word joined, int joinIndex,
                         String add, int addIndex) {
        Offer(EditorContext at, Word word, Swipe stroke, String[] choices) {
            this(at,word,stroke,choices,null,-1,null,-1);
        }
    }
    private final SwipeHistory history = new SwipeHistory();
    private volatile int revision;
    private final Runnable inspect = this::inspectWord;
    private boolean active;
    private final Supplier<InputConnection> connection;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
    private final boolean practice;
    private final CrossingFile crossing;
    final EmojiKeyboard view;
    private final KeysView keys;
    private volatile Decoder decoder; // Only the worker may call it, except for germanShare.
    private boolean busy, privateField, unavailable;
    private int generation, action;
    private Offer offer;
    private final TextEdits.Pending edits = new TextEdits.Pending();
    private EditorContext pendingI, confirmed;
    private final TapRun run = new TapRun();
    private final TypingProfile learning;
    private final WordLog words;
    private final Outcomes outcomes;
    private final Rewrites rewrites = new Rewrites();
    private String addable; // A word near the caret to offer for My words.
    private boolean counted; // Whether showing that offer has been counted.
    private boolean allowReplay;
    // Whether this editor allows what is typed in it to teach anything. False for passwords, email
    // and web addresses, and for a field that asks for no personalized learning.
    private boolean personalized;
    private Runnable submitSentence;
    private final EditorMotion motion = new EditorMotion();
    private Erase erase;
    private Board automaticLayout;
    private String caption;
    private boolean restrictedDefault, secure;
    private boolean webDefault, web; // An address bar: swipes and suggestions, but nothing changes by itself.
    private String idle = "";

    Typing(Context context, Supplier<InputConnection> connection, Runnable switchKeyboard, boolean practice) {
        this.connection = connection;
        this.practice = practice;
        crossing = new CrossingFile(context);
        learning = TypingProfile.of(context);
        words = WordLog.of(context);
        outcomes = new Outcomes(learning, words);
        keys = new KeysView(context, this, practice);
        AssetManager assets = context.getAssets();
        worker.execute(() -> {
            try {
                Decoder loaded = new Decoder(assets::open);
                loaded.prepare("");
                decoder = loaded;
            } catch (IOException ex) {
                main.post(() -> {
                    unavailable = true;
                    clearStrip();
                });
            }
        });
        view = new EmojiKeyboard(context, keys, this::commitKey, switchKeyboard, this::capsChanged, this::applyLayout, this::enqueue);
    }

    void start(Board layout, boolean restricted, int action, String caption) {
        start(layout, restricted, action, caption, false, -1, -1, true, false);
    }

    void start(Board layout, boolean restricted, int action, String caption, boolean secure, int start, int end, boolean allowReplay,
               boolean web) {
        this.allowReplay=allowReplay && !secure && !restricted;
        this.personalized=allowReplay && !secure && !restricted;
        automaticLayout = layout;
        restrictedDefault = restricted;
        webDefault = web;
        this.secure = secure;
        this.action = action;
        this.caption = caption;
        motion.selection(start,end);
        applyLayout(null);
    }

    void startSentence(Runnable submit) {
        start(Board.LETTERS,false,EditorInfo.IME_ACTION_NEXT,"Next",false,-1,-1,false,false);
        submitSentence=submit;
        keys.log.startSentence();
        keys.configure(Board.LETTERS,false,"Next",false);
        view.reset(false,false);
        refreshCaps();
        selectionChanged();
    }

    void afterInput(Runnable callback) { enqueue(callback); }

    TapCapture.Segment segment() {
        return new TapCapture.Segment(keys.columnPixels(),keys.rowPixels(),
                KeyboardSettings.correction(keys.getContext()),keys.log.sentence());
    }

    private void applyLayout(Board override) {
        finish();
        active = true;
        Board layout = override == null ? automaticLayout : override;
        web = webDefault && override == null;
        boolean restricted = secure || (override == null ? restrictedDefault && !web : override != Board.LETTERS);
        boolean button = restrictedDefault || override != null;
        privateField = restricted;
        if (!restricted) {
            refreshWords();
            refreshTapProfile();
            CrossingFile.IO.execute(crossing::profile);
        }
        idle = practice ? "Swipe a word or tap to type" : restricted ? "Tap only" : "";
        keys.log.allowed = allowReplay && !restricted && !button;
        keys.log.sync(keys.getContext());
        keys.configure(layout, !restricted, caption, button);
        view.reset(!restricted, button);
        clearStrip();
        refreshCaps();
        selectionChanged();
    }

    private void capsChanged() {
        refreshCaps();
        if (offer != null && offer.word.value().isEmpty()) {
            clearStrip();
            selectionChanged();
        }
    }

    private boolean capsEnabled() {
        return !privateField && !web && KeyboardSettings.sentenceCaps(keys.getContext());
    }

    private boolean sentenceStart(InputConnection ic) {
        if (ic == null || !capsEnabled()) return false;
        CharSequence before = ic.getTextBeforeCursor(64, 0);
        return before != null && ShiftState.sentenceStart(before, false);
    }

    void refreshCaps() {
        keys.setAutomatic(sentenceStart(connection.get()));
    }

    void refreshTapProfile() {
        if (privateField || !active) return;
        // Game rounds and ordinary typing describe the same thumbs, so they share one fit.
        TapProfile.Builder typed=learning.taps();
        Future<TapProfile> fitted=CrossingFile.IO.submit(() -> {
            if (!crossing.tapsEnabled()) return TapProfile.GENERIC;
            TapProfile.Builder games=crossing.tapBuilder();
            if (games!=null) typed.merge(games);
            return typed.build();
        });
        worker.execute(() -> {
            if (decoder==null) return;
            try { decoder.setTapProfile(fitted.get()); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            catch (ExecutionException ex) { decoder.setTapProfile(TapProfile.GENERIC); }
        });
    }

    /** Lets the last word teach something. Call before the editor applies the next input. */
    private void settle(EditorContext at, boolean deletes) {
        outcomes.next(at, deletes);
        learning.flush();
        words.flush();
    }

    /** Remembers which word is about to go, in case another takes its place. */
    private void deleting(EditorContext at) {
        if (personalized && words.enabled()) rewrites.deleting(at, edits.active(), w -> history.get(at, w) != null);
    }

    /** Call with the caret right behind a new word. */
    private void replaced(EditorContext at) {
        Rewrites.Rewrite r = rewrites.finished(at);
        if (r == null) return;
        words.fixed(r.swiped() ? Vocabulary.How.SWIPE_RETYPED : Vocabulary.How.RETYPED, r.got(), r.wanted());
        words.flush();
    }

    /** Picking what Space would have applied anyway is no mistake. */
    private void picked(Offer choice, Word word, String selected, TapRun.Touches points) {
        int level = KeyboardSettings.correction(keys.getContext());
        CorrectionFeedback feedback = learning.feedback();
        worker.execute(() -> {
            var space = TapRun.decide(decoder, choice.at, choice.word, choice.joined, level, points, true, feedback);
            if (space.word() == word && selected.equalsIgnoreCase(space.candidate())) return;
            main.post(() -> {
                words.fixed(Vocabulary.How.PICKED, word.value(), selected);
                words.flush();
            });
        });
    }

    private void offerToAdd(String word) {
        addable = word;
        counted = false;
    }

    void refreshWords() {
        Set<String> words = MyWords.read(view.getContext());
        worker.execute(() -> { if (decoder != null) decoder.setPersonalWords(words); });
    }

    void resumeReplay() {
        if (!active) return;
        keys.log.sync(keys.getContext());
        view.reset(!privateField, restrictedDefault);
    }

    void stopReplay() {
        if (keys.log.armed) {
            keys.log.stop();
            view.reset(!privateField, restrictedDefault);
        }
    }

    void finish() {
        endDelete(false);
        submitSentence=null;
        generation++;
        busy = false;
        pending.clear();
        active = false;
        pendingI = null;
        confirmed = null;
        motion.finish();
        outcomes.clear();
        rewrites.clear();
        addable = null;
        learning.flush();
        words.flush();
        keys.log.stop();
        keys.log.allowed=false;
        run.clear();
        history.clear();
        edits.clear();
        cancelSuggestions();
        view.reset(false, false);
        keys.show("");
        worker.execute(() -> { if (decoder != null) decoder.clearContext(); });
    }

    void close() {
        finish();
        worker.shutdown();
    }

    private void cancelSuggestions() {
        main.removeCallbacks(inspect);
        revision++;
        offer = null;
    }

    private void clearStrip() {
        cancelSuggestions();
        keys.show(unavailable ? "Swipe unavailable · tap to type" : idle);
    }

    /** Clearing the words on every key and drawing the next ones a moment later would make the strip flicker. */
    private void holdStrip() {
        cancelSuggestions();
        if (!keys.hold()) clearStrip();
    }

    // Serialize taps behind a pending gesture so rapid typing preserves order.
    private void enqueue(Runnable action) {
        if (busy) pending.add(action);
        else action.run();
    }

    private EditorContext cursor(InputConnection ic) {
        return privateField ? null : editingWindow(ic);
    }

    // Browsers complete an address behind the caret, at any moment. That is not text to work with.
    private EditorContext editingWindow(InputConnection ic) { return editingWindow(ic, web ? 0 : 128); }

    private EditorContext editingWindow(InputConnection ic, int after) {
        if (secure || ic == null) return null;
        SurroundingText text = ic.getSurroundingText(256, after, 0);
        if (text == null) return null;
        int a = Math.min(text.getSelectionStart(), text.getSelectionEnd());
        int b = Math.max(text.getSelectionStart(), text.getSelectionEnd());
        CharSequence s = text.getText();
        if (a < 0 || b > s.length() || b-a > 128) return null;
        return new EditorContext(s.toString(), text.getOffset(), a, b);
    }

    void selectionChanged(int start, int end) {
        motion.selection(start,end);
        selectionChanged();
    }

    void selectionChanged() {
        if (privateField || !active) return;
        main.removeCallbacks(inspect);
        if (erase != null) return; // These updates come from the highlight.
        // Keep next-word predictions from flashing between repeated deletions.
        // The game owns a synchronous local editor. Start ranking on the next
        // loop turn instead of waiting for a host app to confirm selection.
        main.postDelayed(inspect, keys.repeatingDelete() ? 270 : submitSentence!=null ? 0 : 65);
    }

    private void inspectWord() {
        if (busy || privateField || !active) return;
        InputConnection ic = connection.get();
        EditorContext at = cursor(ic);
        edits.verify(at);
        run.verify(at);
        if (pendingI != null && !pendingI.equals(at)) pendingI = null;
        if (at == null) { clearStrip(); return; }
        keys.setAutomatic(capsEnabled() && ShiftState.sentenceStart(at.before(), false));
        if (offer != null && offer.at.equals(at)) return;
        holdStrip();
        history.verify(at);
        if (!at.equals(confirmed)) confirmed = null;
        boolean next = at.collapsed() && (at.end() == at.text().length() ||
                Character.isWhitespace(at.text().charAt(at.end()))) &&
                (confirmed != null || at.start() == 0 || Character.isWhitespace(at.text().charAt(at.start()-1)) ||
                        ".!?,:;".indexOf(at.text().charAt(at.start()-1)) >= 0);
        Word typed = run.word(at);
        Word word = next ? new Word(at.start(),at.start(),"") :
                typed!=null && typed.value().contains(".") ? typed : at.word();
        if (word == null) { clearStrip(); return; }
        boolean capitalize = next && capsEnabled() && ShiftState.sentenceStart(at.before(),true);
        Swipe saved = next ? null : history.get(at, word);
        Word pair = next || saved!=null ? null : run.pair(at);
        var points=run.touches(word,pair);
        String left = at.text().substring(0, word.from());
        boolean sentence = capsEnabled() && ShiftState.sentenceStart(left, true);
        String right = at.text().substring(word.to());
        if (addable != null && !Vocabulary.near(at, addable)) addable = null;
        String add = words.enabled() ? addable : null;
        int request = revision;
        worker.execute(() -> {
            if (request != revision) return;
            if (decoder == null) {
                main.post(() -> { if (request == revision) clearStrip(); });
                return;
            }
            String[] found;
            int joinIndex=-1;
            if (next) {
                found = decoder.nextWords(left, () -> request != revision);
                for (int i=0; i<found.length; i++)
                    found[i] = ShiftState.applyWord(found[i], ShiftState.Mode.AUTO, capitalize);
            } else if (saved != null) {
                var choices = decoder.revisit(saved, left, right, () -> revision != request);
                // A noun has its own capital, which says nothing about the other choices.
                boolean noun = !sentence && choices.stream().anyMatch(c -> c.word().equals(word.value()));
                found = choices.stream().map(c -> noun ? ShiftState.applyWord(c.word(), ShiftState.Mode.AUTO, false) :
                        word.matchCase(c.word())).toArray(String[]::new);
            } else {
                var ordinary=decoder.rankTaps(word.value(),left,points.tail());
                List<String> slots=new ArrayList<>();
                for (String w:ordinary.choices()) if (!slots.contains(word.matchCase(w))) slots.add(word.matchCase(w));
                if (pair!=null) {
                    var join=decoder.rankTaps(pair.value(),at.text().substring(0,pair.from()),points.pair());
                    if (!join.choices().isEmpty()) {
                        joinIndex=join.minimumLevel()<=3 ? 0 : Math.min(2,slots.size());
                        slots.add(joinIndex,pair.matchCase(join.choices().get(0)));
                    }
                }
                found=slots.stream().limit(3).toArray(String[]::new);
            }
            List<String> shown=new ArrayList<>(Arrays.asList(distinct(found)));
            int merge=joinIndex, extra=add!=null && joinIndex<2 && decoder.unknown(add) ? Math.min(2,shown.size()) : -1;
            if (extra>=0) {
                if (shown.size()>2) shown.remove(2);
                shown.add("+ "+add);
            }
            String[] alternatives=shown.toArray(new String[0]);
            main.post(() -> {
                if (request != revision) return;
                if (alternatives.length == 0 || connection.get() != ic || !at.equals(cursor(ic))) clearStrip();
                else {
                    offer = new Offer(at, word, saved, alternatives,pair,merge,add,extra);
                    if (extra>=0 && !counted) {
                        words.offered(add);
                        counted=true;
                    }
                    keys.show("", alternatives);
                }
            });
        });
    }

    /** Forms that only differ in case become the same word at the start of a sentence. */
    private static String[] distinct(String[] words) { return new LinkedHashSet<>(Arrays.asList(words)).toArray(new String[0]); }

    @Override public void startStroke() {
        if (busy || privateField || view.currentQuery() != null) return;
        EditorContext at = cursor(connection.get());
        edits.clear();
        cancelSuggestions();
        if (at != null) worker.execute(() -> { if (decoder != null) decoder.prepare(at.before()); });
    }

    @Override public void swipe(Swipe stroke, ShiftState.Mode mode) {
        if (privateField) return;
        ReplayLog.Action trace=keys.actionRecord;
        EmojiKeyboard.Query query = view.currentQuery();
        enqueue(() -> {
            // Bind the destination on lift. A closed or replaced search can
            // discard a result, but can never redirect it to the editor.
            if (query != null && !view.inSearch(query.session())) return;
            EmojiKeyboard.Query search = query == null ? null : view.currentQuery();
            InputConnection ic = search == null ? connection.get() : null;
            if (ic == null && search == null) return;
            EditorContext at = cursor(ic);
            String left = search != null ? search.before() : at == null ? "" : at.before();
            int token = generation;
            busy = true;
            if (search == null) {
                keys.log.target(trace);
                run.clear();
                cancelSuggestions();
                keys.show("…");
            }
            Future<SwipeProfile> profile = CrossingFile.IO.submit(crossing::profile);
            worker.execute(() -> {
                if (decoder != null) decoder.setProfile(awaitProfile(profile));
                List<Decoder.Choice> result = decoder == null ? List.of() : decoder.decode(stroke, left, true);
                main.post(() -> {
                    if (generation != token) return;
                    if (search != null) view.insertQuery(search, result);
                    else if (connection.get() == ic && Objects.equals(at, cursor(ic))) {
                        if (trace!=null) {
                            trace.label=result.isEmpty() ? "Swipe  ·  No match" : "Swipe  ·  "+result.get(0).word();
                            trace.choices=result.stream().map(Decoder.Choice::word).toArray(String[]::new);
                        }
                        if (result.isEmpty()) keys.show(unavailable ?
                                "Swipe unavailable · tap to type" : "No match · try again");
                        else insert(ic, at, result, mode, stroke);
                    } else clearStrip();
                    drain();
                });
            });
        });
    }

    private void drain() {
        busy=false;
        while (!busy && !pending.isEmpty()) pending.removeFirst().run();
    }

    private static SwipeProfile awaitProfile(Future<SwipeProfile> profile) {
        try {
            return profile.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException ignored) {
            // A failed calibration read must leave regular swipe typing usable.
        }
        return SwipeProfile.GENERIC;
    }

    private void insert(InputConnection ic, EditorContext at, List<Decoder.Choice> result, ShiftState.Mode mode, Swipe stroke) {
        boolean capitalize = capsEnabled() && ShiftState.sentenceStart(at == null ? "" : at.before(), true);
        String prefix = prefix(at);
        String[] choices = new String[result.size()];
        for (int i = 0; i < choices.length; i++) {
            choices[i] = ShiftState.applyWord(result.get(i).word(), mode, capitalize);
        }
        choices = distinct(choices);
        settle(at,false);
        // The successful swipe supplies its own word boundary. Undo still
        // removes only that swipe and its space.
        if (!prefix.isEmpty()) finishPronoun(ic, at);
        else pendingI = null;
        if (ic.commitText(prefix + choices[0], 1)) {
            keys.setAutomatic(false);
            keys.log.edit(0,0,prefix+choices[0]);
            if (at != null) history.edit(at.absolute(at.start()), at.absolute(at.end()), prefix.length()+choices[0].length());
            EditorContext after = cursor(ic);
            edits.swiped(after, prefix + choices[0], "");
            if (edits.active()) {
                int from = after.start() - choices[0].length();
                Word word = new Word(from, after.start(), choices[0]);
                history.remember(after.absolute(from), choices[0], stroke);
                offer = new Offer(after, word, stroke, choices);
                replaced(after);
                keys.show("", choices);
                return;
            }
        }
        clearStrip();
    }

    private String prefix(EditorContext at) { return web ? TextEdits.webPrefix(at) : TextEdits.prefix(at); }

    @Override public void choose(int index) {
        InputConnection ic = connection.get();
        keys.log.target(keys.actionRecord);
        Offer choice = offer;
        if (choice == null || index < 0 || index >= choice.choices.length || !choice.at.equals(cursor(ic))) {
            clearStrip();
            return;
        }
        if (index == choice.addIndex) {
            boolean added = MyWords.add(keys.getContext(), choice.add);
            if (added) words.added(choice.add);
            addable = null;
            refreshWords();
            clearStrip();
            keys.show(added ? "Added " + choice.add + " to My words" : "My words is full");
            return;
        }
        holdStrip();
        settle(choice.at,false);
        pendingI = null;
        edits.clear();
        var points = run.touches(choice.word, choice.joined);
        run.clear();
        Word word = index==choice.joinIndex ? choice.joined : choice.word;
        String selected = choice.choices[index];
        if (word.value().isEmpty()) {
            if (!literal(ic, prefix(choice.at) + selected)) { clearStrip(); return; }
        } else if (!word.value().equals(selected)) {
            rewrites.picking(choice.at, word);
            if (personalized && words.enabled()) {
                if (choice.stroke != null) {
                    words.fixed(Vocabulary.How.SWIPE_PICKED, word.value(), selected);
                    words.flush();
                } else if (!Vocabulary.completes(word.value(), selected)) picked(choice, word, selected, points);
            }
            replace(ic, choice.at, word.from(), word.to(), selected, choice.stroke);
        }
        EditorContext after = cursor(ic);
        if (after != null && after.before().endsWith(selected)) {
            confirmed = after;
            replaced(after);
            // The word is finished, so the next letter starts another one.
            edits.prediction(after);
        }
        selectionChanged();
    }

    private void replace(InputConnection ic, EditorContext at, int from, int to, String replacement, Swipe stroke) {
        int start = at.absolute(from), end = at.absolute(to);
        ic.beginBatchEdit();
        try {
            if (start >= 0) {
                if (!ic.setSelection(start, end)) return;
            } else if (at.collapsed()) {
                if (!ic.deleteSurroundingText(at.start()-from, to-at.end())) return;
            } else if (from != at.start() || to != at.end()) return;
            if (!ic.commitText(replacement, 1)) return;
            keys.log.edit(at.start()-from,to-at.end(),replacement);
            history.edit(start, end, replacement.length());
            history.remember(start, replacement, stroke);
        } finally { ic.endBatchEdit(); }
    }

    // Keep the tap literal until a separator arrives. Never scan back through
    // old text or change an i after a cursor move or an editor-side edit.
    private void finishPronoun(InputConnection ic, EditorContext at) {
        EditorContext typed = pendingI;
        pendingI = null;
        if (typed != null && typed.equals(at))
            replace(ic, at, at.start()-1, at.start(), "I", null);
    }

    private boolean literal(InputConnection ic, String value) {
        EditorContext at = history.isEmpty() && !edits.active() ? null : cursor(ic);
        value = edits.tap(at, value);
        if (!ic.commitText(value, 1)) return false;
        keys.log.edit(0,0,value);
        if (at != null) history.edit(at.absolute(at.start()), at.absolute(at.end()), value.length());
        return true;
    }

    private static void keyEvent(InputConnection ic, int code) {
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    @Override public void tap(String key, ShiftState.Mode mode, Board.Point point) {
        EmojiKeyboard.Query query = view.currentQuery();
        if (query != null) {
            enqueue(() -> { if (view.inSearch(query.session())) view.consume(key); });
            return;
        }
        if (submitSentence!=null && Board.ENTER.equals(key)) {
            submitSentence.run();
            return;
        }
        if (view.consume(key)) return;
        ReplayLog.Action trace=Board.DELETE_WORD.equals(key) ? keys.log.current() : keys.actionRecord;
        // An umlaut or ß from a long press belongs to the word. Its case is already final.
        boolean held = Spelling.alternate(key);
        if (held || key.length() == 1 && key.charAt(0) >= 'a' && key.charAt(0) <= 'z') {
            enqueue(() -> {
                InputConnection ic = connection.get();
                if (ic == null) return;
                keys.log.target(trace);
                pendingI = null;
                String value = held ? key : ShiftState.apply(key, mode, mode == ShiftState.Mode.AUTO && sentenceStart(ic));
                EditorContext before=cursor(ic);
                settle(before,false);
                if (literal(ic,value) && !privateField) {
                    EditorContext after=cursor(ic);
                    run.tapped(before,after,value,point);
                    if (mode==ShiftState.Mode.AUTO && value.equals("i") && after!=null && after.isolatedI() && !web && !german(before))
                        pendingI=after;
                }
                keys.setAutomatic(false);
                holdStrip();
                selectionChanged();
            });
        } else commitKey(key,trace,point);
    }

    /** "i" is only a pronoun in English. A missing capital there is worse than an extra one in German. */
    private boolean german(EditorContext at) {
        Decoder d=decoder;
        return d!=null && at!=null && d.germanShare(at.before())>.8f;
    }

    @Override public void beginCursor() {
        motion.begin(keys.getContext(), connection.get(), secure);
    }

    @Override public void endCursor() { motion.finish(); }

    @Override public void cursor(CursorDrag.Direction direction, int count) {
        ReplayLog.Action trace=keys.log.current();
        enqueue(() -> {
            keys.log.target(trace);
            InputConnection ic = connection.get();
            if (ic == null) return;
            pendingI = confirmed = null;
            run.clear();
            edits.clear();
            clearStrip();
            EditorContext before=editingWindow(ic,128);
            motion.move(ic,before,direction,count);
            if (trace!=null && before!=null && before.offset()>=0) {
                EditorContext after=cursor(ic);
                if (after!=null && after.offset()>=0)
                    keys.log.move(after.absolute(after.start())-before.absolute(before.start()));
            }
            selectionChanged();
        });
    }

    /** One slide on backspace. The editor keeps its text until the finger lifts. */
    private static final class Erase {
        final ReplayLog.Action trace;
        DeleteRange range; // Null until read, and again once the slide is over.
        int wanted, shown;
        Erase(ReplayLog.Action trace) { this.trace=trace; }
    }

    /** Text around the selection, however long, with a document offset or not at all. */
    private EditorContext located(InputConnection ic) {
        if (secure || ic == null) return null;
        // A saved replay accepts deletions of up to 1024 units.
        SurroundingText text = ic.getSurroundingText(1024, 0, 0);
        if (text == null) return null;
        int a = Math.min(text.getSelectionStart(), text.getSelectionEnd());
        int b = Math.max(text.getSelectionStart(), text.getSelectionEnd());
        String s = text.getText().toString();
        if (a < 0 || b > s.length()) return null;
        int offset = text.getOffset();
        if (offset < 0) {
            // Some editors only report positions with the extracted text.
            ExtractedText all = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (all == null || all.text == null || all.selectionStart < 0 || all.startOffset < 0) return null;
            int from = Math.min(all.selectionStart, all.selectionEnd) - a;
            if (from < 0 || Math.abs(all.selectionEnd-all.selectionStart) != b-a ||
                    !all.text.toString().startsWith(s, from)) return null;
            offset = all.startOffset + from;
        }
        return new EditorContext(s, offset, a, b);
    }

    @Override public boolean beginDelete() {
        if (secure || view.currentQuery() != null) return false;
        Erase e = new Erase(keys.log.current());
        if (!busy) {
            e.range = DeleteRange.of(located(connection.get()));
            if (e.range == null) return false;
        } else enqueue(() -> {
            if (erase == e || e.wanted > 0) e.range = DeleteRange.of(located(connection.get()));
        });
        erase = e;
        // The taps and swipes behind the caret stay valid until something is deleted.
        enqueue(() -> {
            if (erase != e) return;
            keys.log.target(e.trace);
            cancelSuggestions();
            keys.show("Release to delete");
        });
        return true;
    }

    @Override public void selectWords(int count) {
        Erase e = erase;
        if (e == null || e.wanted == count) return;
        e.wanted = count;
        enqueue(() -> {
            if (!highlight(e)) return;
            keys.show(e.shown == 0 ? "Slide left to delete words" : "Release to delete");
            keys.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
        });
    }

    private boolean highlight(Erase e) {
        if (e.range == null) return false;
        int words = e.range.clamp(e.wanted);
        if (words == e.shown) return false;
        InputConnection ic = connection.get();
        // Leave the editor alone if the text or caret changed under the finger.
        if (!e.range.shown(located(ic), e.shown) || !ic.setSelection(e.range.from(words), e.range.to())) {
            e.range = null;
            clearStrip();
            return false;
        }
        e.shown = words;
        return true;
    }

    @Override public void endDelete(boolean lifted) {
        Erase e = erase;
        if (e == null) return;
        if (!lifted) {
            e.wanted = 0;
            highlight(e);
            over(e);
            clearStrip();
            selectionChanged();
        } else enqueue(() -> {
            DeleteRange range = e.range;
            int words = e.shown;
            InputConnection ic = connection.get();
            if (range != null && words > 0 && range.shown(located(ic), words)) {
                keys.log.target(e.trace);
                settle(null,true);
                if (words == 1) {
                    EditorContext all = located(ic);
                    if (all != null) deleting(new EditorContext(all.text(), all.offset(), all.end(), all.end()));
                } else rewrites.deletingMore();
                pendingI = confirmed = null;
                run.clear();
                edits.clear();
                // One edit, so the editor's own undo brings everything back at once.
                if (ic.commitText("",1)) {
                    keys.log.edit(range.before(words),0,"");
                    history.edit(range.from(words),range.to(),0);
                }
            }
            over(e);
            edited();
        });
    }

    private void over(Erase e) {
        e.range = null;
        if (erase == e) erase = null;
    }

    private void backspace(InputConnection ic, boolean byWord) {
        EditorContext at = byWord || edits.active() || keys.log.armed ? editingWindow(ic) : null;
        TextEdits.Range range = edits.backspace(at, byWord);
        if (range != null) {
            if (range.from() == range.to()) return;
            if (!byWord) replace(ic, at, range.from(), range.to(), "", null);
            else if (!at.collapsed()) literal(ic, "");
            else if (ic.deleteSurroundingText(at.start()-range.from(),0)) {
                keys.log.edit(at.start()-range.from(),0,"");
                history.edit(at.absolute(range.from()),at.absolute(at.start()),0);
            }
        } else if (byWord) {
            // The host handles word deletion when the editor hides its text.
            long now = SystemClock.uptimeMillis();
            for (int action : new int[]{KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP})
                ic.sendKeyEvent(new KeyEvent(now,now,action,KeyEvent.KEYCODE_DEL,0,KeyEvent.META_CTRL_ON));
        } else {
            if (keys.log.armed && at!=null && at.collapsed()) {
                int start=TextEdits.move(at.text(),at.start(),at.end(),CursorDrag.Direction.LEFT,1);
                keys.log.edit(at.start()-start,0,"");
            }
            keyEvent(ic, KeyEvent.KEYCODE_DEL);
        }
    }

    private void commitKey(String key) { commitKey(key,null,null); }

    private void commitKey(String key, ReplayLog.Action trace,Board.Point point) {
        enqueue(() -> {
            InputConnection ic=connection.get();
            if (ic==null) return;
            keys.log.target(trace);
            boolean deleted=Board.DELETE.equals(key);
            boolean separator=key.length()==1 && " .!?;:,".contains(key);
            EditorContext at=separator || "'’".contains(key) || run.canUndo() || deleted && run.active() ? cursor(ic) : null;
            if (deleted) {
                Word undo=run.undo(at);
                if (undo!=null) {
                    replace(ic,at,undo.from(),undo.to(),undo.value(),null);
                    if (trace!=null) trace.label="Undo correction";
                    run.undone(cursor(ic));
                    outcomes.undone();
                    if (personalized) offerToAdd(undo.value());
                    edited();
                    return;
                }
            }
            TapRun.Again again=separator && !privateField ? run.again(at,key) : null;
            if (again!=null) {
                outcomes.reapplied();
                learning.flush();
                replace(ic,at,again.word().from(),again.word().to(),again.result()+key,null);
                run.corrected(cursor(ic),again.word().value(),again.result()+key,point);
                if (trace!=null) trace.label=again.word().value()+" → "+again.result();
                edited();
                return;
            }
            if (deleted || Board.DELETE_WORD.equals(key)) deleting(at!=null ? at : cursor(ic));
            else if (Board.ENTER.equals(key) && rewrites.waiting()) replaced(at!=null ? at : cursor(ic));
            if (outcomes.waiting()) settle(at!=null ? at : cursor(ic),deleted || Board.DELETE_WORD.equals(key));
            if (pendingI!=null) {
                if (Board.ENTER.equals(key) || EditorContext.endsPronoun(key.codePointAt(0)))
                    finishPronoun(ic,cursor(ic));
                else pendingI=null;
            }
            Word word=separator ? run.word(at) : null;
            Word pair=separator ? run.pair(at) : null;
            int level=word==null && pair==null ? 0 : KeyboardSettings.correction(keys.getContext());
            if (level>0 && !privateField && !restrictedDefault && (word==null || !word.value().endsWith("'"))) {
                correct(ic,at,word,pair,key,level,trace,point);
                return;
            }
            boolean part=key.equals(" ") || key.equals(".") || key.equals("'") || key.equals("’");
            // Edits to swipes and selections go through other paths and end the run.
            if (deleted && at!=null && at.collapsed() && !edits.active()) run.deleted(at);
            else if (!part) run.clear();
            switch (key) {
                case Board.DELETE_WORD, Board.DELETE -> backspace(ic,Board.DELETE_WORD.equals(key));
                case Board.ENTER -> {
                    edits.clear();
                    if (action==EditorInfo.IME_ACTION_NONE || action==EditorInfo.IME_ACTION_UNSPECIFIED ||
                            !ic.performEditorAction(action)) literal(ic,"\n");
                }
                default -> {
                    boolean typed=literal(ic,key);
                    if (typed && separator && rewrites.waiting()) replaced(cursor(ic));
                    if (typed && part && !privateField) {
                        EditorContext after=cursor(ic);
                        if (key.equals(".") && at!=null && (at.equals(confirmed) ||
                                offer!=null && offer.stroke!=null && at.equals(offer.at)) &&
                                at.word()!=null && at.word().to()==at.start())
                            run.periodAfter(after,at.word().value(),point);
                        else run.tapped(at,after,key,point);
                    }
                }
            }
            edited();
        });
    }

    private void edited() {
        holdStrip();
        refreshCaps();
        selectionChanged();
    }

    // Decode on the same worker as swipes, including when space arrives before the strip.
    private void correct(InputConnection ic, EditorContext at, Word tail, Word pair, String separator,
                         int level, ReplayLog.Action trace, Board.Point point) {
        var points=run.touches(tail,pair);
        CorrectionFeedback feedback=learning.feedback();
        int token=generation;
        busy=true;
        cancelSuggestions();
        worker.execute(() -> {
            var decision=TapRun.decide(decoder,at,tail,pair,level,points,separator.equals(" "),feedback);
            Word word=decision.word();
            String candidate=decision.candidate();
            boolean unknown=candidate==null && decoder!=null && word!=null && decoder.unknown(word.value());
            main.post(() -> {
                if (token!=generation) return;
                if (ic==connection.get() && at.equals(cursor(ic))) {
                    Board.Point[] touched=word==null ? null : word==pair ? points.pair() : points.tail();
                    if (candidate!=null) {
                        String result=word.matchCase(candidate);
                        replace(ic,at,word.from(),word.to(),result+separator,null);
                        run.corrected(cursor(ic),word.value(),result+separator,point);
                        if (personalized) outcomes.finished(decision.kind(),result,word.value(),touched,cursor(ic));
                        if (trace!=null) {
                            trace.label=word.value()+" → "+result;
                            trace.choices=decision.ranked().choices().toArray(new String[0]);
                        }
                    } else {
                        literal(ic,separator);
                        // Nothing was changed, so the keys that were pressed are the keys that were meant.
                        if (unknown && personalized) {
                            boolean first=ShiftState.sentenceStart(at.text().substring(0,word.from()),true);
                            outcomes.unknown(word.value(),touched,first,cursor(ic));
                            String due=words.due(word.value());
                            if (due!=null) offerToAdd(due);
                        } else if (word!=null && personalized) outcomes.finished(null,word.value(),word.value(),touched,cursor(ic));
                        if (separator.equals(".") || separator.equals(" ")) run.tapped(at,cursor(ic),separator,point);
                        else run.clear();
                    }
                    if (rewrites.waiting()) replaced(cursor(ic));
                } else run.clear();
                edited();
                drain();
            });
        });
    }
}
