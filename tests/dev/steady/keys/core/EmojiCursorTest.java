package dev.steady.keys.core;

import java.io.*;
import java.util.*;
import static dev.steady.keys.core.CursorDrag.Direction.*;

public final class EmojiCursorTest {
    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    private static void search() throws IOException {
        String asset = "app/src/main/assets/emoji.txt";
        EmojiIndex index = new EmojiIndex(new FileInputStream(asset), glyph -> true);
        Set<String> glyphs = new HashSet<>();
        for (int i=0; i<9; i++) {
            check(!index.group(i).isEmpty(), "empty category");
            for (var item : index.group(i)) check(glyphs.add(item.glyph()), "duplicate emoji");
        }
        check(glyphs.size() == 3944, "incomplete catalog");
        for (var pair : Map.of("cat","🐈","RED HEART","❤️","thumbs up","👍","rocket","🚀",
                "rainbow flag","🏳️‍🌈", "pizza","🍕").entrySet())
            check(index.search(pair.getKey()).get(0).glyph().equals(pair.getValue()), pair.getKey());
        check(index.search("  joy   tear ").stream().anyMatch(e -> e.glyph().equals("😂")), "keyword matching");
        check(index.search("thumbs dark").stream().anyMatch(e -> e.glyph().equals("👍🏿")), "skin tone");
        // German terms, with or without umlauts, next to the English ones.
        for (var pair : Map.of("Löwe","🦁","lowe","🦁","Fahrrad","🚲","brezel","🥨","rotes Herz","❤️","Rakete","🚀",
                "Katze","🐈").entrySet())
            check(index.search(pair.getKey()).get(0).glyph().equals(pair.getValue()), pair.getKey() + index.search(pair.getKey()).get(0));
        check(EmojiIndex.fold("Süße Grüße").equals("susse grusse"), "folding");
        check(index.search("Fuß").equals(index.search("fuss")) && !index.search("Fuß").isEmpty(), "sharp s");
        check(index.search("kjhzzz").isEmpty(), "unrelated results");
        EmojiIndex filtered = new EmojiIndex(new FileInputStream(asset), glyph -> glyph.equals("🐈"));
        check(filtered.search("cat").size() == 1 && filtered.search("rocket").isEmpty(), "unsupported glyph");
    }

    private static void navigation() {
        CursorDrag drag = new CursorDrag(2);
        var steps = new ArrayList<CursorDrag.Direction>();
        drag.start(200,300,0);
        drag.move(190,312,20,steps::add);
        check(steps.isEmpty(), "jitter");
        drag.move(152,306,40,steps::add);
        drag.move(182,303,60,steps::add);
        check(steps.equals(List.of(LEFT,LEFT,RIGHT)), "motion or reversal");
        drag.move(181,240,80,steps::add);
        drag.move(183,305,100,steps::add);
        check(steps.equals(List.of(LEFT,LEFT,RIGHT,UP,DOWN)), "line motion");
        drag.start(700,10,100);
        drag.move(700,10,120,steps::add);
        check(steps.size() == 5, "drag carried over");
    }

