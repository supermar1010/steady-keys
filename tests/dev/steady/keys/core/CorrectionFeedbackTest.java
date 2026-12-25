package dev.steady.keys.core;

import dev.steady.keys.core.CorrectionFeedback.Kind;
import java.io.FileInputStream;
import java.util.List;

/** The kinds of repair, the margin a kind earns by being undone, and what survives storage. */
public final class CorrectionFeedbackTest {
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void classes() {
        check(CorrectionFeedback.classify("teh","the",1,false)==Kind.TRANSPOSITION,"swapped pair");
        check(CorrectionFeedback.classify("worm","work",1,false)==Kind.SLIP,"neighbouring key");
        check(CorrectionFeedback.classify("basment","basement",1,false)==Kind.OMISSION,"missed letter");
        check(CorrectionFeedback.classify("thee","the",1,false)==Kind.INSERTION,"stray letter");
        check(CorrectionFeedback.classify("were","we're",1,false)==Kind.APOSTROPHE,"apostrophe");
        check(CorrectionFeedback.classify("fur","für",0,false)==Kind.RESTORED,"umlaut");
        check(CorrectionFeedback.classify("haus","Haus",0,false)==Kind.RESTORED,"capital");
        check(CorrectionFeedback.classify("thenone","the one",1,true)==Kind.SPLIT,"space added");
        check(CorrectionFeedback.classify("nor al","normal",1,true)==Kind.JOIN,"space removed");
        check(CorrectionFeedback.classify("opene dthe","opened the",1,true)==Kind.SPACE,"space moved");
        check(CorrectionFeedback.classify("badwment","basement",2,false)==Kind.MULTIPLE,"two slips");
        check(CorrectionFeedback.classify("the","the",0,false)==null,"no change is no kind");
        check(CorrectionFeedback.classify("the",null,0,false)==null,"no replacement");
        // A transposition has to leave the rest of the word alone.
        check(CorrectionFeedback.classify("tehn","then",1,false)==Kind.TRANSPOSITION,"swap inside a word");
        check(CorrectionFeedback.classify("abcd","badc",2,false)==Kind.MULTIPLE,"two swaps are not one");
    }

    private static void margins() {
        var fresh=new CorrectionFeedback();
        for (Kind kind:Kind.values()) check(fresh.required(kind)==0,"a fresh history asks for nothing");
        check(fresh.required(null)==0,"no kind asks for nothing");
        check(CorrectionFeedback.NEUTRAL.required(Kind.SLIP)==0,"neutral asks for nothing");
        CorrectionFeedback.NEUTRAL.record(Kind.SLIP,false);
        check(CorrectionFeedback.NEUTRAL.required(Kind.SLIP)==0,"neutral never learns");

        var undone=new CorrectionFeedback();
        for (int i=0;i<40;i++) undone.record(Kind.SLIP,false);
        float demanded=undone.required(Kind.SLIP);
        check(demanded>2,"a kind that is always undone demands a wide margin, got "+demanded);
        check(undone.required(Kind.OMISSION)==0,"one kind does not punish another");
        check(demanded<=Kind.SLIP.span,"the surcharge stays inside the kind's span");

        var kept=new CorrectionFeedback();
        for (int i=0;i<40;i++) kept.record(Kind.SLIP,true);
        check(kept.required(Kind.SLIP)==0,"a kind that always stands asks for nothing");

        // A restored capital or umlaut has a small margin to begin with, so it risks less.
        var umlauts=new CorrectionFeedback();
        for (int i=0;i<40;i++) umlauts.record(Kind.RESTORED,false);
        check(umlauts.required(Kind.RESTORED)<undone.required(Kind.SLIP),"restoring risks less than a slip");

        // Two undos out of twenty are the price of correcting at all.
        var occasional=new CorrectionFeedback();
        for (int i=0;i<20;i++) occasional.record(Kind.SLIP,i>=2);
        check(occasional.required(Kind.SLIP)==0,"an occasional undo changes nothing");

        // Evidence fades, so a kind that stopped being applied is tried again.
        var fading=new CorrectionFeedback();
        for (int i=0;i<40;i++) fading.record(Kind.SLIP,false);
        float before=fading.required(Kind.SLIP);
        for (int i=0;i<600;i++) fading.record(Kind.OMISSION,true);
        check(fading.required(Kind.SLIP)<before/2,"an unused kind drifts back");
        check(fading.count()>0,"other kinds still count");
    }

