package dev.steady.keys.core;

import dev.steady.keys.core.EditorContext.Word;
import dev.steady.keys.core.Board.Point;
import java.util.Arrays;

/** Only a continuous run of actual taps can authorize an automatic change. */
public final class TapRun {
    private static final String ANY=Spelling.LETTERS, LOWER=Spelling.LOWER,
            RUN="["+ANY+"]["+ANY+"'.’]*( {1,2}["+ANY+"'’]*)?",
            PAIR="["+ANY+"]["+ANY+"'’]+ ["+LOWER+"'’]+|["+ANY+"]["+ANY+"'’]*  ["+LOWER+"'’]+";
    private EditorContext last, corrected;
    private Point[] points;
    // The taps behind a corrected word, plus everything typed since. If Space landed in the
    // middle of a word, the correction was to a fragment and only these can recover it.
    private String heard;
    private Point[] heardPoints;
    public record Touches(Point[] tail,Point[] pair,String heard,Point[] heardPoints) {}

    // Arrays are replaced, never mutated, once a worker has a reference.
    public Touches touches(Word word,Word pair) {
        if (points==null) return new Touches(null,null,null,null);
        Point[] tail=word==null || !raw.endsWith(word.value()) ? null :
                raw.equals(word.value()) ? points : Arrays.copyOfRange(points,raw.length()-word.value().length(),points.length);
        boolean both=pair!=null && raw.equals(pair.value());
        return new Touches(tail,both ? points : null,both ? heard : null,both ? heardPoints : null);
    }
    private String raw="", original, replacement;
    private int awaited=-1; // Cursor position after a delete the editor may not have applied yet.
    private EditorContext undone;
    private String undoneRaw, undoneResult;

    public void clear() {
        last=corrected=undone=null;
        awaited=-1;
        raw="";
        points=heardPoints=null;
        original=replacement=heard=null;
    }

    public void verify(EditorContext at) {
        if (awaited>=0) {
            boolean settled=at!=null && at.collapsed() && at.absolute(at.start())==awaited && begins(at,raw);
            awaited=-1;
            if (settled) last=at;
            else clear();
        }
        if (undone!=null && !undone.equals(at)) undone=null;
        if (last!=null && !last.equals(at) || corrected!=null && !corrected.equals(at)) clear();
    }

    public void tapped(EditorContext before, EditorContext after, String key) {
        tapped(before,after,key,null);
    }
    public void tapped(EditorContext before, EditorContext after, String key, Point point) {
        verify(before);
        // Keep at most one preceding, deliberately typed word. Never borrow
        // an arbitrary word from the editor to fix a possible stray space.
        // A second space right after the first can be a missed letter.
        boolean again=key.equals(" ") && raw.endsWith(" ") && raw.indexOf(' ')==raw.length()-1;
        String prior=key.equals(" ") && !again ? raw.substring(raw.lastIndexOf(' ')+1) : raw;
        if (key.equals(".") || prior.contains(".")) prior=prior.substring(prior.lastIndexOf(' ')+1);
        String value=prior+key;
        Point[] prev=points, earlier=heardPoints;
        String behind=heard!=null && prior.equals(raw) && key.length()==1 && !" .".contains(key) ? heard : null;
        clear();
        if (after==null || !after.collapsed() || !after.before().endsWith(value) ||
                value.length()>61 || !value.matches(RUN) || !begins(after,value)) return;
        if (after.end()<after.text().length() && !EditorContext.endsPronoun(after.text().codePointAt(after.end()))) return;
        if (prev!=null || point!=null) {
            points=new Point[value.length()];
            if (prev!=null) System.arraycopy(prev,prev.length-prior.length(),points,0,prior.length());
            points[points.length-1]=point;
        }
        raw=value;
        last=after;
        if (behind!=null) {
            heard=behind+key;
            heardPoints=Arrays.copyOf(earlier,heard.length());
            heardPoints[heard.length()-1]=point;
        }
    }

    private static boolean begins(EditorContext at,String value) {
        int start=at.start()-value.length();
        if (start<0 || !at.before().endsWith(value) || start==0 && at.offset()>0) return false;
        return start==0 || Character.isWhitespace(at.text().charAt(start-1)) || "([{\"“‘—".indexOf(at.text().charAt(start-1))>=0;
    }

    /** Erasing the last tap keeps the rest of the run. Call before the editor applies the change. */
    public void deleted(EditorContext before) {
        verify(before);
        if (last==null || raw.length()<2 || before.absolute(before.start())<1) { clear(); return; }
        String value=raw.substring(0,raw.length()-1);
        Point[] kept=points==null ? null : Arrays.copyOf(points,value.length()), earlier=heardPoints;
        String behind=heard!=null && value.indexOf(' ')>=0 ? heard.substring(0,heard.length()-1) : null;
        clear();
        raw=value;
        points=kept;
        if (behind!=null) {
            heard=behind;
            heardPoints=Arrays.copyOf(earlier,behind.length());
        }
        awaited=before.absolute(before.start())-1;
    }

    public boolean active() { return last!=null || awaited>=0; }

    public Word pair(EditorContext at) {
        if (last==null || !last.equals(at) || raw.length()>30 ||
                !raw.matches(PAIR)) return null;
        // “i” is capitalized on the boundary itself. A pending pair correction
        // would observe a stale cursor and discard the punctuation that follows it.
        if (raw.endsWith(" i") || raw.endsWith(" a")) return null;
        return new Word(at.start()-raw.length(),at.start(),raw);
    }

