package dev.steady.keys;

import android.content.Context;
import android.graphics.RectF;
import android.os.Build;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.TextBoundsInfo;
import dev.steady.keys.core.CursorDrag.Direction;
import dev.steady.keys.core.EditorContext;
import dev.steady.keys.core.TextEdits;

/** Spacebar navigation never dispatches focus-traversal events to the host. */
final class EditorMotion {
    private int generation, start, end;
    private interface Lines { int step(int position, boolean up); }
    private Lines lines;

    void selection(int a, int b) {
        start = Math.min(a,b);
        end = Math.max(a,b);
    }

    void begin(Context context, InputConnection ic, boolean secure) {
        finish();
        if (secure || ic == null || Build.VERSION.SDK_INT < 34) return;
        int token = generation;
        var display = context.getResources().getDisplayMetrics();
        ic.requestTextBoundsInfo(new RectF(0,0,display.widthPixels,display.heightPixels),
                context.getMainExecutor(), result -> {
                    if (generation != token) return;
                    TextBoundsInfo bounds = result.getTextBoundsInfo();
                    if (bounds != null) lines = (pos,up) -> adjacent(bounds,pos,up);
                });
    }

    void finish() { generation++; lines = null; }

    private static int adjacent(TextBoundsInfo bounds, int position, boolean up) {
        if (Build.VERSION.SDK_INT < 34) return -1;
        int first = bounds.getStartIndex(), end = bounds.getEndIndex();
        if (position < first || position > end || first == end) return -1;
        int index = Math.min(position,end-1);
        var finder = bounds.getLineSegmentFinder();
        int next = up ? finder.previousStartBoundary(index+1)-1 : finder.nextEndBoundary(index);
        if (next < first || next >= end) return -1;
        RectF box = new RectF();
        bounds.getCharacterBounds(index,box);
        float x = position == end ? box.right : box.left;
        bounds.getCharacterBounds(next,box);
        return bounds.getOffsetForPosition(x, box.centerY());
    }

    void move(InputConnection ic, EditorContext at, Direction direction, int count) {
        boolean back = direction == Direction.LEFT || direction == Direction.UP;
        int target;
        if (at == null) {
            // No text requested from passwords. Use the selection reported by the
            // editor, one step at a time so an out-of-range request cannot drift.
            if (start < 0) return;
            target = start != end ? (back ? start : end) : Math.max(0,start+(back ? -1 : 1));
            ic.setSelection(target,target);
            return;
        }
        int base = at.offset() >= 0 ? at.offset() : start - at.start();
        if (base < 0) return;
        int a = at.start(), b = at.end();
        if (lines != null && a == b && (direction == Direction.UP || direction == Direction.DOWN)) {
            while (count > 0) {
                int next = lines.step(base+a, back) - base;
                if (next < 0 || next > at.text().length() || next == a) break;
                a = b = next;
                count--;
            }
        }
        target = base + TextEdits.move(at.text(), a, b, direction, count);
        if (a != b || target != base + at.start()) {
            if (ic.setSelection(target,target)) selection(target,target);
        }
    }
}
