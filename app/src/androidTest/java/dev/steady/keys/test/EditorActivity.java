package dev.steady.keys.test;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.SurroundingText;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.content.Context;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Separate test APK so the system IME talks to a real, out-of-process editor. */
public final class EditorActivity extends Activity {
    /** Like editors that never implemented getSurroundingText, optionally without extracted text either. */
    private static final class Guarded extends EditText {
        final boolean hidden;
        Guarded(Context context, boolean hidden) { super(context); this.hidden = hidden; }

        @Override public InputConnection onCreateInputConnection(EditorInfo info) {
            return new InputConnectionWrapper(super.onCreateInputConnection(info), false) {
                @Override public SurroundingText getSurroundingText(int before, int after, int flags) {
                    SurroundingText s = super.getSurroundingText(before, after, flags);
                    return s == null ? null : new SurroundingText(s.getText(), s.getSelectionStart(), s.getSelectionEnd(), -1);
                }
                @Override public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
                    return hidden ? null : super.getExtractedText(request, flags);
                }
            };
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(32, insets.getInsets(WindowInsets.Type.systemBars()).top + 40, 32, 0);
            return insets;
        });
        boolean edits = getIntent().getBooleanExtra("edits", false);
        boolean slide = getIntent().getBooleanExtra("slide", false);
        int plain = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        int[] fields = slide ? new int[]{plain,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, plain, plain} : edits ? new int[]{InputType.TYPE_CLASS_TEXT,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS}
                : new int[]{InputType.TYPE_CLASS_TEXT,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_CLASS_NUMBER, 0x2ac001,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI};
        for (int type : fields) {
            EditText field = slide && page.getChildCount() > 2 ? new Guarded(this, page.getChildCount() == 4) : new EditText(this);
            field.setInputType(type);
            field.setSaveEnabled(false);
            if (type == 0x2ac001) {
                // Reproduce a chat editor with MULTI_LINE and NO_SUGGESTIONS.
                field.setRawInputType(type);
                field.setImeOptions(0x54000001);
            }
            if ((type & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE)
                field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            if (type == InputType.TYPE_CLASS_TEXT || type == 0x2ac001 ||
                    (field.getImeOptions() & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) {
                field.setText(edits ? "We " : "They ");
                field.setSelection(field.length());
            } else if (edits) {
                field.setHint(switch (type & InputType.TYPE_MASK_CLASS) {
                    case InputType.TYPE_CLASS_NUMBER -> "Number";
                    case InputType.TYPE_CLASS_PHONE -> "Phone";
                    default -> "Email";
                });
            } else field.setHint(type == InputType.TYPE_CLASS_NUMBER ? "Number" :
                    (type & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_URI ? "URL" : "Password");
            page.addView(field, -1, (int) (68 * getResources().getDisplayMetrics().density));
        }
        setContentView(page);
        page.getChildAt(0).requestFocus();
    }
}
