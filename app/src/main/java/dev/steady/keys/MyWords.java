package dev.steady.keys;

import android.app.*;
import android.content.Context;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import dev.steady.keys.core.Decoder;
import java.util.*;

/** Editing this list and adding to it is always explicit. */
final class MyWords {
    private static final int LIMIT = 500;

    static Set<String> read(Context context) {
        return new TreeSet<>(context.getSharedPreferences("dictionary", Context.MODE_PRIVATE)
                .getStringSet("words", Set.of()));
    }

    /** False if the list is full. */
    static boolean add(Context context, String word) {
        Set<String> words = read(context);
        words.add(word.replace('’', '\''));
        if (words.size() > LIMIT) return false;
        context.getSharedPreferences("dictionary", Context.MODE_PRIVATE).edit().putStringSet("words", words).apply();
        return true;
    }

    static void edit(Activity activity, Runnable saved) {
        EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setSaveEnabled(false);
        input.setGravity(Gravity.TOP);
        input.setMinLines(4);
        input.setMaxLines(8);
        input.setHint("One word per line");
        input.setText(String.join("\n", read(activity)));
        input.setSelection(input.length());
        int gap = (int) (22 * activity.getResources().getDisplayMetrics().density);
        FrameLayout frame = new FrameLayout(activity);
        frame.setPadding(gap, gap / 2, gap, 0);
        frame.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("My words")
                .setMessage("These spellings are never corrected, and you can swipe them. Capitals count. They stay on this device.")
                .setView(frame)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Set<String> words = new TreeSet<>();
            for (String word : input.getText().toString().replace('’', '\'').split("\\s+")) {
                if (word.isEmpty()) continue;
                if (!Decoder.validWord(word)) {
                    input.setError("Use 2–24 English or German letters, with optional apostrophes. Include at least two distinct letters.");
                    return;
                }
                // The keyboard capitalizes the start of a sentence. Any other capital belongs to the word.
                words.add(word);
            }
            if (words.size() > LIMIT) {
                input.setError("Save up to 500 words.");
                return;
            }
            activity.getSharedPreferences("dictionary", Context.MODE_PRIVATE).edit()
                    .putStringSet("words", words).apply();
            saved.run();
            dialog.dismiss();
        });
    }
}
