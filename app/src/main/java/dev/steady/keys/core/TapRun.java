package dev.steady.keys.core;

import dev.steady.keys.core.EditorContext.Word;
import dev.steady.keys.core.Board.Point;
import java.util.Arrays;

/** Only a continuous run of actual taps can authorize an automatic change. */
public final class TapRun {
    private EditorContext last, corrected;
    private Point[] points;
    public record Touches(Point[] tail,Point[] pair) {}

    // Arrays are replaced, never mutated, once a worker has a reference.
    public Touches touches(Word word,Word pair) {
        if (points==null) return new Touches(null,null);
        Point[] tail=word==null || !raw.endsWith(word.value()) ? null :
                raw.equals(word.value()) ? points : Arrays.copyOfRange(points,raw.length()-word.value().length(),points.length);
        return new Touches(tail,pair!=null && raw.equals(pair.value()) ? points : null);
    }
    private String raw="", original, replacement;

    public void clear() {
        last=corrected=null;
        raw="";
        points=null;
        original=replacement=null;
    }

    public void verify(EditorContext at) {
        if (last!=null && !last.equals(at) || corrected!=null && !corrected.equals(at)) clear();
    }

    public void tapped(EditorContext before, EditorContext after, String key) {
        tapped(before,after,key,null);
    }
    public void tapped(EditorContext before, EditorContext after, String key, Point point) {
        verify(before);
        // Keep at most one preceding, deliberately typed word. Never borrow
        // an arbitrary word from the editor to fix a possible stray space.
        String prior=key.equals(" ") ? raw.substring(raw.lastIndexOf(' ')+1) : raw;
        if (key.equals(".") || prior.contains(".")) prior=prior.substring(prior.lastIndexOf(' ')+1);
        String value=prior+key;
        Point[] prev=points;
        clear();
        if (after==null || !after.collapsed() || !after.before().endsWith(value) ||
                value.length()>61 || !value.matches("[A-Za-z][A-Za-z'.’]*( [A-Za-z'’]*)?")) return;
        int start=after.start()-value.length();
        if (start==0 && after.offset()>0) return;
        if (start>0) {
            char c=after.text().charAt(start-1);
            if (!Character.isWhitespace(c) && "([{\"“‘—".indexOf(c)<0) return;
        }
        if (after.end()<after.text().length() && !EditorContext.endsPronoun(after.text().codePointAt(after.end()))) return;
        if (prev!=null || point!=null) {
            points=new Point[value.length()];
            if (prev!=null) System.arraycopy(prev,prev.length-prior.length(),points,0,prior.length());
            points[points.length-1]=point;
        }
        raw=value;
        last=after;
    }

    public Word pair(EditorContext at) {
        if (last==null || !last.equals(at) || raw.length()>30 || !raw.matches("[A-Za-z]{2,} [a-z]+")) return null;
        // “i” is capitalized on the boundary itself. A pending pair correction
        // would observe a stale cursor and discard the punctuation that follows it.
        if (raw.endsWith(" i") || raw.endsWith(" a")) return null;
        return new Word(at.start()-raw.length(),at.start(),raw);
    }

    public Word word(EditorContext at) {
        if (last==null || !last.equals(at)) return null;
        String tail=raw.substring(raw.lastIndexOf(' ')+1);
        if (tail.length()<3 || tail.length()>30 || tail.endsWith(".") ||
                tail.indexOf('.')!=tail.lastIndexOf('.')) return null;
        return new Word(at.start()-tail.length(),at.start(),tail);
    }

    // A just-accepted prediction or swipe followed by a literal period may
    // also start a dotted pair. It never licenses a change to the word alone.
    public void periodAfter(EditorContext after,String committed,Point dot) {
        clear();
        if (after!=null && after.collapsed() && committed.matches("[A-Za-z]{2,24}")
                && after.before().endsWith(committed+".")) {
            raw=committed+".";
            if (dot!=null) {
                points=new Point[raw.length()];
                points[points.length-1]=dot;
            }
            last=after;
        }
    }

    public void corrected(EditorContext after,String raw,String result) {
        corrected(after,raw,result,null);
    }
    public void corrected(EditorContext after,String raw,String result,Point separator) {
        clear();
        if (after!=null && after.collapsed() && after.before().endsWith(result)) {
            // The just-corrected word can still be the left side of "some.quiet".
            // Keep undo available until the next tap, even for this provisional period.
            if (result.endsWith(".")) periodAfter(after,result.substring(0,result.length()-1),separator);
            original=raw;
            replacement=result;
            corrected=after;
        }
    }

    public record Decision(Word word, Decoder.TapResult ranked, String candidate) {}

    // Shared by the keyboard and offline replays. No prompt or future text enters this decision.
    public static Decision decide(Decoder decoder, EditorContext at, Word tail, Word pair, int level, Touches points) {
        var ordinary=decoder==null || tail==null ? null :
                decoder.rankTaps(tail.value(),at.text().substring(0,tail.from()),points.tail);
        var join=decoder==null || pair==null ? null :
                decoder.rankTaps(pair.value(),at.text().substring(0,pair.from()),points.pair);
        boolean merge=join!=null && join.correction(level)!=null &&
                (ordinary==null || join.minimumLevel()<ordinary.minimumLevel());
        Word word=merge ? pair : tail;
        Decoder.TapResult ranked=merge ? join : ordinary;
        String candidate=ranked==null ? null : ranked.correction(level);
        return new Decision(word,ranked,candidate);
    }

    public boolean canUndo() { return corrected!=null; }
    public Word undo(EditorContext at) {
        if (corrected==null || !corrected.equals(at)) return null;
        return new Word(at.start()-replacement.length(),at.start(),original);
    }
}