    private static void editing() {
        String phrase = "a🐈b";
        check(TextEdits.move(phrase,4,4,RIGHT,67)==4, "end bound");
        check(TextEdits.move(phrase,4,4,LEFT,2)==1, "reverse past emoji");
        check(TextEdits.move(phrase,1,1,LEFT,61)==0, "start bound");
        check(TextEdits.move(phrase,0,0,RIGHT,2)==3, "forward past emoji");
        check(TextEdits.move(phrase,1,3,RIGHT,1)==3, "collapse selection");
        check(TextEdits.move("ab\ncd",1,1,DOWN,1)==4, "line below");
        check(TextEdits.move("ab\ncd",4,4,UP,1)==1, "line above");
        check(TextEdits.wordStart("we don’t  ")==3, "contraction and spaces");
        check(TextEdits.wordStart("go 🐈 ")==3, "emoji and spaces");
        check(TextEdits.wordStart("one\ntwo")==4 && TextEdits.wordStart("one\n")==3, "line boundary");
        check(TextEdits.wordStart("   ")==0 && TextEdits.wordStart("")==0, "empty");
        for (String left : List.of("", "github.", "github.com/", "https://", "a?q=", "two "))
            check(TextEdits.webPrefix(new EditorContext(left,0,left.length(),left.length())).isEmpty(), "inside an address "+left);
        check(TextEdits.webPrefix(new EditorContext("weather",0,7,7)).equals(" "), "search words");
        check(TextEdits.webPrefix(new EditorContext("github.com",0,0,10)).isEmpty(), "selected address");
        for (int i=0; i<10; i++) {
            String key = Board.LETTERS.hit(i+.5f,.5f).value();
            String hint = Integer.toString((i+1)%10);
            check(Variants.digit(key).equals(hint) && Variants.forKey(key,true).indexOf(hint)==("uo".contains(key) ? 1 : 0), key);
        }
        check(Variants.forKey("e",true).contains("É") && Variants.forKey("e",false).contains("é"), "accents");
        check(Variants.forKey("<",false).startsWith("←") && Variants.forKey(">",true).startsWith("→"), "arrows");
        check(Variants.forKey(",",false).startsWith("—"), "dash");
        check(Board.EMAIL.hit(6.5f,3.5f).value().equals(".com"), "domain shortcut");
    }

    private static void pendingEdits() {
        var edits = new TextEdits.Pending();
        var cat = new EditorContext("red cat",0,7,7);
        edits.swiped(cat, " cat", "");
        check(edits.backspace(cat,false).equals(new TextEdits.Range(3,7)), "undo with automatic space");
        check(edits.backspace(cat,false)==null, "only one immediate undo");
        edits.swiped(cat, "cat", "");
        check(edits.backspace(cat,false).equals(new TextEdits.Range(4,7)), "preserve explicit space");
        var middle = new EditorContext("red cat heart",0,7,7);
        edits.swiped(middle," cat"," ");
        check(edits.backspace(middle,false).equals(new TextEdits.Range(3,8)), "undo both inserted spaces");
        edits.swiped(cat, " cat", "");
        check(edits.backspace(cat,true).equals(new TextEdits.Range(4,7)), "held deletion uses word boundaries");
        edits.swiped(cat, " cat", "");
        check(edits.backspace(new EditorContext("red bat",0,7,7),false)==null, "editor changed");
        edits.swiped(cat, " cat", "");
        edits.verify(new EditorContext("red cat",0,6,6));
        check(edits.backspace(cat,false)==null, "moved away and back");
        edits.swiped(cat, " cat", "");
        check(edits.tap(cat,"s").equals("s") && !edits.active(), "continue swipe literally");
        for (String key : List.of("a","I","ñ","3")) {
            edits.prediction(cat);
            check(edits.tap(cat,key).equals(" "+key) && edits.tap(cat,key).equals(key), "one word space "+key);
        }
        for (String key : List.of(" ", ".", ",", "!", "?", "'", "’", "—", "🐈")) {
            edits.prediction(cat);
            check(edits.tap(cat,key).equals(key) && !edits.active(), "punctuation after prediction "+key);
        }
        edits.prediction(cat);
        check(edits.tap(new EditorContext("red cat",0,4,4),"a").equals("a"), "moved cursor cancels spacing");
        edits.prediction(cat);
        check(edits.backspace(cat,false)==null && !edits.active(), "prediction is not swipe undo");
        int last = 240;
        for (int ms=400; ms<=3500; ms+=20) {
            int delay = TextEdits.repeatDelay(ms);
            check(delay <= last && delay >= 73, "bounded acceleration");
            last = delay;
        }
        check(last==73 && TextEdits.repeatDelay(400)==240 && TextEdits.repeatDelay(850)==156 && TextEdits.repeatDelay(1300)==73,
                "repeat ramp and reset");
    }

