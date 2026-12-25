package dev.steady.keys.core;

import dev.steady.keys.core.Vocabulary.How;
import java.io.FileInputStream;
import java.util.Set;

/** Overruled words, words worth offering, and which edits count as replacing a word. */
public final class VocabularyTest {
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static EditorContext caret(String text) { return new EditorContext(text,0,text.length(),text.length()); }

    private static void words() {
        var v=new Vocabulary();
        for (int i=0;i<9;i++) v.seen("Kiezblock",false,100);
        check(v.due("kiezblock",100)==null,"one day is not enough, however often");
        v.seen("Kiezblock",false,101);
        check(v.due("Kiezblock",101)==null && "Kiezblock".equals(v.due("kiezblock",102)),"offered on the third day");
        v=Vocabulary.load(v.save());
        check("Kiezblock".equals(v.due("kiezblock",102)),"survives storage");
        for (int i=0;i<5;i++) v.offered("kiezblock");
        check(v.due("kiezblock",103)==null,"ignored offers stop");
        v.clear();
        v.seen("Jannes",true,1); v.seen("jannes",false,2); v.seen("Jannes",true,3);
        check("jannes".equals(v.due("Jannes",3)),"a sentence capital says nothing about the word");
        check(v.due("jannes",40)==null && v.waiting()==0,"forgotten after a month");
        v.seen("zorp",false,1); v.seen("zorp",false,2);
        v.added("Zorp");
        check(v.waiting()==0,"an added word needs no offer");
        v.seen("a1b",false,1); v.seen("x",false,1);
        check(v.waiting()==0,"only words");
        for (int i=0;i<1100;i++) v.seen("zz"+(char)('a'+i/26/26)+(char)('a'+i/26%26)+(char)('a'+i%26),false,1);
        check(v.waiting()==1000,"bounded");
    }

    private static void fixes() {
        var v=new Vocabulary();
        v.fixed(How.UNDONE,"kies","kiez",10);
        v.fixed(How.SWIPE_PICKED,"war","wir",11);
        v.fixed(How.UNDONE,"kies","kiez",12);
        v.fixed(How.UNDONE,"ist","",12);
        v.fixed(How.PICKED,"same","same",12);
        v.fixed(How.PICKED,"pin 1234","pin",12);
        v.fixed(How.PICKED,"tab\tbed","tab",12);
        v=Vocabulary.load(v.save());
        var all=v.fixes();
        check(all.size()==3 && all.get(1).count()==2 && all.get(1).wanted().equals("kiez") && all.get(0).wanted().isEmpty(),"counted, latest first");
        check(v.export().contains("undone\tkies\tkiez\t2\t1970-01-13\n"),"export");
        for (int i=0;i<600;i++) v.fixed(How.RETYPED,"w"+(char)('a'+i/26)+(char)('a'+i%26),"x",13);
        check(v.fixes().size()==500,"bounded");
        for (String bad:new String[]{null,"","2\nF\tUNDONE\ta\tb\t1\t1","1\nF\tNOPE\ta\tb\t1\t1\nF\tUNDONE\ta\tb\tx\t1\nW\ta\n"}) {
            var none=Vocabulary.load(bad);
            check(none.fixes().isEmpty() && none.waiting()==0,"malformed: "+bad);
        }
    }

    /** Deletes with one backspace at a time down to {@code kept}, then types {@code now}. */
    private static Rewrites.Rewrite retype(String was,int kept,String now,boolean complete,boolean swiped) {
        var r=new Rewrites();
        for (int n=was.length();n>kept;n--) r.deleting(caret(was.substring(0,n)),complete && n==was.length(),w->swiped);
        return r.finished(caret(now));
    }

    private static void rewrites() {
        var r=retype("im kies ",3,"im kiez ",false,false);
        check(r!=null && r.got().equals("kies") && r.wanted().equals("kiez") && !r.swiped(),"retyped");
        r=retype("im kies ",6,"im kiez.",false,false);
        check(r!=null && r.wanted().equals("kiez"),"only the end was retyped");
        r=retype("das war",4,"das hier",true,true);
        check(r!=null && r.swiped() && r.got().equals("war"),"a swipe can be far off");
        check(retype("das gut ",4,"das schlecht ",false,false)==null,"a change of mind");
        check(retype("das wat",6,"das war ",false,false)==null,"still being typed");
        check(retype("im kies ",0,"am kiez ",false,false)==null,"more than one word");
        check(retype("im kies ",7,"im kies.",false,false)==null,"only the space");
        check(retype("im kies ",3,"im kiez und ",false,false)==null,"a different place");
        check(retype("pin 1234 ",4,"pin 1235 ",false,false)==null,"no numbers");
        var picked=new Rewrites();
        picked.deleting(caret("im kies "),false,w->false);
        picked.picking(caret("im kies"),new EditorContext.Word(3,7,"kies"));
        check(picked.finished(caret("im kiez"))==null,"a suggestion after deleting only the space");
        picked.deleting(caret("im kies "),false,w->false);
        picked.picking(caret("im kue"),new EditorContext.Word(3,6,"kue"));
        check(picked.finished(caret("im kiez"))!=null,"retyped with the help of a suggestion");
        var several=new Rewrites();
        several.deletingMore();
        several.deleting(caret("im "),false,w->false);
        check(several.finished(caret("um "))==null,"a deleted selection");
        several.deleting(caret("um "),false,w->false);
        check(several.finished(caret("im "))!=null,"starts over with the next word");
        several.deleting(new EditorContext("im kies ",-1,8,8),false,w->false);
        check(several.finished(caret("im kiez "))==null,"no document offset");
    }

    private static void near() {
        for (String s:new String[]{"im Kiez","im Kiez ","im kiez. ","im Kiez un","Kiez, und"}) check(Vocabulary.near(caret(s),"Kiez"),"near: "+s);
        for (String s:new String[]{"im Kiez und ","im Kiezblock","Szenekiez ","im Kie",""}) check(!Vocabulary.near(caret(s),"Kiez"),"away: "+s);
        check(Vocabulary.completes("gluck","glücklich") && !Vocabulary.completes("teh","the") && !Vocabulary.completes("fur","für"),"completions");
    }

    private static void unknown() throws Exception {
        String dir="app/src/main/assets/";
        Decoder d=new Decoder(name -> new FileInputStream(dir+name));
        for (String w:new String[]{"the","haus","Haus","war","lol","sooo","dont","wifi","Donaudampfschifffahrt","ab"})
            check(!d.unknown(w),"known: "+w);
        for (String w:new String[]{"Kiezblock","wmkeys","blorpig"}) check(d.unknown(w),"unknown: "+w);
        d.setPersonalWords(Set.of("blorpig"));
        check(!d.unknown("Blorpig"),"already added");
    }

    public static void main(String[] args) throws Exception {
        words();
        fixes();
        rewrites();
        near();
        unknown();
        System.out.println("Passed overruled words, offers, expiry, storage, retyping and unknown words");
    }
}
