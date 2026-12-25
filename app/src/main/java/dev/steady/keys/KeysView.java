package dev.steady.keys;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.os.SystemClock;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import dev.steady.keys.core.Board;
import dev.steady.keys.core.Variants;
import dev.steady.keys.core.TextEdits;
import dev.steady.keys.core.Crossing.Sample;
import dev.steady.keys.core.Crossing.Trace;
import dev.steady.keys.core.Board.Key;
import dev.steady.keys.core.CursorDrag;
import dev.steady.keys.core.DeleteDrag;
import dev.steady.keys.core.ShiftState;
import dev.steady.keys.core.Swipe;
import dev.steady.keys.core.SwipeGate;
import dev.steady.keys.core.SwipeTrail;
import java.util.*;
import static dev.steady.keys.core.Board.*;

/** Rendering, taps and swipe templates all use the exact same Board rectangles. */
@SuppressLint("ViewConstructor") // Built in code with a mandatory listener.
final class KeysView extends View {
    interface Listener {
        void tap(String key, ShiftState.Mode mode, Board.Point point);
        void startStroke();
        void swipe(Swipe stroke, ShiftState.Mode mode);
        void choose(int index);
        void beginCursor();
        void cursor(CursorDrag.Direction direction, int count);
        void endCursor();
        /** False leaves backspace to its taps and repeats. */
        boolean beginDelete();
        void selectWords(int count);
        void endDelete(boolean lifted);
    }

    private final int panel, ink, accent, secondary, divider, keyColor, functionColor, downColor,
            onAccent, brand, trailColor;
    private final ShiftState shift = new ShiftState();
    private ShiftState.Mode letterMode = ShiftState.Mode.AUTO;
    private final Drawable smile, shiftOff, shiftOn, returnKey;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable mark;
    private final String name;
    private final float density = getResources().getDisplayMetrics().density;
    private final CursorDrag drag = new CursorDrag(density);
    private final DeleteDrag slide = new DeleteDrag(density);
    private final SwipeGate gate = new SwipeGate(density);
    private boolean navigating, searching;
    private boolean erasing, slideRefused;
    private float spaceX, spaceY, pressX, pressY;
    final AlternateStrip alternates;
    private boolean layoutButton;
    final ReplayLog log = new ReplayLog();
    ReplayLog.Action actionRecord;
    private ReplayLog.Action replay;
    private long replayTime;
    private boolean resultVisible;
    void replay(ReplayLog.Action a, long millis) {
        replayTime=millis;
        boolean result=a.legacy || millis>=a.duration();
        if (replay==a && resultVisible==result) { invalidate(); return; }
        resultVisible=result;
        replay=a;
        layoutButton=true;
        board=LAYERS.get(a.layer);
        automatic=a.upper;
        allowSwipe=true;
        Sample down=a.path.get(0);
        Key start=board.hit(down.x(),down.y());
        String where="Touch outside keys";
        if (start!=null) {
            float dx=(down.x()-start.center().x())/start.width();
            float dy=down.y()-start.center().y();
            where=Math.abs(dx)<.05f && Math.abs(dy)<.05f ? "At key center" :
                    Math.round(Math.abs(dx)*100)+"% "+(dx<0 ? "left" : "right")+" · "+
                    Math.round(Math.abs(dy)*100)+"% "+(dy<0 ? "above" : "below")+" center";
        }
        show(where,result ? a.choices : a.beforeChoices);
    }
    private final SwipeTrail trail = new SwipeTrail(density);
    private final SwipeTrail.Sink trailSink = this::trailPoint;
    private final Path ribbon = new Path();
    private float lastX, lastY, lastRadius;
    private final Swipe.Builder stroke = new Swipe.Builder();
    private final Listener listener;
    private final boolean practice;
    private final Recorder recorder;
    private long downTime;

    /** Game calibration data is separate from opt-in diagnostic playback. */
    static final class Recorder {
        final ArrayList<Sample> samples = new ArrayList<>();
        final java.util.function.Consumer<Trace> receive;
        final Runnable undo;
        Recorder(java.util.function.Consumer<Trace> receive, Runnable undo) {
            this.receive = receive;
            this.undo = undo;
        }
    }
    private Board board = LETTERS, primary = LETTERS;
    private boolean automatic, gliding, announced, repeated, allowSwipe;
    private boolean finishing; // The symbol page closes at the next space.
    private boolean number; // The last key on the symbol page was a digit.
    private Key pressed;
    private int pointer = -1, slot = -1;
    private float col, strip, row;
    private String[] choices = {}, touchedChoices;
    private boolean stale; // The choices belong to the text before the last edit.
    private String hint = "";
    private String action = "↵";

