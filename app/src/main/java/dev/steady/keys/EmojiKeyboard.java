package dev.steady.keys;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import dev.steady.keys.core.Board;
import dev.steady.keys.core.Decoder;
import dev.steady.keys.core.TextEdits;
import dev.steady.keys.core.EditorContext;
import dev.steady.keys.core.CursorDrag;
import dev.steady.keys.core.EmojiIndex;
import dev.steady.keys.core.EmojiIndex.Entry;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The emoji query is local UI state. There is no second editor or input connection. */
@SuppressLint("ViewConstructor")
final class EmojiKeyboard extends LinearLayout {
    private final int BG, ACCENT, INK, MUTED;
    private static final String[] ICONS = {"🙂","👋","🐻","🍎","🚙","⚽","💡","🔣","🏁"};
    private static final String[] GROUPS = {"Smileys and emotions","People and body","Animals and nature",
            "Food and drink","Travel and places","Activities","Objects","Symbols","Flags"};
    private final KeysView keys;
    private final Consumer<String> commit;
    private final FrameLayout deck;
    private final ImageButton gear, layoutButton;
    private final LinearLayout layouts;
    private final Consumer<Board> chooseLayout;
    private boolean showLayoutButton;
    private int session;
    private final ScrollView settings, capture;
    private final SeekBar strength;
    private final TextView save, explanation;
    private final TextView[] lengths=new TextView[3];
    private final Switch arm;
    private final ImageButton snapshot;
    private final View flash;
    private final Consumer<Runnable> afterInput;
    private static final String[] LEVELS={"Off","Careful","Balanced","Bold"};
    private final Switch sentenceCaps;
    private final View developer;
    private final LinearLayout picker, tabs, results, searchBar;
    private final HorizontalScrollView previews;
    private final TextView searchButton, queryText, clear, empty;
    private final GridView grid;
    private final Cells adapter = new Cells();
    private EmojiIndex index;
    private static volatile EmojiIndex catalog;
    private int category;
    private boolean searching, allowed, failed;
    private String query = "";
    private int caret;
    private final TextEdits.Pending queryEdits = new TextEdits.Pending();
    private List<Entry> matches = List.of();

