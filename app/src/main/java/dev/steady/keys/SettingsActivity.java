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
            TypingProfile learned = new TypingProfile(context);
            int taps = learned.tapCount(), corrections = learned.correctionCount();
            Preference forget = findPreference("forget");
            forget.setEnabled(taps > 0 || corrections > 0);
            forget.setSummary(taps == 0 && corrections == 0 ? getString(R.string.learn_none) :
                    getString(R.string.learn_detail,
                            getResources().getQuantityString(R.plurals.learn_taps, taps, taps),
                            getResources().getQuantityString(R.plurals.learn_corrections, corrections, corrections)));
        }

        // Clearing is explicit and immediate. The keyboard picks up the empty profile on its next session.
        private void forget() {
            new AlertDialog.Builder(getActivity())
                    .setTitle(R.string.learn_forget_ask)
                    .setMessage(R.string.learn_forget)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.learn_forgotten, (d, which) -> {
                        new TypingProfile(getActivity()).forget();
                        refresh();
                    })
                    .show();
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