    public Word word(EditorContext at) {
        if (last==null || !last.equals(at)) return null;
        String tail=raw.substring(raw.lastIndexOf(' ')+1);
        if (tail.length()<2 || tail.length()>30 || tail.endsWith(".") ||
                tail.indexOf('.')!=tail.lastIndexOf('.')) return null;
        return new Word(at.start()-tail.length(),at.start(),tail);
    }

    // A just-accepted prediction or swipe followed by a literal period may
    // also start a dotted pair. It never licenses a change to the word alone.
    public void periodAfter(EditorContext after,String committed,Point dot) {
        clear();
        if (after!=null && after.collapsed() && committed.matches("["+ANY+"]{2,24}")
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
        String fragment=raw.substring(raw.lastIndexOf(' ')+1);
        int from=this.raw.length()-fragment.length();
        Point[] taps=points!=null && result.endsWith(" ") && fragment.matches("["+ANY+"'’]{2,}") && this.raw.endsWith(fragment) &&
                points[from]!=null ? Arrays.copyOfRange(points,from,points.length+1) : null;
        // A restored capital or umlaut is still the word that was tapped, so its touches stay useful.
        Point[] same=taps!=null && result.length()==raw.length()+1 && raw.equals(fragment) && Spelling.restores(raw,result.trim()) ? taps : null;
        clear();
        if (after!=null && after.collapsed() && after.before().endsWith(result)) {
            // The just-corrected word can still be the left side of "some.quiet".
            // Keep undo available until the next tap, even for this provisional period.
            if (result.endsWith(".")) periodAfter(after,result.substring(0,result.length()-1),separator);
            else if (result.matches("(["+ANY+"'’]+ )*["+ANY+"]["+LOWER+"'’]+ ")) {
                // The next word can still show that this space is out of place. Without touch
                // positions, nothing will respell the corrected word itself.
                this.raw=result.substring(result.lastIndexOf(' ',result.length()-2)+1);
                points=same!=null ? same : new Point[this.raw.length()];
                points[points.length-1]=separator;
                last=after;
                if (taps!=null && same==null) {
                    heard=fragment+" ";
                    heardPoints=taps;
                    heardPoints[taps.length-1]=separator;
                }
            }
            original=raw;
            replacement=result;
            corrected=after;
        }
    }

    public record Decision(Word word, Decoder.TapResult ranked, String candidate) {
        /** What the applied change repaired, or null when nothing was applied. */
        public CorrectionFeedback.Kind kind() { return candidate==null ? null : ranked.kind(); }
    }

    public static Decision decide(Decoder decoder, EditorContext at, Word tail, Word pair, int level, Touches points,
                                  boolean space) {
        return decide(decoder,at,tail,pair,level,points,space,CorrectionFeedback.NEUTRAL);
    }

    // Shared by the keyboard and offline replays. No prompt or future text enters this decision.
    public static Decision decide(Decoder decoder, EditorContext at, Word tail, Word pair, int level, Touches points,
                                  boolean space, CorrectionFeedback feedback) {
        var ordinary=decoder==null || tail==null ? null :
                decoder.rankTaps(tail.value(),at.text().substring(0,tail.from()),points.tail,space);
        var join=decoder==null || pair==null ? null :
                decoder.rankTaps(pair.value(),at.text().substring(0,pair.from()),points.pair);
        // A pair only qualifies after beating every reading that keeps the previous word.
        boolean merge=join!=null && join.correction(level,feedback)!=null;
        if (!merge && join!=null && points.heard!=null) {
            // The previous word was already corrected. Only replace it if its original taps and
            // these make one word together, which has to beat keeping them apart.
            var whole=decoder.rankTaps(points.heard,at.text().substring(0,pair.from()),points.heardPoints);
            String word=whole.correction(level,feedback);
            if (word!=null && word.indexOf(' ')<0) {
                join=whole;
                merge=true;
            }
        }
        Word word=merge ? pair : tail;
        Decoder.TapResult ranked=merge ? join : ordinary;
        String candidate=ranked==null ? null : ranked.correction(level,feedback);
        return new Decision(word,ranked,candidate);
    }

    /**
     * Backspace after an automatic correction restores the taps. If punctuation comes next, the
     * person was only removing the space, so offer the correction again. Space keeps the taps.
     */
    public void undone(EditorContext after) {
        String raw=original, result=replacement;
        clear();
        if (after==null || result==null || !result.endsWith(" ") || !after.before().endsWith(raw)) return;
        undone=after;
        undoneRaw=raw;
        undoneResult=result.substring(0,result.length()-1);
    }
    public record Again(Word word,String result) {}
    public Again again(EditorContext at,String key) {
        if (undone==null || !undone.equals(at) || key.length()!=1 || ".!?;:,".indexOf(key)<0 || undoneResult.endsWith(".")) return null;
        return new Again(new Word(at.start()-undoneRaw.length(),at.start(),undoneRaw),undoneResult);
    }

    public boolean canUndo() { return corrected!=null; }
    public Word undo(EditorContext at) {
        if (corrected==null || !corrected.equals(at)) return null;
        return new Word(at.start()-replacement.length(),at.start(),original);
    }
}
