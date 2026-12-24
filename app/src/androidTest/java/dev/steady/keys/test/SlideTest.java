package dev.steady.keys.test;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.Arrays;
import static android.view.MotionEvent.*;
import static android.view.accessibility.AccessibilityNodeInfo.*;

/** Backspace slides from the selected system keyboard into EditorActivity, on the 1440 x 3120 emulator. */
public final class SlideTest extends Instrumentation {
    private static final int X=1330, Y=2640, FIRST=119, STEP=98, FIELD=238; // 34 dp, then 28 dp per word. 68 dp per field.
    private static final String TEXT="Hello schöne Grüße, don’t 🐈 stop\nnow please";
    private long down;
    private int checks;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private void touch(int action, float... points) {
        int count=points.length/2;
        PointerProperties[] fingers=new PointerProperties[count];
        PointerCoords[] coords=new PointerCoords[count];
        for (int i=0;i<count;i++) {
            fingers[i]=new PointerProperties();
            fingers[i].id=i;
            fingers[i].toolType=TOOL_TYPE_FINGER;
            coords[i]=new PointerCoords();
            coords[i].x=points[2*i];
            coords[i].y=points[2*i+1];
            coords[i].pressure=1;
            coords[i].size=.1f;
        }
        long now=SystemClock.uptimeMillis();
        if (action==ACTION_DOWN) down=now;
        MotionEvent e=MotionEvent.obtain(down,now,action,count,fingers,coords,0,0,1,1,0,0,
                InputDevice.SOURCE_TOUCHSCREEN,0);
        try {
            if (!getUiAutomation().injectInputEvent(e,true)) throw new AssertionError("touch rejected");
        } finally { e.recycle(); }
        SystemClock.sleep(16);
    }

    private void tap(float x, float y) { touch(ACTION_DOWN,x,y); touch(ACTION_UP,x,y); }

    private static float at(float words) { return X-Math.min(words,1)*FIRST-Math.max(0,words-1)*STEP; }

    /** Glide through every intermediate position, like a finger. */
    private void slide(float from, float to) {
        int n=Math.max(1,Math.round(Math.abs(to-from)*3));
        for (int i=1;i<=n;i++) touch(ACTION_MOVE,at(from+(to-from)*i/n),Y+3*(i%2));
    }

    // Take the first word at once, so a slow emulator cannot reach the 400 ms repeat first.
    private void press(float words) {
        touch(ACTION_DOWN,X,Y);
        touch(ACTION_MOVE,at(1.1f),Y);
        slide(1.1f,words);
    }
    private void lift(float words) { touch(ACTION_UP,at(words),Y); }

