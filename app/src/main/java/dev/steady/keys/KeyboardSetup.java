package dev.steady.keys;

import android.content.*;
import android.os.Build;
import android.provider.Settings;
import android.view.inputmethod.*;

/** Whether Android has this keyboard turned on and in use. Only the person can change either. */
final class KeyboardSetup {
    private static boolean ours(Context context, ComponentName name) {
        return new ComponentName(context, SteadyIme.class).equals(name);
    }

    static boolean enabled(Context context) {
        for (InputMethodInfo ime : context.getSystemService(InputMethodManager.class).getEnabledInputMethodList())
            if (ours(context, ime.getComponent())) return true;
        return false;
    }

    static boolean selected(Context context) {
        if (Build.VERSION.SDK_INT >= 34) {
            InputMethodInfo current = context.getSystemService(InputMethodManager.class).getCurrentInputMethodInfo();
            return current != null && ours(context, current.getComponent());
        }
        String id = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return id != null && ours(context, ComponentName.unflattenFromString(id));
    }

    static void open(Context context) {
        if (enabled(context)) context.getSystemService(InputMethodManager.class).showInputMethodPicker();
        else context.startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
    }
}
