package dev.steady.keys;

import android.app.*;
import android.content.*;
import android.graphics.Insets;
import android.os.Bundle;
import android.preference.*;
import android.view.*;
import android.widget.ListView;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

/**
 * The keyboard's settings, from the launcher and from Android's keyboard list. The platform preference
 * classes are deprecated in favor of a library, but they keep the app free of dependencies.
 */
@SuppressWarnings("deprecation")
public final class SettingsActivity extends Activity {
    static void open(Context context) {
        Intent intent = new Intent(context, SettingsActivity.class);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) getFragmentManager().beginTransaction()
                .replace(android.R.id.content, new Page(), "page").commit();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // The keyboard picker can close without pausing this activity.
        if (hasFocus && getFragmentManager().findFragmentByTag("page") instanceof Page page) page.refresh();
    }

    public static final class Page extends PreferenceFragment {
        @Override public void onCreate(Bundle state) {
            super.onCreate(state);
            getPreferenceManager().setSharedPreferencesName("keyboard");
            addPreferencesFromResource(R.xml.settings);
            tap("setup", () -> KeyboardSetup.open(getActivity()));
            tap("words", () -> MyWords.edit(getActivity(), this::refresh));
            tap("forget", this::forget);
            tap("fixes", this::fixes);
            tap("tips", () -> message(R.string.settings_tips, getString(R.string.tips)));
            tap("licenses", () -> message(R.string.settings_licenses, licenses()));
            tap("practice", () -> startActivity(new Intent(getActivity(), PracticeActivity.class)));
            tap("replays", () -> ReplayActivity.open(getActivity()));
            findPreference("version").setSummary(BuildConfig.VERSION_NAME);
            findPreference("correction").setOnPreferenceChangeListener((p, value) -> {
                KeyboardSettings.correction(getActivity(), Integer.parseInt((String) value));
                refresh();
                return true;
            });
            findPreference("developer").setOnPreferenceChangeListener((p, value) -> {
                KeyboardSettings.developer(getActivity(), (Boolean) value);
                return true;
            });
            findPreference("learn_typing").setOnPreferenceChangeListener((p, value) -> {
                KeyboardSettings.learning(getActivity(), (Boolean) value);
                return true;
            });
        }

        @Override public void onViewCreated(View view, Bundle state) {
            super.onViewCreated(view, state);
            ListView list = view.findViewById(android.R.id.list);
            list.setClipToPadding(false);
            view.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, 0);
                list.setPadding(list.getPaddingLeft(), 0, list.getPaddingRight(), bars.bottom);
                return insets;
            });
        }

        @Override public void onResume() {
            super.onResume();
            refresh();
        }

        // The panel above the keys changes the same values.
        void refresh() {
            Activity context = getActivity();
            if (context == null) return;
            boolean enabled = KeyboardSetup.enabled(context), selected = enabled && KeyboardSetup.selected(context);
            Preference setup = findPreference("setup");
            setup.setTitle(selected ? R.string.setup_in_use : enabled ? R.string.setup_choose : R.string.setup_enable);
            setup.setSummary(selected ? R.string.setup_in_use_detail :
                    enabled ? R.string.setup_choose_detail : R.string.setup_enable_detail);
            int level = KeyboardSettings.correction(context);
            ListPreference correction = (ListPreference) findPreference("correction");
            correction.setValue(Integer.toString(level));
            correction.setSummary(getResources().getStringArray(R.array.correction_details)[level]);
            ((SwitchPreference) findPreference("sentence_caps")).setChecked(KeyboardSettings.sentenceCaps(context));
            ((SwitchPreference) findPreference("developer")).setChecked(KeyboardSettings.developer(context));
            int words = MyWords.read(context).size();
            findPreference("words").setSummary(words == 0 ? getString(R.string.words_none) :
                    getResources().getQuantityString(R.plurals.words_saved, words, words));
            ((SwitchPreference) findPreference("learn_typing")).setChecked(KeyboardSettings.learning(context));
            TypingProfile learned = TypingProfile.of(context);
            int taps = learned.tapCount(), corrections = learned.correctionCount();
            Preference forget = findPreference("forget");
            WordLog log = WordLog.of(context);
            int fixes = log.fixes().size();
            ((SwitchPreference) findPreference("remember_words")).setChecked(KeyboardSettings.rememberWords(context));
            findPreference("fixes").setEnabled(fixes > 0);
            findPreference("fixes").setSummary(fixes == 0 ? getString(R.string.fixes_none) :
                    getResources().getQuantityString(R.plurals.fixes_saved, fixes, fixes));
            forget.setEnabled(taps > 0 || corrections > 0 || fixes > 0 || log.waiting() > 0);
            forget.setSummary(taps == 0 && corrections == 0 ? getString(R.string.learn_none) :
                    getString(R.string.learn_detail,
                            getResources().getQuantityString(R.plurals.learn_taps, taps, taps),
                            getResources().getQuantityString(R.plurals.learn_corrections, corrections, corrections)));
        }

        // The keyboard fits its touch model again the next time it opens.
        private void forget() {
            new AlertDialog.Builder(getActivity())
                    .setTitle(R.string.learn_forget_ask)
                    .setMessage(R.string.learn_forget)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.learn_forgotten, (d, which) -> {
                        TypingProfile.of(getActivity()).forget();
                        WordLog.of(getActivity()).forget();
                        refresh();
                    })
                    .show();
        }

        private void fixes() {
            String[] how = getResources().getStringArray(R.array.fixes_how);
            String list = WordLog.of(getActivity()).fixes().stream().map(f -> f.got() + " → " +
                    (f.wanted().isEmpty() ? "…" : f.wanted()) + "\n" + how[f.how().ordinal()] +
                    (f.count() > 1 ? "  ·  " + f.count() + "×" : "")).collect(Collectors.joining("\n\n"));
            new AlertDialog.Builder(getActivity()).setTitle(R.string.settings_fixes).setMessage(list)
                    .setNeutralButton(R.string.fixes_export, (d, which) ->
                            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                                    .addCategory(Intent.CATEGORY_OPENABLE).setType("text/tab-separated-values")
                                    .putExtra(Intent.EXTRA_TITLE, "steady-fixes.tsv"), 1))
                    .setPositiveButton(android.R.string.ok, null).show();
        }

        @Override public void onActivityResult(int code, int result, Intent data) {
            super.onActivityResult(code, result, data);
            if (code != 1 || result != RESULT_OK || data == null || data.getData() == null) return;
            Context app = getActivity().getApplicationContext();
            byte[] copy = WordLog.of(app).export().getBytes(StandardCharsets.UTF_8);
            CrossingFile.IO.execute(() -> {
                int message = R.string.fixes_saved_copy;
                try (OutputStream out = app.getContentResolver().openOutputStream(data.getData())) {
                    if (out == null) throw new IOException();
                    out.write(copy);
                } catch (IOException | RuntimeException e) { message = R.string.fixes_failed; }
                int shown = message;
                app.getMainExecutor().execute(() -> android.widget.Toast.makeText(app, shown, android.widget.Toast.LENGTH_LONG).show());
            });
        }

        private void tap(String key, Runnable action) {
            findPreference(key).setOnPreferenceClickListener(p -> {
                action.run();
                return true;
            });
        }

        private void message(int title, String text) {
            new AlertDialog.Builder(getActivity()).setTitle(title).setMessage(text)
                    .setPositiveButton(android.R.string.ok, null).show();
        }

        private String licenses() {
            StringBuilder all = new StringBuilder();
            for (String name : new String[]{"WM", "WM-GERMAN", "SCOWL", "AOSP", "UNICODE"}) {
                try (BufferedReader in = new BufferedReader(new InputStreamReader(
                        getActivity().getAssets().open(name + "-LICENSE.txt"), StandardCharsets.UTF_8))) {
                    if (all.length() > 0) all.append("\n\n———\n\n");
                    all.append(in.lines().collect(Collectors.joining("\n")).trim());
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            return all.toString();
        }
    }
}