    private AccessibilityNodeInfo field() {
        for (int i=0;i<50;i++) {
            // The active window is whichever was touched last, so search them all.
            for (var window:getUiAutomation().getWindows()) {
                AccessibilityNodeInfo root=window.getRoot(), node=root==null ? null : root.findFocus(FOCUS_INPUT);
                if (node!=null && node.refresh()) return node;
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("no focused field");
    }

    private void focus(int index) {
        for (int i=0;i<10;i++) {
            tap(500,246+FIELD*index);
            SystemClock.sleep(1000);
            if (getUiAutomation().getWindows().stream()
                    .anyMatch(w -> w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD)) return;
        }
        throw new AssertionError("no keyboard");
    }

    private void set(String text, int from, int to) {
        Bundle value=new Bundle(), range=new Bundle();
        value.putCharSequence(ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text);
        range.putInt(ACTION_ARGUMENT_SELECTION_START_INT,from);
        range.putInt(ACTION_ARGUMENT_SELECTION_END_INT,to);
        AccessibilityNodeInfo node=field();
        node.performAction(ACTION_SET_TEXT,value);
        node.performAction(ACTION_SET_SELECTION,range);
        SystemClock.sleep(250);
    }

    private void set(String text) { set(text,text.length(),text.length()); }

    /** Brackets mark a selection, a pipe the caret. */
    private void expect(String step, String expected) {
        SystemClock.sleep(200);
        AccessibilityNodeInfo node=field();
        String s=node.getText()==null || node.isShowingHintText() ? "" : node.getText().toString();
        int a=Math.max(0,node.getTextSelectionStart()), b=Math.max(0,node.getTextSelectionEnd());
        String found=a==b ? s.substring(0,a)+"|"+s.substring(a) :
                s.substring(0,a)+"["+s.substring(a,b)+"]"+s.substring(b);
        if (!found.equals(expected)) throw new AssertionError(step+": expected "+expected+", found "+found);
        checks++;
    }

    private void slides(String name) {
        set(TEXT);
        press(1.3f);
        expect(name+" one word",TEXT.substring(0,38)+"[please]");
        slide(1.3f,4.3f);
        expect(name+" four stops","Hello schöne Grüße, don’t 🐈 [stop\nnow please]");
        slide(4.3f,6.3f);
        expect(name+" six stops","Hello schöne Grüße, [don’t 🐈 stop\nnow please]");
        slide(6.3f,2.3f);
        expect(name+" shrink","Hello schöne Grüße, don’t 🐈 stop\n[now please]");
        slide(2.3f,7.3f);
        lift(7.3f);
        expect(name+" delete","Hello schöne Grüße|");
        // More travel than words stops at the start of the field.
        press(9);
        expect(name+" everything","[Hello schöne Grüße]");
        slide(9,0);
        expect(name+" back","Hello schöne Grüße|");
        lift(0);
        expect(name+" nothing deleted","Hello schöne Grüße|");
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            var service=getUiAutomation().getServiceInfo();
            service.flags|=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            getUiAutomation().setServiceInfo(service);
            getUiAutomation().performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            SystemClock.sleep(1000);
            getContext().startActivity(new Intent().setClassName(getContext().getPackageName(),"dev.steady.keys.test.EditorActivity")
                    .putExtra("slide",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            SystemClock.sleep(2000);
            focus(0);
            slides("text");

            set("one two three four five six seven eight nine ten");
            touch(ACTION_DOWN,X,Y);
            SystemClock.sleep(480);
            slide(0,2.3f);
            SystemClock.sleep(200);
            // One word has gone by now, or a few on a slow emulator. Two more are highlighted.
            String held=field().getText().toString();
            int cut=held.length();
            for (int i=0;i<2;i++) cut=held.lastIndexOf(' ',cut-2)+1;
            if (held.endsWith("ten")) throw new AssertionError("hold did not repeat");
            String marked=held.substring(0,cut)+"["+held.substring(cut)+"]";
            expect("hold then slide",marked);
            SystemClock.sleep(600);
            expect("repeats stopped",marked);
            lift(2.3f);
            expect("hold and slide deletes",held.substring(0,cut)+"|");
            set("one two three four five six seven eight nine ten");
            touch(ACTION_DOWN,X,Y);
            SystemClock.sleep(480);
            slide(0,.4f);
            touch(ACTION_UP,at(.4f),Y);
            SystemClock.sleep(200);
            held=field().getText().toString();
            if (held.endsWith("ten") || !held.endsWith(" ")) throw new AssertionError("plain hold "+held);

            set("go 🐈");
            touch(ACTION_DOWN,X,Y); touch(ACTION_MOVE,X-105,Y+20); touch(ACTION_UP,X-95,Y+20);
            expect("jittery tap","go |");

            set(TEXT);
            press(3.3f);
            touch(ACTION_CANCEL,at(3.3f),Y);
            expect("cancelled touch",TEXT+"|");
            press(3.3f);
            touch(ACTION_POINTER_DOWN | 1<<ACTION_POINTER_INDEX_SHIFT,at(3.3f),Y,72,2228);
            expect("second finger",TEXT+"|");
            touch(ACTION_MOVE,at(5.3f),Y,72,2228);
            touch(ACTION_POINTER_UP | 1<<ACTION_POINTER_INDEX_SHIFT,at(5.3f),Y,72,2228);
            touch(ACTION_UP,at(5.3f),Y);
            expect("after second finger",TEXT+"|");

            // Shift is allowed to overlap other keys, but not a slide.
            press(2.3f);
            touch(ACTION_POINTER_DOWN | 1<<ACTION_POINTER_INDEX_SHIFT,at(2.3f),Y,108,2640);
            touch(ACTION_POINTER_UP | 1<<ACTION_POINTER_INDEX_SHIFT,at(2.3f),Y,108,2640);
            touch(ACTION_UP,at(2.3f),Y);
            expect("shift finger",TEXT+"|");

            press(2.3f);
            getUiAutomation().performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            SystemClock.sleep(500);
            expect("keyboard hidden",TEXT+"|");
            touch(ACTION_UP,at(2.3f),Y);
            expect("lift after hiding",TEXT+"|");
            focus(0);

            set("one two three four",8,13);
            press(1.3f);
            expect("selection comes first","one two [three] four");
            slide(1.3f,2.3f);
            expect("selection grows","one [two three] four");
            slide(2.3f,0);
            lift(0);
            expect("selection restored","one two [three] four");
            press(2.3f);
            lift(2.3f);
            expect("selection deleted","one | four");
            set("one two three four",4,4);
            press(1.3f);
            lift(1.3f);
            expect("text after the caret stays","|two three four");

            // The app changes its text under the finger, which also restarts the input session.
            set("one two three four");
            press(2.3f);
            set("one two three four!",8,18);
            lift(2.3f);
            SystemClock.sleep(200);
            if (!"one two three four!".contentEquals(field().getText())) throw new AssertionError("changed text deleted");
            press(1.3f);
            set("one two three four",3,3);
            slide(1.3f,3.3f);
            lift(3.3f);
            expect("moved caret kept","one| two three four");

            // Longer than the usual 128 character window.
            StringBuilder words=new StringBuilder("Start");
            for (int i=0;i<20;i++) words.append(" ausgezeichnet");
            set(words.toString());
            press(12.3f);
            lift(12.3f);
            expect("long slide",words.substring(0,words.length()-12*14+1)+"|");

            // Undoing a correction still works after a slide that deleted nothing.
            set("");
            tap(648,2228); tap(360,2228); tap(864,2434); tap(780,2840);
            SystemClock.sleep(500);
            expect("correction","The |");
            press(1.3f); slide(1.3f,0); lift(0);
            tap(X,Y);
            expect("undo correction","Teh|");
            set("They ");
            tap(648,2228); tap(360,2228); tap(864,2434);
            SystemClock.sleep(1000);
            tap(770,2040);
            expect("suggestion","They the|");
            // The slide can start while a swiped word is still being decoded.
            set("They ");
            touch(ACTION_DOWN,216,2228); touch(ACTION_MOVE,360,2228); touch(ACTION_MOVE,504,2228); touch(ACTION_UP,360,2228);
            press(2.3f); lift(2.3f);
            SystemClock.sleep(600);
            expect("slide behind a swipe","|");

            focus(1);
            set("name.last@mail");
            press(2.3f);
            expect("email","name.last[@mail]");
            lift(2.3f);
            expect("email delete","name.last|");

            // Without a document offset, or without any position at all.
            focus(3);
            slides("no offset");
            focus(4);
            set("one two three");
            press(2.3f);
            lift(2.3f);
            expect("hidden text falls back to a tap","one two thre|");

            focus(2);
            set("one two three");
            press(2.3f);
            lift(2.3f);
            SystemClock.sleep(200);
            if (field().getText().length()!=12) throw new AssertionError("password slide "+field().getText().length());

            focus(0);
            set(TEXT);
            press(2.3f);
            AccessibilityNodeInfo first=field();
            first.getParent().getChild(1).performAction(ACTION_FOCUS);
            SystemClock.sleep(500);
            touch(ACTION_UP,at(2.3f),Y);
            first.refresh();
            if (!TEXT.contentEquals(first.getText())) throw new AssertionError("field change deleted text");
            result.putString("test","PASS "+checks+" backspace slide states");
        } catch (Throwable failure) {
            result.putString("test","FAIL after "+checks+" at "+Arrays.stream(failure.getStackTrace())
                    .filter(f -> f.getMethodName().equals("onStart")).findFirst().orElse(null)+" "+failure);
        }
        finish(result.getString("test","").startsWith("PASS") ? Activity.RESULT_OK : Activity.RESULT_CANCELED,result);
    }
}
