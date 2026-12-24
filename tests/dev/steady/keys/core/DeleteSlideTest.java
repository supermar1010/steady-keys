package dev.steady.keys.core;

public final class DeleteSlideTest {
    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    private static void distance() {
        for (float density : new float[]{1, 2.625f, 3.5f}) {
            DeleteDrag drag = new DeleteDrag(density);
            float x = 380*density;
            drag.start(x);
            check(drag.move(x+30*density)==0 && drag.move(x-33.9f*density)==0, "tap jitter");
            check(drag.move(x-34.1f*density)==1 && drag.move(x-61*density)==1 && drag.move(x-91*density)==3, "one word per step");
            check(drag.move(x-81*density)==3 && drag.move(x-79*density)==2, "hysteresis");
            check(drag.move(x-89*density)==2 && drag.move(x-91*density)==3, "no early return");
            check(drag.move(x-25*density)==1 && drag.move(x-23*density)==0, "back to start");
            check(drag.move(x+90*density)==0 && drag.move(x-345*density)==12, "fast sweep");
            drag.start(x);
            check(drag.move(x)==0, "reset");
        }
    }

    private static DeleteRange range(String text) {
        return DeleteRange.of(new EditorContext(text,0,text.length(),text.length()));
    }

    /** Pipes mark every expected stop, the caret included. */
    private static void stops(String marked) {
        String text = marked.replace("|","");
        DeleteRange range = range(text);
        int stop = text.length(), n = 0;
        for (int i=marked.length()-1; i>=0; i--) {
            if (marked.charAt(i)!='|') { stop--; continue; }
            check(range.from(n)==stop && range.clamp(n)==n, marked+" at "+n);
            check(range.before(n)==text.length()-stop && range.to()==text.length(), marked);
            n++;
        }
        check(range.clamp(n)==n-1 && range.clamp(-1)==0, marked+" extra stops");
    }

    private static void words() {
        stops("|one |two |three|");
        stops("|schöne |Grüße |aus |Köln  |");
        stops("|we |don’t |can't |");
        stops("|scho\u0308n |da|");
        stops("|go |🐈 |👩‍👩‍👧|👍🏿|");
        stops("|one|\n|\n|two|");
        stops("|wait|.|.|. |so|?|");
        stops("|   |");
        check(range("")==null && DeleteRange.of(null)==null, "nothing to delete");
        check(DeleteRange.of(new EditorContext("one two",-1,7,7))==null, "unknown offset");
    }

    private static void windows() {
        var cut = DeleteRange.of(new EditorContext("lf a word",50,9,9));
        check(cut.clamp(9)==2 && cut.from(2)==53 && cut.to()==59, "truncated word");
        check(DeleteRange.of(new EditorContext("ragment",50,7,7))==null, "only a fragment");

        var selected = DeleteRange.of(new EditorContext("one two three",0,5,9));
        check(selected.from(0)==5 && selected.from(1)==5 && selected.from(2)==4 && selected.from(3)==0 &&
                selected.clamp(9)==3 && selected.to()==9 && selected.before(3)==5, "existing selection");
        var atStart = DeleteRange.of(new EditorContext("one two",0,0,3));
        check(atStart.clamp(9)==1 && atStart.from(1)==0, "selection without words before it");
    }

    private static void verified() {
        var range = DeleteRange.of(new EditorContext("one two three. Next",10,13,13));
        check(range.shown(new EditorContext("one two three. Next",10,13,13),0), "untouched");
        check(range.shown(new EditorContext("one two three",10,4,13),2), "highlighted");
        check(range.shown(new EditorContext("ore one two three",6,8,17),2), "wider window");
        check(!range.shown(new EditorContext("one two three",10,13,13),2), "selection refused");
        check(!range.shown(new EditorContext("one two three",10,4,12),2), "caret moved");
        check(!range.shown(new EditorContext("one twu three",10,4,13),2), "text changed");
        check(!range.shown(new EditorContext("one two three",11,4,13),2), "text shifted");
        check(!range.shown(new EditorContext("one two three",-1,4,13),2) && !range.shown(null,2), "hidden text");
    }

    public static void main(String[] args) {
        distance();
        words();
        windows();
        verified();
        System.out.println("Passed backspace slide steps, hysteresis, word stops, selections and stale text");
    }
}