    private static void storage() {
        var saved=new CorrectionFeedback();
        for (int i=0;i<30;i++) saved.record(Kind.JOIN,false);
        for (int i=0;i<10;i++) saved.record(Kind.SLIP,true);
        var read=CorrectionFeedback.load(saved.save());
        check(Math.abs(read.required(Kind.JOIN)-saved.required(Kind.JOIN))<.01f,"margins survive storage");
        check(read.count()==saved.count(),"counts survive storage");
        check(CorrectionFeedback.load(null).count()==0,"missing history");
        check(CorrectionFeedback.load("").count()==0,"empty history");
        check(CorrectionFeedback.load("2 SLIP:1:1").count()==0,"a later version is ignored");
        check(CorrectionFeedback.load("1 NOPE:1:1 SLIP:3:1").count()==4,"an unknown kind is skipped");
        check(CorrectionFeedback.load("1 SLIP:-3:1 JOIN:2:2").count()==4,"a negative count is skipped");
        check(CorrectionFeedback.load("1 SLIP:x:1 JOIN:2:2").count()==4,"a malformed count is skipped");
        check(CorrectionFeedback.load("1 SLIP:1").count()==0,"a short field is skipped");
        saved.clear();
        check(saved.count()==0 && saved.required(Kind.JOIN)==0,"clearing forgets everything");
    }

    private static void aggregates() {
        var a=new TapProfile.Builder();
        var samples=List.of(Board.center('c'),Board.center('a'),Board.center('t'));
        for (int i=0;i<10;i++) a.add("cat","cat",samples);
        var b=new TapProfile.Builder();
        for (int i=0;i<10;i++) b.add("cat","cat",samples);
        check(Math.round(a.taps())==30,"ten words of three taps");
        a.merge(b);
        check(Math.round(a.taps())==60,"merging adds observations");
        check(a.build().count==60,"a merged builder builds");
        var stored=TapProfile.Builder.load(a.save());
        check(Math.round(stored.taps())==60,"sums survive storage");
        check(stored.build().count==a.build().count,"a stored builder fits the same way");
        a.fade(.5);
        check(Math.round(a.taps())==30,"fading halves the weight");
        check(Math.round(TapProfile.Builder.load("1").taps())==0,"an empty record");
        check(Math.round(TapProfile.Builder.load("9 0:1:1:1:1:1").taps())==0,"a later version is ignored");
        check(Math.round(TapProfile.Builder.load("1 99:1:1:1:1:1").taps())==0,"an unknown key is skipped");
        check(Math.round(TapProfile.Builder.load("1 0:x:1:1:1:1").taps())==0,"a malformed sum is skipped");
        check(Math.round(TapProfile.Builder.load(null).taps())==0,"no record at all");
    }

