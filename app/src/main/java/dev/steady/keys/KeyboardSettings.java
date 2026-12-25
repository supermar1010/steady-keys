package dev.steady.keys;

import android.content.Context;
import android.content.SharedPreferences;

final class KeyboardSettings {
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("keyboard", Context.MODE_PRIVATE);
    }
    static int correction(Context context) {
        return prefs(context).getInt("tap_correction", 2);
    }
    static void correction(Context context, int level) {
        prefs(context).edit().putInt("tap_correction", level).apply();
    }
    /** Whether ordinary typing adds to the touch model and to the record of undone corrections. */
    static boolean learning(Context context) {
        return prefs(context).getBoolean("learn_typing", true);
    }
    static void learning(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("learn_typing", enabled).apply();
    }
    /** Whether words that the keyboard got wrong or doesn't know are kept, to list and to offer them. */
    static boolean rememberWords(Context context) {
        return prefs(context).getBoolean("remember_words", true);
    }
    static boolean sentenceCaps(Context context) {
        return prefs(context).getBoolean("sentence_caps", true);
    }
    static void sentenceCaps(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("sentence_caps", enabled).apply();
    }
    /** Off hides the games, replays and snapshot controls, and stops the snapshot buffer. */
    static boolean developer(Context context) {
        return prefs(context).getBoolean("developer_tools", BuildConfig.DEBUG);
    }
    static void developer(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("developer_tools", enabled).apply();
        if (!enabled) snapshots(context, false);
    }
    static boolean snapshots(Context context) {
        return prefs(context).getBoolean("developer_snapshots", false);
    }
    static void snapshots(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("developer_snapshots", enabled).apply();
    }
    static int bufferLength(Context context) {
        return switch (prefs(context).getInt("snapshot_length", 100)) {
            case 50 -> 50;
            case 200 -> 200;
            default -> 100;
        };
    }
    static void bufferLength(Context context, int count) {
        prefs(context).edit().putInt("snapshot_length", count).apply();
    }
}