    KeysView(Context context, Listener listener, boolean practice) {
        this(context, listener, practice, null);
    }

    KeysView(Context context, Recorder recorder) {
        this(context, null, false, recorder);
    }

    private KeysView(Context context, Listener listener, boolean practice, Recorder recorder) {
        super(context);
        this.recorder = recorder;
        alternates = recorder == null ? new AlternateStrip(context) : null;
        this.listener = listener;
        this.practice = practice;
        panel = context.getColor(R.color.panel);
        ink = context.getColor(R.color.key_ink);
        accent = context.getColor(R.color.key_accent);
        secondary = context.getColor(R.color.key_secondary);
        divider = context.getColor(R.color.key_divider);
        keyColor = context.getColor(R.color.key_surface);
        functionColor = context.getColor(R.color.key_function);
        downColor = context.getColor(R.color.key_down);
        onAccent = context.getColor(R.color.on_accent);
        brand = context.getColor(R.color.key_brand);
        trailColor = context.getColor(R.color.trail);
        returnKey = context.getDrawable(R.drawable.return_key);
        shiftOff = context.getDrawable(R.drawable.shift);
        shiftOn = context.getDrawable(R.drawable.shift_on);
        smile = context.getDrawable(R.drawable.smile);
        mark = context.getDrawable(R.drawable.mark).mutate();
        ColorMatrix gray = new ColorMatrix();
        gray.setSaturation(0);
        if (!getResources().getBoolean(R.bool.light_keyboard)) {
            // Invert the monochrome mark for a faint light stroke on charcoal.
            gray.postConcat(new ColorMatrix(new float[]{
                    -1,0,0,0,255, 0,-1,0,0,255, 0,0,-1,0,255, 0,0,0,1,0}));
        }
        mark.setColorFilter(new ColorMatrixColorFilter(gray));
        mark.setAlpha(55);
        name = context.getString(recorder == null ? R.string.languages : R.string.app_name);
        setBackgroundColor(panel);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
    }

    void configure(Board layout, boolean enableSwipe, String enter, boolean layoutButton) {
        this.layoutButton = layoutButton;
        cancel();
        searching = finishing = number = false;
        primary = layout == SYMBOLS ? LETTERS : layout;
        showBoard(layout);
        requestLayout(); // A password has one more row.
        shift.clear();
        allowSwipe = enableSwipe;
        action = enter;
        show("", new String[0]);
    }

    void search(boolean enabled) {
        cancel();
        searching = enabled;
        finishing = false;
        shift.clear();
        showBoard(LETTERS);
        invalidate();
    }

    void setAutomatic(boolean value) {
        if (automatic != value) {
            automatic = value;
            invalidate();
        }
    }

    private void showBoard(Board next) {
        board = next;
        fitRows();
    }

    /** Digits only have a second character in the row above the letters, not on the symbol pages. */
    private boolean shifts(Key key) {
        return key.letter() || board == PASSWORD && !shifted(key.value()).equals(key.value());
    }

    private boolean upper() {
        return shift.lit(!searching && automatic) || (pressed != null && shifts(pressed) &&
                (letterMode == ShiftState.Mode.INITIAL || letterMode == ShiftState.Mode.CAPS));
    }

    int settingsWidth() { return !log.game && (listener != null || replay!=null) ? Math.round(44 * density) : 0; }
    int stripHeight(int height) { return Math.round(Math.min(46 * density, height * .2f)); }

    void show(String message, String... words) {
        if (log.armed) log.strip(words);
        choices = words;
        stale = false;
        hint = message;
        invalidate();
    }

    /** Leaves outdated words on the strip until the next ones, out of reach and out of the log. False if there are none. */
    boolean hold() {
        if (choices.length == 0) return false;
        if (log.armed) log.strip(new String[0]);
        stale = true;
        return true;
    }

    float columnPixels() { return col; }
    float rowPixels() { return row; }