    EmojiKeyboard(Context context, KeysView keys, Consumer<String> commit, Runnable switchKeyboard,
                  Runnable capsChanged, Consumer<Board> chooseLayout, Consumer<Runnable> afterInput) {
        super(context);
        BG = context.getColor(R.color.panel);
        ACCENT = context.getColor(R.color.key_accent);
        INK = context.getColor(R.color.key_ink);
        MUTED = context.getColor(R.color.key_secondary);
        this.keys = keys;
        this.afterInput = afterInput;
        this.commit = commit;
        this.chooseLayout = chooseLayout;
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setBackgroundColor(BG);

        searchBar = row();
        searchBar.addView(action("‹", "Back to emoji", () -> browse(category)), dp(44), MATCH_PARENT);
        queryText = new QueryView(context);
        queryText.setPadding(dp(12),0,dp(12),0);
        queryText.setBackground(surface(context.getColor(R.color.key_surface)));
        searchBar.addView(queryText, expand());
        clear = action("×", "Clear search", () -> { session++; clearQuery(); update(); });
        searchBar.addView(clear, dp(42), MATCH_PARENT);
        searchBar.addView(action("ABC", "Return to typing", this::close), dp(56), MATCH_PARENT);
        searchBar.setPadding(0, dp(5), dp(4), dp(3));
        addView(searchBar, MATCH_PARENT, dp(48));

        deck = new FrameLayout(context);
        addView(deck, MATCH_PARENT, keys.desiredHeight());
        deck.addView(keys, MATCH_PARENT, MATCH_PARENT);
        gear = new ImageButton(context);
        gear.setImageResource(R.drawable.gear);
        gear.setBackgroundColor(BG);
        gear.setContentDescription("Keyboard settings");
        gear.setOnClickListener(v -> openSettings());
        deck.addView(gear, dp(44), dp(46));

        layoutButton = new ImageButton(context);
        layoutButton.setImageResource(R.drawable.layouts);
        layoutButton.setBackgroundColor(BG);
        layoutButton.setContentDescription("Change field layout");
        layoutButton.setOnClickListener(v -> openLayouts());
        deck.addView(layoutButton, new FrameLayout.LayoutParams(dp(48),dp(46),Gravity.END | Gravity.TOP));
        layouts = new LinearLayout(context);
        layouts.setOrientation(VERTICAL);
        layouts.setClickable(true);
        layouts.setBackgroundColor(BG);
        layouts.setPadding(dp(8),dp(4),dp(8),dp(4));
        LinearLayout bar = row();
        bar.addView(action("‹", "Back to typing", this::close), dp(42), MATCH_PARENT);
        TextView field = text("Layout for this field", 18, INK);
        field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        field.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(field, expand());
        layouts.addView(bar, MATCH_PARENT, dp(44));
        layoutRow(layoutChoice("Automatic", null, R.drawable.layout_auto));
        layoutRow(layoutChoice("Letters", Board.LETTERS, R.drawable.layout_letters),
                layoutChoice("Email", Board.EMAIL, R.drawable.layout_email));
        layoutRow(layoutChoice("Numbers", Board.number(true,true), R.drawable.layout_numbers),
                layoutChoice("Phone", Board.PHONE, R.drawable.layout_phone));
        deck.addView(layouts, MATCH_PARENT, MATCH_PARENT);

        snapshot = new ImageButton(context);
        snapshot.setImageResource(R.drawable.snapshot);
        snapshot.setBackgroundColor(BG);
        snapshot.setContentDescription("Snapshot last actions");
        snapshot.setOnClickListener(v -> saveSnapshot());
        deck.addView(snapshot, new FrameLayout.LayoutParams(dp(48),dp(46),Gravity.END | Gravity.TOP));
        LinearLayout panel = column();
        settings = scroll(panel);
        LinearLayout title = row();
        title.addView(action("‹", "Back to typing", this::close), dp(42), MATCH_PARENT);
        TextView heading = text("Keyboard settings", 18, INK);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.addView(heading, expand());
        panel.addView(title, MATCH_PARENT, dp(44));
        sentenceCaps = toggle(context.getString(R.string.sentence_caps));
        sentenceCaps.setOnCheckedChangeListener((v, checked) -> {
            KeyboardSettings.sentenceCaps(context, checked);
            capsChanged.run();
        });
        panel.addView(sentenceCaps, MATCH_PARENT, dp(48));

        LinearLayout correction = column();
        correction.setBackground(surface(context.getColor(R.color.key_surface)));
        LinearLayout names = row();
        TextView auto = text("Tap autocorrect",16,INK);
        auto.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        names.addView(auto,expand());
        TextView level=text("",15,ACCENT);
        level.setTypeface(Typeface.DEFAULT_BOLD);
        names.addView(level,WRAP_CONTENT,MATCH_PARENT);
        correction.addView(names,MATCH_PARENT,dp(24));
        strength = new SeekBar(context);
        strength.setMax(3);
        strength.setContentDescription("Tap autocorrect strength");
        strength.setProgressTintList(ColorStateList.valueOf(ACCENT));
        strength.setProgressBackgroundTintList(ColorStateList.valueOf(context.getColor(R.color.switch_off)));
        strength.setThumbTintList(ColorStateList.valueOf(ACCENT));
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar slider,int n,boolean fromUser) {
                level.setText(LEVELS[n]);
                slider.setStateDescription(LEVELS[n]);
                if (fromUser) KeyboardSettings.correction(context,n);
            }
            @Override public void onStartTrackingTouch(SeekBar slider) {}
            @Override public void onStopTrackingTouch(SeekBar slider) {}
        });
        level.setText(LEVELS[0]);
        strength.setStateDescription(LEVELS[0]);
        correction.addView(strength,MATCH_PARENT,dp(36));
        addRow(panel,correction,72);
        TextView choose = action("Switch keyboard", "Switch keyboard", () -> {
            close();
            switchKeyboard.run();
        });
        LinearLayout shortcuts = row();
        pair(shortcuts,action("Field layout","Field layout",this::openLayouts),choose);
        addRow(panel,shortcuts,44);
        TextView replay=action("Developer  ·  Snapshots & replay","Developer snapshots and replay",this::openCapture);
        replay.setBackground(surface(context.getColor(R.color.key_surface)));
        TextView all=action("All settings","All settings",() -> {
            close();
            SettingsActivity.open(context);
        });
        all.setBackground(surface(context.getColor(R.color.key_surface)));
        addRow(panel,all,44);
        addRow(panel,replay,44);
        developer=replay;
        deck.addView(settings,MATCH_PARENT,MATCH_PARENT);

        LinearLayout options=column();
        capture=scroll(options);
        LinearLayout head=row();
        head.addView(action("‹","Back to settings",this::openSettings),dp(42),MATCH_PARENT);
        TextView heading2=text("Developer  ·  Snapshots",18,INK);
        heading2.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(heading2,WRAP_CONTENT,MATCH_PARENT);
        options.addView(head,MATCH_PARENT,dp(40));
        explanation=text("",14,MUTED);
        explanation.setSingleLine(false);
        explanation.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        explanation.setPadding(dp(8),0,dp(8),0);
        options.addView(explanation,MATCH_PARENT,WRAP_CONTENT);
        arm=toggle("Keep snapshot buffer on");
        arm.setOnCheckedChangeListener((v, checked) -> {
            if (checked==KeyboardSettings.snapshots(context)) return;
            KeyboardSettings.snapshots(context,checked);
            keys.log.sync(context);
            refreshCapture();
        });
        addRow(options,arm,46);
        LinearLayout sizes=row();
        sizes.addView(text("Actions",15,MUTED),dp(84),MATCH_PARENT);
        for (int i=0;i<lengths.length;i++) {
            int n=50<<i;
            lengths[i]=action(Integer.toString(n),"Last "+n+" actions",() -> {
                KeyboardSettings.bufferLength(context,n);
                keys.log.sync(context);
                refreshCapture();
            });
            LayoutParams button=expand();
            button.leftMargin=dp(6);
            sizes.addView(lengths[i],button);
        }
        addRow(options,sizes,42);
        LinearLayout controls=row();
        save=action("","Save snapshot",this::saveSnapshot);
        pair(controls,action("Saved replays","View saved replays",() -> {
            close();
            ReplayActivity.open(context);
        }),save);
        save.setBackground(surface(ACCENT));
        save.setTextColor(context.getColor(R.color.on_accent));
        addRow(options,controls,46);
        deck.addView(capture,MATCH_PARENT,MATCH_PARENT);

        picker = new LinearLayout(context);
        picker.setOrientation(VERTICAL);
        picker.setBackgroundColor(BG);
        picker.setClickable(true);
        LinearLayout header = row();
        header.setPadding(dp(4),dp(5),dp(4),dp(3));
        header.addView(action("ABC", "Return to typing", this::close), dp(56), MATCH_PARENT);
        String searchLabel = context.getString(R.string.search_emoji);
        searchButton = action(searchLabel, searchLabel, this::search);
        searchButton.setBackground(surface(context.getColor(R.color.key_surface)));
        searchButton.setTypeface(Typeface.DEFAULT);
        searchButton.setTextColor(MUTED);
        searchButton.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        searchButton.setPadding(dp(12),0,dp(10),0);
        searchButton.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.magnifier,0,0,0);
        searchButton.setCompoundDrawablePadding(dp(8));
        header.addView(searchButton, expand());
        header.addView(action("⌫", "Delete from message", () -> commit.accept(Board.DELETE)), dp(52), MATCH_PARENT);
        picker.addView(header, MATCH_PARENT, dp(48));
        grid = new GridView(context);
        grid.setColumnWidth(dp(45));
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setGravity(Gravity.CENTER);
        grid.setPadding(dp(5),0,dp(5),0);
        grid.setVerticalScrollBarEnabled(true);
        grid.setSelector(surface(context.getColor(R.color.key_function)));
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((v, cell, position, id) -> commit.accept(adapter.getItem(position).glyph()));
        FrameLayout content = new FrameLayout(context);
        content.addView(grid, MATCH_PARENT, MATCH_PARENT);
        empty = text("", 15, MUTED);
        content.addView(empty, MATCH_PARENT, MATCH_PARENT);
        grid.setEmptyView(empty);
        picker.addView(content, new LayoutParams(MATCH_PARENT, 0, 1));
        tabs = row();
        tabs.setPadding(dp(5),dp(3),dp(5),dp(4));
        for (int i=0; i<ICONS.length; i++) {
            int group = i;
            TextView tab = action(ICONS[i], GROUPS[i], () -> browse(group));
            tab.setTextSize(21);
            tabs.addView(tab, expand());
        }
        picker.addView(tabs, MATCH_PARENT, dp(45));
        deck.addView(picker, MATCH_PARENT, MATCH_PARENT);

        previews = new HorizontalScrollView(context);
        previews.setBackgroundColor(BG);
        previews.setHorizontalScrollBarEnabled(false);
        previews.setFillViewport(true);
        results = row();
        previews.addView(results, WRAP_CONTENT, MATCH_PARENT);
        deck.addView(previews, MATCH_PARENT, dp(46));
        deck.addView(keys.alternates, MATCH_PARENT, MATCH_PARENT);
        flash=new View(context);
        flash.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        flash.setBackgroundColor(context.getResources().getBoolean(R.bool.light_keyboard) ? 0xFFACA8FF : 0xFFDCD9FF);
        flash.setAlpha(0f);
        deck.addView(flash,MATCH_PARENT,MATCH_PARENT);
        reset(false, false);

        // Font coverage is shared across views. Keep its scan off the swipe worker.
        index = catalog;
        if (index != null) return;
        // A theme change can rebuild this view before attachment. Dispatch to
        // the main looper directly so the result cannot miss the attach pass.
        Handler main = new Handler(Looper.getMainLooper());
        ForkJoinPool.commonPool().execute(() -> {
            try {
                EmojiIndex loaded = loadCatalog(context);
                main.post(() -> { index = loaded; update(); });
            } catch (IOException e) {
                main.post(() -> { failed = true; update(); });
            }
        });
    }

    private static synchronized EmojiIndex loadCatalog(Context context) throws IOException {
        if (catalog == null) {
            Paint font = new Paint(Paint.ANTI_ALIAS_FLAG);
            font.setTextSize(26 * context.getResources().getDisplayMetrics().density);
            catalog = new EmojiIndex(context.getAssets().open("emoji.txt"), font::hasGlyph);
        }
        return catalog;
    }

    @Override protected void onMeasure(int w, int h) {
        int height = keys.desiredHeight();
        deck.getLayoutParams().height = height;
        int strip = keys.stripHeight(height);
        snapshot.getLayoutParams().height = strip;
        layoutButton.getLayoutParams().height = strip;
        gear.getLayoutParams().height = strip;
        previews.getLayoutParams().height = strip;
        super.onMeasure(w, h);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private GradientDrawable surface(int color) {
        GradientDrawable b = new GradientDrawable();
        b.setColor(color);
        b.setCornerRadius(dp(12));
        return b;
    }

    private LayoutParams expand() { return new LayoutParams(0,MATCH_PARENT,1); }

    private LinearLayout column() {
        LinearLayout v=new LinearLayout(getContext());
        v.setOrientation(VERTICAL);
        v.setPadding(dp(12),dp(6),dp(12),dp(6));
        return v;
    }

    private ScrollView scroll(View content) {
        ScrollView v=new ScrollView(getContext());
        v.setBackgroundColor(BG);
        v.addView(content,MATCH_PARENT,WRAP_CONTENT);
        return v;
    }

    private void pair(LinearLayout line, TextView first,TextView second) {
        first.setBackground(surface(getContext().getColor(R.color.key_surface)));
        second.setBackground(surface(getContext().getColor(R.color.key_surface)));
        line.addView(first,expand());
        LayoutParams right=expand();
        right.leftMargin=dp(8);
        line.addView(second,right);
    }

    private void addRow(LinearLayout group,View v,int height) {
        LayoutParams lp=new LayoutParams(MATCH_PARENT,dp(height));
        lp.topMargin=dp(6);
        group.addView(v,lp);
    }

    private Switch toggle(String title) {
        Context context=getContext();
        Switch toggle = new Switch(context);
        toggle.setText(title);
        toggle.setTextColor(INK);
        toggle.setTextSize(16);
        int[][] state = {{android.R.attr.state_checked}, {}};
        GradientDrawable track = surface(Color.WHITE);
        // Switch subtracts both track padding and thumb optical insets from
        // its travel. Let it position the complete, square thumb at either end.
        track.setSize(dp(52),dp(26));
        track.setCornerRadius(dp(13));
        toggle.setTrackDrawable(track);
        toggle.setThumbResource(R.drawable.switch_thumb);
        toggle.setSwitchMinWidth(dp(52));
        toggle.setSplitTrack(false);
        toggle.setThumbTintList(new ColorStateList(state, new int[]{context.getColor(R.color.on_accent), Color.WHITE}));
        toggle.setTrackTintList(new ColorStateList(state, new int[]{ACCENT, context.getColor(R.color.switch_off)}));
        toggle.setPadding(dp(14),0,dp(14),0);
        toggle.setBackground(surface(context.getColor(R.color.key_surface)));
        return toggle;
    }

    private void openCapture() {
        settings.setVisibility(GONE);
        refreshCapture();
        capture.scrollTo(0,0);
        capture.setVisibility(VISIBLE);
    }

    private void refreshCapture() {
        ReplayLog log=keys.log;
        explanation.setText(!log.allowed ? "Buffer paused in this field. The setting applies to ordinary text fields." :
                "The red camera saves recent touches and words locally. Hiding the keyboard or changing fields clears unsaved actions.");
        for (int i=0;i<lengths.length;i++) {
            boolean selected=log.count==(50<<i);
            lengths[i].setSelected(selected);
            lengths[i].setTextColor(selected ? getContext().getColor(R.color.on_accent) : ACCENT);
            lengths[i].setBackground(surface(selected ? ACCENT : getContext().getColor(R.color.key_surface)));
        }
        arm.setChecked(KeyboardSettings.snapshots(getContext()));
        save.setText(log.size()==0 ? "Buffer empty" : "Snapshot last "+log.size());
        save.setContentDescription(save.getText());
        save.setEnabled(log.size()>0);
        save.setAlpha(log.size()>0 ? 1f : .45f);
    }

    private void saveSnapshot() {
        if (keys.log.size()==0) Toast.makeText(getContext(),"Type or swipe first",Toast.LENGTH_SHORT).show();
        else keys.log.save(getContext(),afterInput,() -> {
            if (!isShown()) return;
            flash.animate().cancel();
            flash.setAlpha(.48f);
            flash.animate().alpha(0f).setDuration(320).start();
        });
        close();
    }

    private LinearLayout row() {
        LinearLayout line = new LinearLayout(getContext());
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }

    private TextView text(String label, int size, int color) {
        TextView v = new TextView(getContext());
        v.setText(label);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine();
        v.setIncludeFontPadding(false);
        v.setFocusable(false);
        return v;
    }

    private TextView action(String label, String description, Runnable click) {
        TextView v = text(label, label.length()==1 ? 23 : 15, ACCENT);
        v.setContentDescription(description);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setOnClickListener(view -> click.run());
        return v;
    }

    private void layoutRow(View... options) {
        LinearLayout line = row();
        for (View option : options) {
            LayoutParams params = expand();
            params.setMargins(dp(4),dp(4),dp(4),dp(4));
            line.addView(option, params);
        }
        layouts.addView(line, new LayoutParams(MATCH_PARENT,0,1));
    }

    private View layoutChoice(String label, Board board, int drawable) {
        LinearLayout option = row();
        option.setGravity(Gravity.CENTER);
        option.setContentDescription(label);
        option.setOnClickListener(v -> chooseLayout.accept(board));
        option.setBackground(surface(getContext().getColor(R.color.key_surface)));
        ImageView icon = new ImageView(getContext());
        icon.setImageResource(drawable);
        option.addView(icon, dp(23), dp(23));
        TextView name = text(label, 15, INK);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setPadding(dp(10),0,0,0);
        option.addView(name, WRAP_CONTENT, WRAP_CONTENT);
        return option;
    }

    private void openLayouts() {
        keys.cancel();
        gear.setVisibility(GONE);
        layoutButton.setVisibility(GONE);
        keys.setVisibility(INVISIBLE);
        settings.setVisibility(GONE);
        layouts.setVisibility(VISIBLE);
    }

    void reset(boolean enabled, boolean button) {
        showLayoutButton = button;
        allowed = enabled;
        close();
        keys.cancel();
    }

    private void openSettings() {
        keys.cancel();
        strength.setProgress(KeyboardSettings.correction(getContext()));
        developer.setVisibility(KeyboardSettings.developer(getContext()) ? VISIBLE : GONE);
        settings.scrollTo(0,0);
        capture.setVisibility(GONE);
        snapshot.setVisibility(GONE);
        sentenceCaps.setChecked(KeyboardSettings.sentenceCaps(getContext()));
        gear.setVisibility(GONE);
        layoutButton.setVisibility(GONE);
        keys.setVisibility(INVISIBLE);
        settings.setVisibility(VISIBLE);
    }

    private void close() {
        capture.setVisibility(GONE);
        snapshot.setVisibility(keys.log.armed && !keys.log.game ? VISIBLE : GONE);
        snapshot.setContentDescription("Snapshot last "+keys.log.count);
        keys.invalidate();
        layouts.setVisibility(GONE);
        layoutButton.setVisibility(showLayoutButton ? VISIBLE : GONE);
        settings.setVisibility(GONE);
        if (searching) keys.search(false);
        searching = false;
        clearQuery();
        matches = List.of();
        queryText.setText("");
        searchButton.setText(R.string.search_emoji);
        results.removeAllViews();
        adapter.notifyDataSetChanged();
        picker.setVisibility(GONE);
        previews.setVisibility(GONE);
        searchBar.setVisibility(GONE);
        gear.setVisibility(keys.log.game ? GONE : VISIBLE);
        keys.setVisibility(VISIBLE);
    }

    boolean back() {
        if (capture.getVisibility()==VISIBLE) openSettings();
        else if (searching) browse(category);
        else if (layouts.getVisibility()==VISIBLE || picker.getVisibility()==VISIBLE || settings.getVisibility()==VISIBLE) close();
        else return false;
        return true;
    }

    private void browse(int group) {
        clearQuery();
        category = group;
        showGrid();
    }

    private void clearQuery() {
        queryEdits.clear();
        query = "";
        caret = 0;
    }

    private void showGrid() {
        snapshot.setVisibility(GONE);
        queryEdits.clear();
        if (searching) keys.search(false);
        searching = false;
        searchBar.setVisibility(GONE);
        previews.setVisibility(GONE);
        gear.setVisibility(GONE);
        layoutButton.setVisibility(GONE);
        keys.cancel();
        keys.setVisibility(INVISIBLE);
        picker.setVisibility(VISIBLE);
        update();
    }

    private void search() {
        session++;
        searching = true;
        picker.setVisibility(GONE);
        keys.setVisibility(VISIBLE);
        keys.search(true);
        searchBar.setVisibility(VISIBLE);
        previews.setVisibility(VISIBLE);
        update();
    }

    record Query(int session, String text, int caret) {
        String before() { return text.substring(0, caret); }
    }

    private EditorContext queryContext() { return new EditorContext(query,0,caret,caret); }

    Query currentQuery() { return searching ? new Query(session, query, caret) : null; }
    boolean inSearch(int id) { return searching && session == id; }

    void insertQuery(Query at, List<Decoder.Choice> choices) {
        if (!at.equals(currentQuery()) || choices.isEmpty()) return;
        String prefix = TextEdits.prefix(queryContext());
        String right = query.substring(caret);
        String suffix = right.isEmpty() || right.startsWith(" ") ? "" : " ";
        // Prefer a close alternative with emoji matches over a dead end.
        String best = prefix + choices.get(0).word();
        for (Decoder.Choice choice : choices) {
            String candidate = prefix + choice.word();
            if (index != null && !index.search(at.before() + candidate + suffix + right).isEmpty()) {
                best = candidate;
                break;
            }
        }
        if (query.length()+best.length()+suffix.length() > 48) return;
        query = at.before() + best + suffix + right;
        caret += best.length();
        queryEdits.swiped(queryContext(), best, suffix);
        update();
    }

    // Return true for every key while searching, including unsupported symbols.
    boolean consume(String key) {
        if (!searching) {
            if (!Board.EMOJI.equals(key) || !allowed) return false;
            browse(0);
            return true;
        }
        switch (key) {
            case Board.ENTER -> { showGrid(); return true; }
            case Board.EMOJI -> { close(); return true; }
            case Board.DELETE, Board.DELETE_WORD -> {
                TextEdits.Range range = queryEdits.backspace(queryContext(), Board.DELETE_WORD.equals(key));
                int from = range != null ? range.from() :
                        TextEdits.move(query,caret,caret,CursorDrag.Direction.LEFT,1);
                query = query.substring(0,from) + query.substring(range == null ? caret : range.to());
                caret = from;
            }
            default -> {
                if (query.length() < 48 && key.length()==1) {
                    String value = queryEdits.tap(queryContext(),key);
                    query = query.substring(0, caret) + value + query.substring(caret);
                    caret += value.length();
                }
            }
        }
        update();
        return true;
    }

    private void update() {
        if (!searching && picker.getVisibility()!=VISIBLE) return;
        boolean blank = query.trim().isEmpty();
        matches = index == null ? List.of() : blank ? index.group(category) : index.search(query);
        String message = failed ? "Emoji unavailable" : index==null ? "Loading emoji…" : "No matching emoji";
        if (!searching) {
            searchButton.setText(blank ? getContext().getString(R.string.search_emoji) : query);
            for (int i=0; i<tabs.getChildCount(); i++) {
                boolean active = blank && category==i;
                View tab = tabs.getChildAt(i);
                tab.setSelected(active);
                tab.setBackground(active ? surface(getContext().getColor(R.color.key_down)) : null);
            }
            empty.setText(message);
            adapter.notifyDataSetChanged();
            grid.setSelection(0);
            return;
        }
        queryText.setText(query);
        clear.setVisibility(query.isEmpty() ? INVISIBLE : VISIBLE);
        results.removeAllViews();
        if (matches.isEmpty()) results.addView(text(message, 14, MUTED), expand());
        for (int i=0; i<Math.min(24,matches.size()); i++) {
            Entry entry = matches.get(i);
            TextView cell = text(entry.glyph(), 26, INK);
            cell.setContentDescription(entry.label());
            cell.setOnClickListener(v -> { close(); commit.accept(entry.glyph()); });
            results.addView(cell, dp(48), MATCH_PARENT);
        }
        if (matches.size()>24) results.addView(action("All", "All results", this::showGrid), dp(52), MATCH_PARENT);
        previews.scrollTo(0,0);
    }

    // Keep focus in the host editor. Draw the local caret at the actual text
    // layout offset, including offset zero when Android draws the hint.
    @SuppressLint("AppCompatCustomView")
    private final class QueryView extends TextView {
        private final Paint cursor = new Paint(Paint.ANTI_ALIAS_FLAG);

        QueryView(Context context) {
            super(context);
            setFocusable(false);
            setSingleLine();
            setIncludeFontPadding(false);
            setTextDirection(TEXT_DIRECTION_LTR);
            setTextSize(16);
            setTextColor(INK);
            setHint("\u2009" + context.getString(R.string.search_emoji));
            setHintTextColor(MUTED);
            setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            cursor.setColor(ACCENT);
            cursor.setStrokeWidth(dp(2));
        }

        @Override protected void onDraw(Canvas canvas) {
            if (getLayout() == null) { super.onDraw(canvas); return; }
            float x = getLayout().getPrimaryHorizontal(Math.min(caret, length()));
            int width = getWidth() - getPaddingLeft() - getPaddingRight();
            int scroll = Math.max(0, Math.min(getScrollX(), (int)Math.ceil(getLayout().getLineWidth(0)) - width));
            if (x - scroll > width) scroll = (int)Math.ceil(x - width);
            if (x < scroll) scroll = (int)x;
            if (scroll != getScrollX()) scrollTo(scroll, 0);
            super.onDraw(canvas);
            x += getPaddingLeft();
            float height = getTextSize() * .58f, y = getHeight() * .5f;
            canvas.drawLine(x, y-height, x, y+height, cursor);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                session++;
                queryEdits.clear();
                caret = Math.max(0, Math.min(query.length(), getOffsetForPosition(event.getX(), event.getY())));
                invalidate();
                performClick();
            }
            return true;
        }

        @Override public boolean performClick() { super.performClick(); return true; }
    }

    private final class Cells extends BaseAdapter {
        @Override public int getCount() { return matches.size(); }
        @Override public Entry getItem(int position) { return matches.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            TextView cell = recycled == null ? text("", 27, INK) : (TextView) recycled;
            cell.setHeight(dp(47));
            Entry entry = getItem(position);
            cell.setText(entry.glyph());
            cell.setContentDescription(entry.label());
            return cell;
        }
    }
}