    private static int sweep(int ms) {
        CursorDrag drag = new CursorDrag(1);
        var steps = new ArrayList<CursorDrag.Direction>();
        drag.start(0,0,0);
        for (int i=1;i<=25;i++) drag.move(i*5,0,i*ms,steps::add);
        int forward = steps.size();
        drag.move(113,0,25*ms+10,steps::add);
        check(steps.size()==forward+1 && steps.get(forward)==LEFT, "reversal did not restore fine control");
        return forward;
    }

    private static void pronoun() {
        for (String prefix : List.of("i", "when i", "(i", "“i", "hi\ni")) {
            int end = prefix.length();
            check(new EditorContext(prefix + "!", 0, end, end).isolatedI(), prefix);
        }
        for (String prefix : List.of("hi", "ski", "πi", "_i", "#i", "@i", "i.i", "a-i", "42i", "I")) {
            int end = prefix.length();
            check(!new EditorContext(prefix, 0, end, end).isolatedI(), prefix);
        }
        check(!new EditorContext("inside", 0, 1, 1).isolatedI(), "inside word");
        check(!new EditorContext("i ", 0, 1, 2).isolatedI(), "selection");
        check(!new EditorContext("i", 10, 1, 1).isolatedI(), "truncated prefix");
        for (String word : List.of("i", "i'm", "i'd", "i've", "i'll")) {
            String expected = "I" + word.substring(1);
            check(ShiftState.applyWord(word, ShiftState.Mode.AUTO, false).equals(expected), word);
            check(ShiftState.applyWord(word, ShiftState.Mode.LOWER, true).equals(word), "manual lower "+word);
            check(new EditorContext.Word(0,2,"im").matchCase(word).equals(expected), "suggestion "+word);
        }
        check(ShiftState.applyWord("inside", ShiftState.Mode.AUTO, false).equals("inside"), "ordinary word");
        check(ShiftState.apply("i", ShiftState.Mode.AUTO, false).equals("i"), "incomplete tap");
    }

    private static void shift() {
        pronoun();
        check(ShiftState.sentenceStart("", false) && ShiftState.sentenceStart("After! ", false) &&
                ShiftState.sentenceStart("New line\n", false), "start boundaries");
        check(!ShiftState.sentenceStart("a.", false) && ShiftState.sentenceStart("a.", true) &&
                !ShiftState.sentenceStart("We ", true), "word boundaries");
        ShiftState state = new ShiftState();
        state.press(5,0);
        check(state.owns(5) && !state.owns(3) && state.lit(false), "shift finger");
        for (int i=0;i<3;i++) check(state.letterDown()==ShiftState.Mode.CAPS,"lost held shift");
        state.release(150,false);
        check(state.letterDown()==ShiftState.Mode.AUTO, "stuck shift");
        state.press(3,200);
        state.release(260,false);
        check(state.letterDown()==ShiftState.Mode.INITIAL && state.letterDown()==ShiftState.Mode.AUTO, "one shot");
        state.press(1,300);
        state.release(340,true);
        check(state.letterDown()==ShiftState.Mode.LOWER, "disable automatic for one word");
        state.press(4,500);
        state.release(1300,false);
        check(!state.lit(false),"long hold latched");
        state.press(4,1400);
        state.clear();
        check(!state.held() && !state.lit(false),"cancel");
        check(ShiftState.apply("hello",ShiftState.Mode.AUTO,false).equals("hello"), "lowercase preference");
        check(ShiftState.apply("hello",ShiftState.Mode.AUTO,true).equals("Hello"), "caps preference");
        check(ShiftState.apply("hello",ShiftState.Mode.CAPS,false).equals("HELLO"), "caps override");
    }

    public static void main(String[] args) throws IOException {
        search();
        navigation();
        editing();
        pendingEdits();
        System.out.println("Passed shared swipe undo, prediction spacing and delete acceleration");
        shift();
        int slow = sweep(45), fast = sweep(6);
        check(slow==11 && fast>=slow*3, "speed response");
        System.out.println("Passed held and tapped Shift, 125 dp cursor sweep: "+slow+" slow / "+fast+" fast");
        System.out.println("Passed emoji groups, search, glyph filtering, cursor drag, direction changes and jitter");
    }
}