    private static void gate() throws Exception {
        // The gate alone, at a margin a slip can lose.
        var result=new Decoder.TapResult(List.of("work"),2,"work",Kind.SLIP,2f);
        check("work".equals(result.correction(2)),"no history applies the correction");
        var undone=new CorrectionFeedback();
        for (int i=0;i<40;i++) undone.record(Kind.SLIP,false);
        check(result.correction(2,undone)==null,"a repeatedly undone kind holds back");
        check(result.correction(0,undone)==null,"Off still applies nothing");
        var wide=new Decoder.TapResult(List.of("work"),2,"work",Kind.SLIP,15f);
        check("work".equals(wide.correction(2,undone)),"a clear-cut correction still applies");
        var unclassified=new Decoder.TapResult(List.of("work"),2,"work",null,0);
        check("work".equals(unclassified.correction(2,undone)),"an unclassified change is not held back");

        // A real decision carries its kind and the margin it won by.
        String dir="app/src/main/assets/";
        Decoder d=new Decoder(name -> new FileInputStream(dir+name));
        var teh=d.rankTaps("teh","");
        check("the".equals(teh.correction(2)),"teh becomes the");
        check(teh.kind()==Kind.TRANSPOSITION,"a real correction is classified, got "+teh.kind());
        check(teh.margin()>0,"a real correction has a margin, got "+teh.margin());
        // The margins real typos win by in Balanced have to be within reach of what undoing demands.
        String[] typos={"teh","becuase","tommorow","meetign","thsi","peopel","shoudl","freind","baout","wrok"};
        int applied=0, held=0;
        for (String typo:typos) {
            var ranked=d.rankTaps(typo,"i think ");
            if (ranked.correction(2)==null) continue;
            applied++;
            var tired=new CorrectionFeedback();
            for (int i=0;i<3;i++) tired.record(ranked.kind(),false);
            check(ranked.correction(2,tired)!=null,"three undos are not a habit: "+typo);
            for (int i=0;i<37;i++) tired.record(ranked.kind(),false);
            if (ranked.correction(2,tired)==null) held++;
        }
        check(applied>=6 && held*3>=applied,"undoing has to hold back real corrections, got "+held+" of "+applied);
        var none=d.rankTaps("the","");
        check(none.correction(2)==null && none.kind()==null,"an untouched word has no kind");
    }

    private static EditorContext caret(String text) { return new EditorContext(text,0,text.length(),text.length()); }

    private static void outcomes() {
        var log=new StringBuilder();
        var o=new Outcomes(new Outcomes.Learner() {
            public void corrected(Kind kind,boolean stood) { log.append(stood ? "+" : "-").append(kind); }
            public void typed(String target,String keys,Board.Point[] points) { log.append("=").append(target); }
            public void rejected(String result,String keys,boolean kept) { log.append("!").append(result).append(kept ? ">"+keys : ""); }
            public void unknown(String word,boolean first) { log.append("?").append(word); }
        });
        java.util.function.BiConsumer<String,Runnable> expect=(want,steps) -> {
            log.setLength(0);
            steps.run();
            check(log.toString().equals(want),"expected "+want+", got "+log);
            check(want.isEmpty() || !o.waiting(),"an outcome counts once");
            o.clear();
        };
        Runnable fixed=() -> o.finished(Kind.TRANSPOSITION,"the","teh",null,caret("the "));
        expect.accept("+TRANSPOSITION=the",() -> { fixed.run(); o.next(caret("the "),false); });
        // The next word's own typo comes later and must not cancel the outcome.
        expect.accept("+TRANSPOSITION=the",() -> { fixed.run(); o.next(caret("the "),false); o.next(caret("the c"),true); });
        expect.accept("",() -> { fixed.run(); o.next(caret("the "),true); });
        expect.accept("",() -> { fixed.run(); o.next(new EditorContext("the ",0,1,1),false); });
        expect.accept("",() -> { fixed.run(); o.next(null,false); });
        expect.accept("-TRANSPOSITION!the>teh",() -> { fixed.run(); o.undone(); o.next(caret("teh"),false); });
        expect.accept("-TRANSPOSITION!the",() -> { fixed.run(); o.undone(); o.next(caret("teh"),true); });
        expect.accept("=kiez?kiez",() -> { o.unknown("kiez",null,false,caret("kiez ")); o.next(caret("kiez "),false); });
        expect.accept("",() -> { o.unknown("kiez",null,false,caret("kiez ")); o.next(caret("kiez "),true); });
        expect.accept("+TRANSPOSITION",() -> { fixed.run(); o.undone(); o.reapplied(); });
        expect.accept("=cat",() -> { o.finished(null,"cat","cat",null,caret("cat ")); o.next(caret("cat "),false); });
        expect.accept("",() -> { fixed.run(); o.clear(); o.next(caret("the "),false); });
    }

    public static void main(String[] args) throws Exception {
        classes();
        margins();
        storage();
        aggregates();
        outcomes();
        gate();
        System.out.println("Passed repair classes, earned margins, decay, storage and the correction gate");
    }
}
