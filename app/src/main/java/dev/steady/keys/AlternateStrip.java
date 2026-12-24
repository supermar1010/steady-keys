package dev.steady.keys;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A non-interactive overlay. KeysView retains the original pointer throughout the hold. */
@SuppressLint("ViewConstructor")
final class AlternateStrip extends View {
    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int background, foreground, accent, selected;
    private String[] items;
    private int index, initial;
    private float downX;
    private float left, top, cell, height, cancelBelow;

    AlternateStrip(Context context) {
        super(context);
        background = context.getColor(R.color.key_ink);
        foreground = context.getColor(R.color.key_surface);
        accent = context.getColor(R.color.key_down);
        selected = context.getColor(R.color.key_ink);
        setVisibility(INVISIBLE);
    }

    boolean active() { return items != null; }
    String choice() { return index < 0 ? null : items[index]; }
    void close() { items = null; setVisibility(INVISIBLE); }

    void open(String options, float downX, float center, float keyTop, float row) {
        items = new String[options.length()];
        cell = Math.min(46*dp, getWidth()/10f);
        int anchor = Math.min(items.length/2, (int)(center/cell));
        left = Math.max(0, Math.min(center-(anchor+.5f)*cell, getWidth()-items.length*cell));
        index = Math.min(items.length-1, (int)((center-left)/cell));
        this.downX = downX;
        initial = index;
        // The default stays above the pressed key, including Q and P.
        items[index] = options.substring(0,1);
        for (int step=1, n=1; n<items.length; step++) {
            if (index+step < items.length) items[index+step] = String.valueOf(options.charAt(n++));
            if (index-step >= 0) items[index-step] = String.valueOf(options.charAt(n++));
        }
        height = Math.min(46*dp, row);
        top = Math.max(0, keyTop-height);
        cancelBelow = keyTop + row*1.25f;
        setVisibility(VISIBLE);
        invalidate();
    }

    void move(float x, float y) {
        int next = y > cancelBelow || y < top-height || x < left-cell/2 || x > left+(items.length+.5f)*cell
                ? -1 : Math.max(0, Math.min(items.length-1, (int)((x-left)/cell)));
        // Preserve the default even if the hold began near a key edge.
        if (next >= 0 && y >= top+height && Math.abs(x-downX) < .32f*cell) next = initial;
        if (index != next) {
            index = next;
            invalidate();
        }
    }

    @Override protected void onDraw(Canvas c) {
        if (!active()) return;
        paint.setColor(background);
        c.drawRoundRect(left,top,left+items.length*cell,top+height,10*dp,10*dp,paint);
        paint.setTextSize(Math.min(22*dp, Math.min(height,cell)*.58f));
        paint.setTextAlign(Paint.Align.CENTER);
        float baseline = top + (height-paint.ascent()-paint.descent())/2;
        for (int i=0; i<items.length; i++) {
            float x = left+i*cell;
            if (i == index) {
                paint.setColor(accent);
                c.drawRoundRect(x+3*dp,top+3*dp,x+cell-3*dp,top+height-3*dp,7*dp,7*dp,paint);
            }
            paint.setColor(i == index ? selected : foreground);
            c.drawText(items[i], x+cell/2, baseline, paint);
        }
    }
}
