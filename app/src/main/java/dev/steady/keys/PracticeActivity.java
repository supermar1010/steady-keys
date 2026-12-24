package dev.steady.keys;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import dev.steady.keys.core.Board;
import dev.steady.keys.core.SwipeProfile;
import static android.view.ViewGroup.LayoutParams.*;

/** A local editor for testing without granting system keyboard access. */
public final class PracticeActivity extends Activity {
    private int INK, MUTED, ACCENT, TINT;
    private Typing typing;
    private EditText pad;
    private InputConnection connection;
    private CrossingFile crossing;
    private TextView calibrationStatus,tapStatus;
    private TextView keyboardStatus;
    private Button keyboardAction;

    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density * n); }

    private GradientDrawable surface(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private Button button(String label, boolean primary, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setTextColor(primary ? getColor(R.color.on_accent) : ACCENT);
        b.setBackground(surface(primary ? ACCENT : TINT, 13));
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private void item(LinearLayout group, View child, int height, int marginTop) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH_PARENT, height == 0 ? WRAP_CONTENT : dp(height));
        p.topMargin = dp(marginTop);
        group.addView(child, p);
    }

    private void part(LinearLayout group, View child, int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
        p.leftMargin = dp(margin);
        group.addView(child, p);
    }

    private void prompt(String prefix) {
        typing.start(Board.LETTERS, false, EditorInfo.IME_ACTION_NONE, "↵");
        pad.setText(prefix);
        pad.requestFocus();
        pad.setSelection(prefix.length());
        typing.refreshCaps();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        INK = getColor(R.color.key_ink);
        MUTED = getColor(R.color.key_secondary);
        ACCENT = getColor(R.color.key_accent);
        TINT = getColor(R.color.tint);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        page.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(20), dp(22), dp(20));
        scroll.addView(content, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout title = row();
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.mark);
        title.addView(icon, dp(36), dp(36));
        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.addView(text(getString(R.string.app_name), 21, INK, true));
        keyboardStatus = text("", 13, MUTED, false);
        identity.addView(keyboardStatus);
        part(title, identity, 12);
        keyboardAction = button("", false, this::setupKeyboard);
        keyboardAction.setMinimumWidth(dp(92));
        title.addView(keyboardAction, WRAP_CONTENT, dp(48));
        item(content, title, 0, 0);

        LinearLayout practice = row();
        part(practice, text("Try a swipe", 28, INK, true), 0);
        practice.addView(button("My words", false, () -> MyWords.edit(this, typing::refreshWords)),
                WRAP_CONTENT, dp(44));
        item(content, practice, 48, 12);
        item(content, text("Trace W → E → R → E after each prompt. Compare “They were” with “I think we’re”.",
                16, MUTED, false), 0, 6);

        LinearLayout prompts = row();
        part(prompts, button("They", false, () -> prompt("They ")), 0);
        part(prompts, button("I think", false, () -> prompt("I think ")), 10);
        part(prompts, button("Clear", false, () -> prompt("")), 10);
        item(content, prompts, 46, 16);

        pad = new EditText(this) {
            @Override protected void onSelectionChanged(int start, int end) {
                super.onSelectionChanged(start, end);
                if (typing != null) typing.selectionChanged();
            }
        };
        pad.setBackground(surface(getColor(R.color.key_surface), 16));
        pad.setPadding(dp(16), dp(14), dp(16), dp(12));
        pad.setGravity(Gravity.START | Gravity.TOP);
        pad.setTextSize(22);
        pad.setTextColor(INK);
        pad.setHint("Type or swipe here");
        pad.setHintTextColor(MUTED);
        pad.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE |
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pad.setShowSoftInputOnFocus(false);
        pad.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        pad.setSaveEnabled(false);
        item(content, pad, 100, 12);

        LinearLayout games = row();
        part(games, button("Sky Routes   →", true, () -> openGame(true)), 0);
        part(games, button("Night Crossing", false, () -> openGame(false)), 10);
        item(content, games, 48, 12);
        LinearLayout more = row();
        part(more, button("Tap Routes   →", true, () -> startActivity(
                new Intent(this, CrossingActivity.class).putExtra("taps", true))), 0);
        part(more, button("Saved replays", false, () -> ReplayActivity.open(this)), 10);
        item(content, more, 48, 8);
        crossing = new CrossingFile(this);
        Switch calibration = new Switch(this);
        calibration.setText(R.string.use_calibration);
        calibration.setTextColor(INK);
        calibration.setTextSize(17);
        calibration.setTypeface(Typeface.DEFAULT_BOLD);
        calibration.setChecked(crossing.enabled());
        calibration.setOnCheckedChangeListener((v, enabled) -> {
            crossing.setEnabled(enabled);
            refreshCalibration();
        });
        item(content, calibration, 48, 6);
        calibrationStatus = text("", 14, MUTED, false);
        item(content, calibrationStatus, 0, 0);
        Switch touch=new Switch(this);
        touch.setText(R.string.use_tap_calibration);
        touch.setTextColor(INK);
        touch.setTextSize(17);
        touch.setTypeface(Typeface.DEFAULT_BOLD);
        touch.setChecked(crossing.tapsEnabled());
        touch.setOnCheckedChangeListener((v,enabled) -> {
            crossing.tapsEnabled(enabled);
            refreshCalibration();
        });
        item(content,touch,48,6);
        tapStatus=text("",14,MUTED,false);
        item(content,tapStatus,0,0);
        item(content, text("Use in other apps", 18, INK, true), 0, 16);
        item(content, text("Turn on Steady Keys in Android settings, then choose it from the keyboard picker. " +
                "Look for the gray logo on the spacebar. Use the gear above Q to switch keyboards.",
                15, MUTED, false), 0, 5);
        LinearLayout settings = row();
        part(settings, button("Android settings", false, () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))), 0);
        part(settings, button("Keyboard picker", false, () -> getSystemService(InputMethodManager.class)
                .showInputMethodPicker()), 10);
        item(content, settings, 50, 14);
        item(content, text("Typing shortcuts", 18, INK, true), 0, 16);
        item(content, text("Hold the spacebar and drag to move the cursor. Tap the smiley beside the spacebar to browse " +
                "or search emoji. Passwords, email addresses, URLs and number fields use taps only.",
                15, MUTED, false), 0, 5);

        typing = new Typing(this, () -> connection,
                () -> getSystemService(InputMethodManager.class).showInputMethodPicker(), true);
        page.addView(typing.view, MATCH_PARENT, WRAP_CONTENT);
        setContentView(page);
        connection = pad.onCreateInputConnection(new EditorInfo());
        prompt("They ");
        if (state == null && getIntent().getBooleanExtra("crossing", false)) openGame(false);
        if (state == null && getIntent().getBooleanExtra("sky", false)) openGame(true);
    }

    @Override protected void onStop() {
        super.onStop();
        typing.stopReplay();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshKeyboard();
        typing.resumeReplay();
        typing.refreshCaps();
        refreshCalibration();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // The system picker can dismiss without pausing this activity.
        if (hasFocus && keyboardAction != null) refreshKeyboard();
    }

    private boolean keyboardEnabled() {
        ComponentName ours = new ComponentName(this, SteadyIme.class);
        for (InputMethodInfo ime : getSystemService(InputMethodManager.class).getEnabledInputMethodList())
            if (ours.equals(ime.getComponent())) return true;
        return false;
    }

    private boolean keyboardSelected() {
        ComponentName ours = new ComponentName(this, SteadyIme.class);
        if (Build.VERSION.SDK_INT >= 34) {
            InputMethodInfo current = getSystemService(InputMethodManager.class).getCurrentInputMethodInfo();
            return current != null && ours.equals(current.getComponent());
        }
        String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return id != null && ours.equals(ComponentName.unflattenFromString(id));
    }

    private void refreshKeyboard() {
        boolean enabled = keyboardEnabled();
        boolean selected = enabled && keyboardSelected();
        keyboardStatus.setText(selected ? "Offline  ·  In use" : enabled ? "Offline  ·  Enabled" : "Offline  ·  Practice only");
        keyboardStatus.setTextColor(selected ? getColor(R.color.success) : MUTED);
        keyboardAction.setText(selected ? "Switch" : enabled ? "Choose" : "Enable");
        keyboardAction.setContentDescription(selected ? "Switch keyboards" :
                enabled ? "Choose Steady Keys" : "Enable Steady Keys in Android settings");
    }

    private void setupKeyboard() {
        if (keyboardEnabled()) getSystemService(InputMethodManager.class).showInputMethodPicker();
        else startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
    }

    private void refreshCalibration() {
        typing.refreshTapProfile();
        CrossingFile.IO.execute(() -> {
            SwipeProfile profile = crossing.profile();
            int samples=crossing.tapProfile().count;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                tapStatus.setText(!crossing.tapsEnabled() ? getString(R.string.tap_off) :
                        samples==0 ? getString(R.string.tap_waiting) : getResources().getQuantityString(R.plurals.tap_on,samples,samples));
                if (!crossing.enabled()) {
                    calibrationStatus.setText(R.string.calibration_off);
                } else {
                    int count = profile.count == 0 ? SwipeProfile.MIN_TRACES : profile.count;
                    int label = profile.count == 0 ? R.plurals.calibration_waiting : R.plurals.calibration_on;
                    calibrationStatus.setText(getResources().getQuantityString(label, count, count));
                }
            });
        });
    }

    private void openGame(boolean sky) {
        typing.view.reset(true, false);
        startActivity(new Intent(this, CrossingActivity.class).putExtra("sky", sky));
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_BACK && event.getRepeatCount() == 0 && typing.view.back()) return true;
        return super.onKeyDown(code, event);
    }

    @Override protected void onDestroy() {
        typing.close();
        if (connection != null) connection.closeConnection();
        super.onDestroy();
    }
}
