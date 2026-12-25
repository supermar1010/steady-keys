package dev.steady.keys;

import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.KeyEvent;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.Window;
import android.widget.FrameLayout;
import dev.steady.keys.core.Board;
import android.view.inputmethod.*;
import static android.text.InputType.*;
import static android.view.inputmethod.EditorInfo.*;

public final class SteadyIme extends InputMethodService {
    private Typing typing;
    private FrameLayout frame;

    @Override public View onCreateInputView() {
        if (typing != null) typing.close();
        typing = new Typing(this, this::getCurrentInputConnection,
                () -> getSystemService(InputMethodManager.class).showInputMethodPicker(), false);
        frame = new FrameLayout(this);
        int panel = getColor(R.color.panel);
        frame.setBackgroundColor(panel);
        frame.addView(typing.view, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        Window window = getWindow().getWindow();
        window.setNavigationBarColor(panel);
        int light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        window.getInsetsController().setSystemBarsAppearance(
                getResources().getBoolean(R.bool.light_keyboard) ? light : 0, light);
        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            int nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()
                    | WindowInsets.Type.mandatorySystemGestures() | WindowInsets.Type.displayCutout()).bottom;
            // In gesture mode the IME dismiss and picker buttons can occupy a full
            // 48 dp even though the reported handle inset is only 24 dp.
            int bar = Math.round(48 * getResources().getDisplayMetrics().density);
            v.setPadding(0, 0, 0, nav == 0 ? 0 : Math.max(bar, nav));
            return insets;
        });
        return frame;
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int start, int end,
                                             int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, start, end, candidatesStart, candidatesEnd);
        if (typing != null && isInputViewShown()) typing.selectionChanged(start, end);
    }

    static boolean restrict(EditorInfo info) {
        // NO_SUGGESTIONS is common on chat editors. A deliberate gesture still needs decoding.
        // These fields never teach the touch model or the record of undone corrections, and neither
        // does an editor that requests NO_PERSONALIZED_LEARNING, which still gets predictions.
        int type = info.inputType;
        if ((type & TYPE_MASK_CLASS) != TYPE_CLASS_TEXT) return true;
        int variation = type & TYPE_MASK_VARIATION;
        return variation == TYPE_TEXT_VARIATION_PASSWORD || variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == TYPE_TEXT_VARIATION_WEB_PASSWORD || variation == TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS || variation == TYPE_TEXT_VARIATION_URI;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        int type = info.inputType;
        int variation = type & TYPE_MASK_VARIATION;
        boolean password = (type & TYPE_MASK_CLASS) == TYPE_CLASS_TEXT && (variation == TYPE_TEXT_VARIATION_PASSWORD ||
                variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == TYPE_TEXT_VARIATION_WEB_PASSWORD);
        Board layout = switch (type & TYPE_MASK_CLASS) {
            case TYPE_CLASS_NUMBER -> Board.number((type & TYPE_NUMBER_FLAG_SIGNED) != 0,
                    (type & TYPE_NUMBER_FLAG_DECIMAL) != 0);
            case TYPE_CLASS_PHONE -> Board.PHONE;
            case TYPE_CLASS_DATETIME -> Board.SYMBOLS;
            case TYPE_CLASS_TEXT -> password ? Board.PASSWORD : variation == TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ? Board.EMAIL : Board.LETTERS;
            default -> Board.LETTERS;
        };
        int action = (info.imeOptions & IME_FLAG_NO_ENTER_ACTION) != 0 ?
                IME_ACTION_NONE : info.imeOptions & IME_MASK_ACTION;
        String caption = switch (action) {
            case IME_ACTION_SEND -> "Send";
            case IME_ACTION_GO -> "Go";
            case IME_ACTION_DONE -> "Done";
            case IME_ACTION_NEXT -> "Next";
            case IME_ACTION_SEARCH -> "Find";
            case IME_ACTION_PREVIOUS -> "Prev";
            default -> "↵";
        };
        int kind = type & TYPE_MASK_CLASS;
        boolean secure = kind == TYPE_NULL || password ||
                kind == TYPE_CLASS_NUMBER && variation == TYPE_NUMBER_VARIATION_PASSWORD;
        typing.start(layout, restrict(info), action, caption, secure, info.initialSelStart, info.initialSelEnd,
                (info.imeOptions & IME_FLAG_NO_PERSONALIZED_LEARNING) == 0,
                kind == TYPE_CLASS_TEXT && variation == TYPE_TEXT_VARIATION_URI);
    }

    // For its first frame the window can span the screen, with the keys at the top. Reporting
    // all of that would squeeze the app to nothing, and its text field would lose the focus.
    @Override public void onComputeInsets(Insets out) {
        super.onComputeInsets(out);
        if (frame == null || !isInputViewShown()) return;
        int spare = getWindow().findViewById(android.R.id.content).getHeight() - frame.getHeight();
        if (spare <= 0) return;
        out.contentTopInsets += spare;
        out.visibleTopInsets += spare;
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_BACK && event.getRepeatCount() == 0 &&
                typing != null && typing.view.back()) return true;
        return super.onKeyDown(code, event);
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        if (typing != null) typing.finish();
        super.onFinishInputView(finishingInput);
    }

    @Override public void onFinishInput() {
        if (typing != null) typing.finish();
        super.onFinishInput();
    }

    @Override public void onDestroy() {
        if (typing != null) typing.close();
        typing = null;
        super.onDestroy();
    }
}