    int desiredHeight() {
        int screen = getResources().getDisplayMetrics().heightPixels;
        // Every row is 59 dp, below a strip of 46 dp. The symbol pages keep the height of the letters.
        return (int) Math.min((46 + 59 * primary.rows) * density, screen * (practice ? .44f : .51f));
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), resolveSize(desiredHeight(), h));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        cancel();
        fitRows();
    }

    private void fitRows() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        col = w / 10f;
        strip = Math.min(46 * density, h * .2f);
        row = (h - strip) / board.rows;
        // An inward drag from P or Q can otherwise be intercepted as system Back.
        // Supply local coordinates before DOWN. The three rows of letters span at most 177 dp,
        // below Android's 200 dp per-edge limit for an ordinary activity.
        int top = (int) Math.floor(strip + (board.rows - 4) * row);
        int bottom = (int) Math.ceil(strip + (board.rows - 1) * row);
        int edge = (int) Math.ceil(col);
        setSystemGestureExclusionRects(List.of(
                new Rect(0, top, edge, bottom),
                new Rect(w - edge, top, w, bottom)));
    }

    private void label(Canvas c, String s, float x, float y, float width, float sp, int color, boolean bold) {
        paint.setColor(color);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        paint.setTextSize(Math.min(density * sp, row * .57f));
        float size = paint.measureText(s);
        if (size > width) paint.setTextSize(paint.getTextSize() * width / size);
        c.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private String caption(String value) {
        return switch (value) {
            case DELETE -> "⌫";
            case MODE -> primary == PHONE ? (board == PHONE ? "#+=" : "123") : board == primary ? "?123" : "ABC";
            case MORE -> board == SYMBOLS || board == OLD_SYMBOLS ? "=\\<" : "?123";
            case EMOJI -> searching ? "ABC" : "’";
            case ENTER -> searching ? "Find" : action;
            case ".com" -> value;
            default -> !upper() ? value : board == PASSWORD ? shifted(value).toUpperCase(Locale.ROOT) :
                    value.toUpperCase(Locale.ROOT);
        };
    }

    // Faint monochrome branding, independent of the launcher icon.
    private void spacebar(Canvas canvas, float cx, float cy, float width) {
        if (navigating) {
            label(canvas, "←   Cursor   →", cx, cy, width - 12*density, 16, accent, true);
            return;
        }
        float icon = Math.min(23 * density, Math.min(row * .5f, width * .4f));
        float gap = 7 * density;
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(Math.min(14 * density, row * .36f));
        float text = paint.measureText(name);
        float room = width - icon - gap - 18 * density;
        boolean showName = room >= text * .75f;
        float left = cx - (icon + (showName ? gap + Math.min(room, text) : 0)) / 2;
        mark.setBounds(Math.round(left), Math.round(cy - icon / 2),
                Math.round(left + icon), Math.round(cy + icon / 2));
        mark.draw(canvas);
        if (showName) {
            label(canvas, name, left + icon + gap + Math.min(room, text) / 2, cy,
                    room, paint.getTextSize() / density, brand, true);
        }
    }

    // Keep the winner in the middle and alternatives on either side even when
    // the decoder abstains from filling a slot. This permutation is its own inverse.
    private static int swapFirstTwo(int index) { return index < 2 ? 1 - index : index; }

    private float stripEnd() { return getWidth() - (layoutButton || log.armed && !log.game ? 48*density : 0); }

    private int choiceAt(float x) {
        if (searching || stale || x < settingsWidth() || x >= stripEnd()) return -1;
        int index = swapFirstTwo((int) (3 * (x-settingsWidth()) / (stripEnd()-settingsWidth())));
        return index < choices.length ? index : -1;
    }

    @Override protected void onDraw(Canvas c) {
        float w = stripEnd();
        float inset = settingsWidth();
        if (navigating || choices.length == 0) {
            label(c, navigating ? "Drag to move the cursor" : hint, (w+inset)/2, strip / 2,
                    w - inset - 20 * density, 14, secondary, false);
        } else {
            float section = (w-inset) / 3;
            paint.setColor(divider);
            for (int i = 1; i <= 2; i++)
                c.drawRect(inset+i * section, strip * .3f, inset+i * section + density, strip * .7f, paint);
            for (int i = 0; i < choices.length; i++) {
                label(c, choices[i], inset+(swapFirstTwo(i) + .5f) * section, strip / 2,
                        section - 16 * density, 17, i == 0 ? accent : ink, i == 0);
            }
        }
        for (Key key : board.keys) {
            float x = col * key.left(), y = strip + row * key.row(), wide = col * key.width();
            float dx = 2 * density, dy = 3 * density;
            String value = key.value();
            boolean active = ENTER.equals(value) || (SHIFT.equals(value) && upper());
            boolean special = value.length() > 1;
            paint.setColor(pressed == key && !gliding ? downColor :
                    active ? accent : special ? functionColor : keyColor);
            c.drawRoundRect(x + dx, y + dy, x + wide - dx, y + row - dy,
                    9 * density, 9 * density, paint);
            if (" ".equals(value)) {
                spacebar(c, x + wide / 2, y + row / 2, wide);
                continue;
            }
            if (ENTER.equals(value) && "↵".equals(action) && !searching) {
                int r = Math.round(Math.min(14*density, row*.34f));
                int cx = Math.round(x+wide/2), cy = Math.round(y+row/2);
                returnKey.setBounds(cx-r,cy-r,cx+r,cy+r);
                returnKey.draw(c);
                continue;
            }
            if (SHIFT.equals(value) || EMOJI.equals(value) && !searching && (allowSwipe || recorder != null)) {
                Drawable icon = SHIFT.equals(value) ? (active ? shiftOn : shiftOff) : smile;
                int radius = Math.round(Math.min((icon == smile ? 12 : 13) * density, Math.min(wide,row) * .35f));
                int cx = Math.round(x + wide/2), cy = Math.round(y + row/2);
                icon.setBounds(cx-radius, cy-radius, cx+radius, cy+radius);
                icon.draw(c);
                continue;
            }
            if (recorder == null && key.letter() && row >= 34*density) {
                String corner = Variants.hint(value, upper());
                float half = corner.length() > 1 ? 14*density : 10*density;
                label(c, corner, x + wide - half, y + Math.min(13*density, row*.21f),
                        wide*.6f, Math.min(10, row*.19f/density), (secondary & 0xffffff) | 0x90000000, false);
            }
            if (PAD.equals(value)) {
                float line = Math.min(8*density, row*.16f);
                label(c, "1 2", x + wide/2, y + row/2 - line, wide - 10*density, 14, ink, true);
                label(c, "3 4", x + wide/2, y + row/2 + line, wide - 10*density, 14, ink, true);
                continue;
            }
            String text = caption(value);
            label(c, text, x + wide / 2, y + row / 2, wide - 10 * density,
                    text.length() > 1 ? 14 : 22, active ? onAccent : ink, special && text.length() > 1);
        }
        if (gliding || trail.releasing()) {
            ribbon.rewind();
            lastRadius = 0;
            float opacity = trail.render(SystemClock.uptimeMillis(), trailSink);
            paint.setColor(trailColor);
            paint.setAlpha(Math.round(Color.alpha(trailColor) * opacity));
            c.drawPath(ribbon, paint);
            if (trail.releasing()) postInvalidateOnAnimation();
        }
        if (replay != null) drawReplay(c);
    }

    private void drawReplay(Canvas c) {
        ribbon.rewind();
        lastRadius=0;
        float x=0,y=0;
        long previous=0;
        for (int i=0;i<replay.path.size();i++) {
            Sample p=replay.path.get(i);
            float u=i==0 || p.ms()<=replayTime ? 1 :
                    (float)(replayTime-previous)/Math.max(1,p.ms()-previous);
            x+=u*(p.x()*col-x);
            y+=u*(strip+p.y()*row-y);
            trailPoint(x,y,3.5f*density);
            if (p.ms()>replayTime) break;
            previous=p.ms();
        }
        paint.setColor(trailColor);
        c.drawPath(ribbon,paint);
        paint.setColor(keyColor);
        c.drawCircle(x,y,10*density,paint);
        paint.setColor(accent);
        c.drawCircle(x,y,7.5f*density,paint);
    }

    // Draw overlapping round joins and tapered segments as one clockwise
    // fill, so crossings share the same opacity as the rest of the trail.
    private void trailPoint(float x, float y, float radius) {
        float dx = x - lastX, dy = y - lastY;
        float length = (float)Math.hypot(dx, dy);
        if (lastRadius > 0 && length > 0) {
            float nx = dy/length, ny = -dx/length;
            ribbon.moveTo(lastX + nx*lastRadius, lastY + ny*lastRadius);
            ribbon.lineTo(x + nx*radius, y + ny*radius);
            ribbon.lineTo(x - nx*radius, y - ny*radius);
            ribbon.lineTo(lastX - nx*lastRadius, lastY - ny*lastRadius);
            ribbon.close();
        }
        ribbon.addCircle(x, y, radius, Path.Direction.CW);
        lastX = x;
        lastY = y;
        lastRadius = radius;
    }

    boolean repeatingDelete() { return repeated; }

    private final Runnable repeatDelete = new Runnable() {
        @Override public void run() {
            if (pressed == null || !DELETE.equals(pressed.value())) return;
            repeated = true;
            listener.tap(DELETE_WORD, ShiftState.Mode.AUTO,null);
            postDelayed(this, TextEdits.repeatDelay(SystemClock.uptimeMillis() - downTime));
        }
    };

    /** A shifted digit is another character. A letter gets its capital later. */
    private String symbol(Key key) {
        return shifts(key) && !key.letter() && (letterMode == ShiftState.Mode.INITIAL || letterMode == ShiftState.Mode.CAPS) ?
                shifted(key.value()) : key.value();
    }

    private final Runnable showAlternates = this::openAlternates;

    private void openAlternates() {
        if (pressed == null || gliding || navigating) return;
        boolean caps = letterMode == ShiftState.Mode.CAPS;
        String options = Variants.forKey(symbol(pressed), caps || letterMode == ShiftState.Mode.INITIAL ||
                letterMode == ShiftState.Mode.AUTO && automatic && !searching, caps);
        if (options.isEmpty()) return;
        alternates.open(options, pressX, (pressed.left()+pressed.width()/2)*col, strip+pressed.row()*row, row);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private final Runnable startCursor = () -> {
        if (pressed == null || !" ".equals(pressed.value()) || searching) return;
        navigating = true;
        beginNavigation();
        drag.start(spaceX, spaceY, android.os.SystemClock.uptimeMillis());
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    };

    private void beginNavigation() { listener.beginCursor(); }

    void cancel() {
        shift.clear();
        clearStroke();
    }

    private void clearStroke() { clearStroke(false); }

    private void clearStroke(boolean lifted) {
        log.cancel();
        actionRecord=null;
        if (lifted && gliding && ValueAnimator.areAnimatorsEnabled()) trail.release(SystemClock.uptimeMillis());
        else trail.clear();
        removeCallbacks(showAlternates);
        if (alternates != null) alternates.close();
        if (navigating) listener.endCursor();
        if (erasing) {
            erasing = false;
            listener.endDelete(false);
        }
        removeCallbacks(startCursor);
        removeCallbacks(repeatDelete);
        pressed = null;
        navigating = gliding = announced = repeated = slideRefused = false;
        pointer = slot = -1;
        touchedChoices = null;
        stroke.clear();
        if (recorder != null) recorder.samples.clear();
        ribbon.rewind();
        invalidate();
    }

    @Override public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) cancel();
    }

    @Override protected void onDetachedFromWindow() {
        cancel();
        super.onDetachedFromWindow();
    }

    private void move(float x, float y, long time) {
        if (log.armed) log.point(x/col,(y-strip)/row,time);
        if (pressed == null) return;
        if (alternates.active()) {
            alternates.move(x,y);
            return;
        }
        if (Math.abs(x-pressX) > col*.34f || Math.abs(y-pressY) > row*.3f) removeCallbacks(showAlternates);
        if (" ".equals(pressed.value())) {
            spaceX = x;
            spaceY = y;
            if (navigating) drag.moveBy(x, y, time, listener::cursor);
            return;
        }
        if (DELETE.equals(pressed.value())) {
            slideDelete(x);
            return;
        }
        if (!allowSwipe || !pressed.letter()) return;
        gate.move(x, y, time);
        if (!stroke.add(new Sample(x / col, (y - strip) / row, time - downTime))) return;
        trail.add(x, y, time);
        gliding = gate.started();
        if (gate.clear()) announce();
    }

    // Preparing for a swipe drops the state a tap needs, so wait until it cannot be one.
    private void announce() {
        if (announced) return;
        announced = true;
        listener.startStroke();
    }

    // Works from a fresh press and from a hold that already erased some words.
    private void slideDelete(float x) {
        if (slideRefused) return;
        int words = slide.move(x);
        if (!erasing) {
            if (words == 0) return;
            if (!listener.beginDelete()) { slideRefused = true; return; }
            erasing = true;
            removeCallbacks(repeatDelete);
        }
        listener.selectWords(words);
    }

    /** The key under the lifted finger, or null when another finger ends the press. */
    private void release(Key over) {
        if (pressed == null) return;
        gliding &= gate.swipe(over != null && over != pressed && over.letter());
        if (erasing) {
            actionRecord=log.finish("Delete words");
            if (actionRecord!=null) actionRecord.key=DELETE_WORD;
            erasing = false;
            listener.endDelete(true);
            return;
        }
        if (navigating) { log.finish("Move cursor"); return; }
        String value = pressed.value();
        if (log.game && EMOJI.equals(value)) value="'";
        if (repeated) {
            ReplayLog.Action held=log.finish("Delete words");
            if (held!=null) held.key=DELETE_WORD;
        }
        else if (!EMOJI.equals(value)) {
            String label = switch (value) {
                case DELETE -> "Backspace";
                case ENTER -> "Return";
                case MODE, MORE, PAD -> "Switch symbols";
                case " " -> "Space";
                default -> gliding ? "Swipe" : "Tap  ·  " + caption(value);
            };
            actionRecord=log.finish(label);
            if (actionRecord!=null) actionRecord.key=value;
        }
        if (alternates.active()) {
            String choice = alternates.choice();
            if (actionRecord!=null) actionRecord.label=choice==null ? "Cancelled" : "Hold  ·  "+choice;
            if (choice != null) sendKey(choice, ShiftState.Mode.AUTO);
        } else if (gliding) {
            announce();
            listener.swipe(stroke.finish(), letterMode);
        } else if (MODE.equals(value)) {
            showBoard(board == primary ? SYMBOLS : primary);
            finishing = number = false;
            shift.clear();
        } else if (MORE.equals(value)) showBoard(board == SYMBOLS ? EXTRA : SYMBOLS);
        else if (PAD.equals(value)) showBoard(NUMBERS);
        else if (!repeated) {
            if (EMOJI.equals(value) && !searching && !allowSwipe) value = "'";
            else value = symbol(pressed);
            sendKey(value, pressed.letter() ? letterMode : ShiftState.Mode.AUTO);
        }
    }

    private void sendKey(String value, ShiftState.Mode mode) {
        Board.Point point=board==LETTERS && !searching && !alternates.active() && value.length()==1
                ? new Board.Point(pressX/col,(pressY-strip)/row) : null;
        listener.tap(value, mode, point);
        // Keep numeric separators, code, passwords and special layouts on their page.
        if (!allowSwipe && !log.game || searching || board == primary) return;
        if (" ".equals(value) || ENTER.equals(value)) {
            if (finishing) showLetters();
            number = false;
        } else if (value.length() == 1 && Character.isDigit(value.charAt(0))) {
            number = true;
            finishing = false;
        } else if (value.length() == 1 && board != NUMBERS) {
            // Letters usually follow a mark. Inside a number, as in 9:30, wait for the next digit or the space.
            if (!number || !joinsDigits(value)) showLetters();
            else finishing = true;
            number = false;
        }
    }

    private void showLetters() {
        showBoard(primary);
        finishing = number = false;
    }

    // Capture batched historical events and repeated coordinates before normal filtering.
    // A miss can start on a non-letter or in a gap, or stop outside the keyboard.
    private void recordPoint(float x, float y, long time) {
        float u = x / col, v = (y - strip) / row;
        trail.add(x, y, time);
        if (!recorder.samples.isEmpty()) {
            Sample start = recorder.samples.get(0);
            gliding |= Math.hypot(u - start.x(), v - start.y()) >= .18;
        }
        recorder.samples.add(new Sample(u, v, time - downTime));
    }

    private boolean recordEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
            cancel();
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            cancel();
            if (event.getY() < strip) return true;
            downTime = event.getEventTime();
            pressed = board.hit(event.getX() / col, (event.getY() - strip) / row);
        } else if (recorder.samples.isEmpty()) return true;
        for (int h = 0; h < event.getHistorySize(); h++)
            recordPoint(event.getHistoricalX(h), event.getHistoricalY(h), event.getHistoricalEventTime(h));
        recordPoint(event.getX(), event.getY(), event.getEventTime());
        if (action == MotionEvent.ACTION_UP) {
            Trace trace = new Trace(col, row, recorder.samples);
            boolean undo = !gliding && pressed != null && DELETE.equals(pressed.value());
            clearStroke(true);
            if (undo) recorder.undo.run();
            else recorder.receive.accept(trace);
        }
        invalidate();
        return true;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (listener == null && recorder == null) return false;
        if (log.game && e.getActionMasked()==MotionEvent.ACTION_DOWN && log.size()>=log.count) {
            show("Sentence full · tap Save above");
            return true;
        }
        if (recorder != null) return recordEvent(e);
        int type = e.getActionMasked();
        if (type == MotionEvent.ACTION_CANCEL) {
            cancel();
            return true;
        }
        int changed = e.getActionIndex();
        int id = e.getPointerId(changed);
        boolean up = type == MotionEvent.ACTION_UP || type == MotionEvent.ACTION_POINTER_UP;
        if (type == MotionEvent.ACTION_DOWN || type == MotionEvent.ACTION_POINTER_DOWN) {
            if (erasing) {
                // A second finger calls the slide off.
                clearStroke();
                if (type == MotionEvent.ACTION_POINTER_DOWN) return true;
            }
            float x = e.getX(changed), y = e.getY(changed);
            Key key = y < strip ? null : board.hit(x / col, (y - strip) / row);
            if (pointer != -1 && (key == null || !SHIFT.equals(key.value()))) {
                if (gliding && gate.clear() || navigating || alternates.active()) return true;
                Board previous = board;
                release(null);
                // A second finger can land before the punctuation key is lifted.
                if (board != previous && y >= strip) key = board.hit(x / col, (y - strip) / row);
                clearStroke();
            }
            if (key != null && SHIFT.equals(key.value())) {
                if (!shift.held()) shift.press(id, e.getEventTime());
                invalidate();
                return true;
            }
            if (trail.releasing()) trail.clear();
            pointer = id;
            downTime = e.getEventTime();
            if (!searching && log.armed) log.start(board, upper(), downTime,stale ? new String[0] : choices);
            if (y < strip) {
                if (log.armed) log.point(x/col,(y-strip)/row,downTime);
                touchedChoices = choices;
                slot = choiceAt(x);
            } else {
                pressed = key;
                pressX = x;
                pressY = y;
                slide.start(x);
                gate.start(x, y, downTime);
                if (pressed != null && pressed.value().length()==1 && !" ".equals(pressed.value()))
                    postDelayed(showAlternates, 370);
                if (pressed != null && shifts(pressed)) letterMode = shift.letterDown();
                if (pressed != null && DELETE.equals(pressed.value())) postDelayed(repeatDelete, 400);
                if (pressed != null && " ".equals(pressed.value()) && !searching) postDelayed(startCursor, 260);
                move(x, y, e.getEventTime());
            }
        } else if (up && shift.owns(id)) {
            shift.release(e.getEventTime(), automatic && !searching);
        } else if (pointer != -1) {
            int active = e.findPointerIndex(pointer);
            if (active < 0) return true;
            for (int i = 0; i < e.getHistorySize(); i++)
                move(e.getHistoricalX(active, i), e.getHistoricalY(active, i), e.getHistoricalEventTime(i));
            float x = e.getX(active), y = e.getY(active);
            move(x, y, e.getEventTime());
            if (up && active == changed) {
                if (touchedChoices == choices && slot >= 0 && slot < choices.length && y < strip &&
                        choiceAt(x) == slot) {
                    actionRecord=log.finish("Pick  ·  "+choices[slot]);
                    if (actionRecord!=null) { actionRecord.choices=choices; actionRecord.key="pick"; }
                    listener.choose(slot);
                    if (finishing) showLetters();
                }
                else release(board.hit(x / col, (y - strip) / row));
                clearStroke(true);
            }
        }
        invalidate();
        return true;
    }
}
