package dev.steady.keys.test;

import android.app.*;
import android.content.Intent;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import android.widget.EditText;
import static android.view.MotionEvent.*;

/** Two simultaneous fingers on the 1440 x 3120 SteadyTest emulator, in the practice pad. */
public final class ShiftTest extends Instrumentation {
    private long down;
    private EditText editor;
    private int keyboardOffset;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private void touch(int action, float... points) {
        long now = SystemClock.uptimeMillis();
        if (action==ACTION_DOWN) down = now;
        touchAt(now,action,points);
        SystemClock.sleep(22);
    }

    private void touchAt(long now, int action, float... points) {
        int count = points.length/2;
        PointerProperties[] fingers = new PointerProperties[count];
        PointerCoords[] coords = new PointerCoords[count];
        for (int i=0; i<count; i++) {
            fingers[i] = new PointerProperties();
            fingers[i].id = i;
            fingers[i].toolType = TOOL_TYPE_FINGER;
            coords[i] = new PointerCoords();
            coords[i].x = points[2*i];
            float y = points[2*i+1];
            coords[i].y = y < 1900 ? y : y + keyboardOffset;
            coords[i].pressure = 1;
            coords[i].size = .1f;
        }
        MotionEvent e = MotionEvent.obtain(down,now,action,count,fingers,coords,0,0,1,1,
                0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
        try {
            if (!getUiAutomation().injectInputEvent(e,true)) throw new AssertionError("touch rejected");
        } finally { e.recycle(); }
    }

    /** Straight from one point to another. The timestamps are exact however slow the emulator is. */
    private void stroke(int still, int travel, boolean lift, float x, float y, float toX, float toY) {
        down = SystemClock.uptimeMillis()-still-travel;
        touchAt(down,ACTION_DOWN,x,y);
        for (int i=1; i<=8; i++) touchAt(down+still+travel*i/8,ACTION_MOVE,x+(toX-x)*i/8,y+(toY-y)*i/8);
        if (lift) { touchAt(down+still+travel,ACTION_UP,toX,toY); SystemClock.sleep(22); }
    }

    private void tap(int x, int y) {
        touch(ACTION_DOWN,x,y);
        touch(ACTION_UP,x,y);
    }

    private void chord(int x, int y) {
        touch(ACTION_POINTER_DOWN | (1<<ACTION_POINTER_INDEX_SHIFT),108,2640,x,y);
        touch(ACTION_POINTER_UP | (1<<ACTION_POINTER_INDEX_SHIFT),108,2640,x,y);
    }

    private String value() {
        String[] text = new String[1];
        runOnMainSync(() -> text[0] = editor.getText().toString());
        return text[0];
    }

    private void expect(String expected) {
        SystemClock.sleep(300);
        String text = value();
        if (!text.equals(expected)) throw new AssertionError("Expected "+expected+", received "+text);
    }

    private void type(String sample) {
        String[] rows={"qwertzuiop","asdfghjkl","yxcvbnm"};
        for (char c:sample.toCharArray()) {
            if (c==' ') tap(780,2840);
            else if (c=='.') tap(1152,2840);
            else if (c=='?') { tap(108,2840); tap(1152,2640); }
            else for(int i=0;i<rows.length;i++) {
                int col=rows[i].indexOf(c);
                if (col>=0) tap(72*(11-rows[i].length())+144*col,2228+206*i);
            }
        }
    }

    private void clear() {
        tap(1150,906);
        SystemClock.sleep(250);
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        var prefs = getTargetContext().getSharedPreferences("keyboard",Context.MODE_PRIVATE);
        int strength=prefs.getInt("tap_correction",-1);
        boolean present = prefs.contains("sentence_caps");
        boolean original = prefs.getBoolean("sentence_caps",true);
        try {
            prefs.edit().remove("sentence_caps").putInt("tap_correction",3).commit();
            Activity activity = startActivitySync(new Intent().setClassName(getTargetContext().getPackageName(), "dev.steady.keys.PracticeActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SystemClock.sleep(800);
            tap(500,1130);
            SystemClock.sleep(700);
            runOnMainSync(() -> {
                editor = (EditText)activity.getCurrentFocus();
                // These practice coordinates were measured with a 48 dp navigation bar.
                // A gesture handle leaves more space below the practice keyboard.
                int inset = editor.getRootWindowInsets().getInsets(WindowInsets.Type.systemBars()).bottom;
                keyboardOffset = Math.round(48 * editor.getResources().getDisplayMetrics().density) - inset;
            });
            expect("They ");
            touch(ACTION_DOWN,108,2640);
            SystemClock.sleep(440);
            chord(1008,2640); chord(144,2434); chord(288,2434); chord(144,2434);
            touch(ACTION_UP,108,2640);
            tap(432,2640);
            expect("They NASAx");
            tap(108,2640); tap(720,2640); tap(720,2640);
            expect("They NASAxVv");
            clear();
            tap(144,2434);
            expect("A");
            clear();
            tap(108,2640); tap(144,2434);
            expect("a");
            clear();
            tap(108,2640); tap(1080,2228); tap(780,2840);
            expect("i "); // explicit lowercase overrides automatic sentence Shift
            clear();
            tap(75,2040); SystemClock.sleep(350);
            tap(1235,2230); tap(105,2040); SystemClock.sleep(300);
            tap(144,2434);
            expect("a");
            tap(1152,2840); tap(780,2840); tap(144,2434);
            expect("a. a");
            clear();
            // Symbols remain active for numbers and the marks inside them. Any other mark brings the letters back.
            tap(108,2840);
            tap(72,2228); tap(216,2228); tap(1152,2840); tap(360,2228);
            tap(288,2840); tap(504,2228); tap(72,2434); tap(108,2840); tap(648,2228);
            tap(576,2640); tap(792,2228);
            expect("12.3,4@5'z");
            clear();
            // Every mark closes the page.
            tap(108,2840); tap(1008,2640); tap(108,2840); tap(1008,2640); tap(108,2840); tap(1152,2640); tap(780,2840); tap(72,2228);
            expect("!!? q");
            clear();
            // Return works from the letters.
            tap(108,2840); tap(720,2640); tap(1330,2840); tap(216,2228);
            expect(":\nw");
            clear();
            // A time or a score keeps the digits, even across a space.
            tap(108,2840); tap(1224,2228); tap(720,2640); tap(360,2228); tap(1368,2228); tap(780,2840); tap(72,2228);
            expect("9:30 1");
            tap(108,2840); tap(72,2228);
            expect("9:30 1q");
            clear();
            // A space alone keeps the symbols.
            tap(108,2840); tap(864,2640); tap(360,2228); tap(108,2840); tap(780,2840); tap(504,2228);
            expect(";e 4");
            tap(108,2840); tap(108,2840); tap(432,2640); tap(648,2228);
            expect(";e 4\"t");
            clear();
            // A word chosen from the strip is finished. Letters start another, punctuation attaches.
            type("teh"); SystemClock.sleep(700); tap(770,2040);
            expect("the");
            type("dog"); SystemClock.sleep(700);
            expect("the dog");
            tap(770,2040); tap(1152,2840);
            expect("the dogs.");
            clear();
            // The mark still corrects the word before it.
            type("teh"); tap(108,2840); tap(1008,2640); tap(108,2840); tap(1008,2640); tap(780,2840); tap(72,2228);
            expect("the!! q");
            clear();
            tap(108,2840); tap(108,2640);
            touch(ACTION_DOWN,576,2640); SystemClock.sleep(430); touch(ACTION_UP,576,2640);
            tap(108,2840); tap(108,2640);
            touch(ACTION_DOWN,720,2640); SystemClock.sleep(430); touch(ACTION_UP,720,2640);
            expect("←→");
            clear();
            // The number pad stays open for digits and leads back to the symbols and the letters.
            tap(108,2840); tap(432,2840);
            tap(432,2228); tap(720,2840); tap(144,2640); tap(1008,2434); tap(1296,2434); tap(432,2434);
            tap(432,2840); tap(360,2434); tap(72,2228);
            expect("10,6 4€q");
            clear();
            // A tapped correction and the first backspace are a reversible pair.
            tap(648,2228); tap(360,2228); tap(864,2434); tap(780,2840);
            expect("the ");
            tap(1330,2640);
            expect("teh");
            tap(780,2840);
            expect("teh ");
            clear();
            type("nor al ");
            expect("normal ");
            tap(1330,2640);
            expect("nor al");
            clear();
            type("the littlw.fox ");
            expect("the little fox ");
            tap(1330,2640);
            expect("the little.fox");
            clear();
            type("novodybknows ");
            expect("nobody knows ");
            clear();
            type("were plannu g ");
            expect("were planning ");
            clear();
            type("but whatwoukd ");
            expect("but what would ");
            clear();
            // Backspace inside a word leaves the rest of the run eligible for correction.
            type("the beautidk");
            tap(1330,2640);
            type("ul ");
            expect("the beautiful ");
            clear();
            // Removing the space before a period keeps the correction. A second undo is final.
            type("the kitchem ");
            expect("the kitchen ");
            tap(1330,2640);
            expect("the kitchem");
            type(".");
            expect("the kitchen.");
            tap(1330,2640);
            expect("the kitchem");
            type(".");
            expect("the kitchem.");
            clear();
            type("they walke dthe dog ");
            expect("they walked the dog ");
            clear();
            type("i wonder what astra will do.next?");
            expect("I wonder what astra will do next?");
            clear();
            // Roll onto Q with the second finger before releasing the quote.
            tap(108,2840);
            touch(ACTION_DOWN,432,2640);
            touch(ACTION_POINTER_DOWN | (1 << ACTION_POINTER_INDEX_SHIFT),432,2640,72,2228);
            touch(ACTION_POINTER_UP | (1 << ACTION_POINTER_INDEX_SHIFT),432,2640,72,2228);
            touch(ACTION_UP,432,2640);
            expect("\"q");
            clear();
            // Sentence caps off. Only a newly typed, completed pronoun changes.
            tap(1080,2228); tap(1008,2640); tap(780,2840);
            tap(864,2434); tap(1080,2228); tap(780,2840);
            tap(1080,2228);
            expect("in hi i");
            tap(780,2840); tap(1080,2228); tap(1152,2840);
            expect("in hi I I.");
            clear();
            tap(1080,2228); tap(108,2840); tap(576,2640); tap(1152,2640);
            expect("I'm");
            clear();
            tap(1080,2228);
            touch(ACTION_DOWN,1152,2640);
            touch(ACTION_MOVE,360,2228);
            touch(ACTION_UP,648,2228);
            SystemClock.sleep(350);
            expect("I met");
            tap(1330,2640);
            expect("I");
            clear();
            tap(1080,2228);
            runOnMainSync(() -> editor.setSelection(0));
            tap(780,2840);
            expect(" i"); // moving before the letter cancels the pending change
            clear();
            // Taps that slip onto the next key stay taps, and the word still corrects.
            tap(648,2228); stroke(40,40,true,360,2228,490,2228); stroke(0,60,true,864,2434,990,2434);
            expect("teh");
            tap(780,2840);
            expect("the ");
            tap(1330,2640);
            expect("teh");
            stroke(40,40,true,864,2434,990,2434);
            expect("tehh");
            tap(1330,2640);
            expect("teh");
            clear();
            // The next finger lands while the first one slips.
            stroke(0,120,false,216,2228,345,2228);
            touch(ACTION_POINTER_DOWN | (1<<ACTION_POINTER_INDEX_SHIFT),345,2228,360,2228);
            touch(ACTION_POINTER_UP | (1<<ACTION_POINTER_INDEX_SHIFT),345,2228,360,2228);
            touch(ACTION_UP,345,2228);
            expect("we");
            clear();
            // A slip after a suggestion still starts the next word.
            type("teh"); SystemClock.sleep(700); tap(770,2040);
            stroke(40,40,true,432,2434,560,2434);
            expect("the d");
            clear();
            // Short swipes between neighbors.
            stroke(0,160,true,360,2228,504,2228);
            expect("er");
            clear();
            stroke(0,160,true,360,2228,288,2434);
            expect("es");
            clear();
            touch(ACTION_DOWN,216,2228);
            touch(ACTION_MOVE,360,2228);
            touch(ACTION_MOVE,504,2228);
            touch(ACTION_UP,360,2228);
            SystemClock.sleep(550);
            String word = value();
            if (word.isEmpty() || !Character.isLowerCase(word.charAt(0))) throw new AssertionError("swipe "+word);
            tap(75,2040); SystemClock.sleep(350);
            tap(1235,2230); tap(105,2040);
            clear();
            tap(144,2434);
            expect("A");
            // Compare to the previous 19 words over three seconds.
            runOnMainSync(() -> {
                StringBuilder phrase = new StringBuilder();
                for (int i=0; i<50; i++) phrase.append("go ");
                editor.setText(phrase);
                editor.setSelection(editor.length());
            });
            touch(ACTION_DOWN,1330,2640);
            SystemClock.sleep(3000);
            touch(ACTION_UP,1330,2640);
            String remaining = value();
            int deleted = 50 - remaining.length()/3;
            if (deleted < 23 || deleted > 33 || !remaining.endsWith("go "))
                throw new AssertionError("Unexpected repeat after 3 seconds: " + remaining);
            expect(remaining); // no momentum after release
            result.putString("test", "PASS Shift, caps, pronoun I, punctuation, overlapping and slipping taps, swipes and "
                    + deleted + " words deleted in 3 seconds");

        } catch (Throwable failure) {
            result.putString("test","FAIL "+failure);
        } finally {
            if (strength<0) prefs.edit().remove("tap_correction").commit();
            else prefs.edit().putInt("tap_correction",strength).commit();
            if (present) prefs.edit().putBoolean("sentence_caps",original).commit();
            else prefs.edit().remove("sentence_caps").commit();
            finish(result.getString("test","").startsWith("PASS") ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
        }
    }
}
