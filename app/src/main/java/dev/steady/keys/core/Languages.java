package dev.steady.keys.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * Mixes the languages that are typed together. The preceding words decide how likely the next word is
 * to be in each one. A word scores the sum over languages of that share times its probability there, so
 * different models are comparable and a spelling in both languages collects from both. A language that
 * the context has all but ruled out keeps its words, scored by how common they are in general.
 */
final class Languages {
    // Chance of a different language at the next word, and after the end of a sentence.
    private static final float SWITCH=.05f, SENTENCE=.15f;
    // One word can be borrowed or misread, so it never settles the question alone.
    private static final float EVIDENCE=2.5f, UNSEEN=-14, SHARED=-9.5f;
    private static final float ACTIVE=.12f;
    // From this share on the language counts as settled. Someone who then switches for a single word borrows
    // a name or a noun, not an everyday word like "im", so being common there no longer helps a word.
    private static final float SETTLED=.8f, BORROWED=-9;
    // Said the same way in both languages, whatever the word lists make of them.
    private static final Set<String> NEUTRAL=Set.of("ok","okay","haha","hahaha","hahahaha","hehe","lol","lmao","omg","wtf","btw","hm","hmm","mhm","ah","aha",
            "oh","uh","uhm","ugh","aw","wow","hey","hi","yo","ha","sorry","cool","super","ups","oops","yay");
    // A noun without its capital is much more likely to be one that still needs it.
    static final float MISSING_CAPITAL=3;
    private static final Set<String> BEFORE_NOUN=Set.of("ein","eine","einen","einem","einer","eines","kein","keine","keinen",
            "keinem","keiner","mein","meine","meinen","meinem","meiner","dein","deine","deinen","deinem","deiner","sein",
            "seine","seinen","seinem","seiner","unser","unsere","unseren","unserem","unserer","euer","eure","euren","eurem",
            "der","die","das","den","dem","des","dieser","diese","dieses","diesen","diesem","jeder","jede","jedes","jeden",
            "guten","gute","gutes","viel","welche","welcher","welches");
    // These leave little else but a noun, or an adjective that has no other form.
    private static final Set<String> SURELY_NOUN=Set.of("zum","zur","beim","vom","im","am","ins","ans","fürs","aufs","seit","ohne",
            "zwei","drei","vier","fünf","sechs","sieben","acht","neun","zehn","viele","einige","mehrere");
    private static final Set<String> BEFORE_VERB=Set.of("ich","du","er","wir","ihr","man","es","zu","nicht","bin","bist","ist",
            "sind","war","sehr","so","ganz","mal","schon","wieder","gerade","immer","noch","bisschen","und","dann","kann",
            "will","muss","soll","gerne","gern");
    private static final Set<String> BEFORE_ADJECTIVE=Set.of("ist","war","sind","waren","bin","bist","wäre","wird","so","sehr","zu",
            "voll","echt","total","ganz","super","richtig","ziemlich","bisschen","nicht","mega");
    private static final Set<String> NOUN_PHRASES=Set.of("alles gute","alles liebe","heute morgen","gestern morgen","guten morgen","am morgen","jeden morgen","der morgen","den morgen",
            
            "zum essen","beim essen","am leben","im leben","in frage","auf reisen","mit liebe","in liebe","viel liebe");

    final Language english, german; // German is null for the games.
    private Language personal=Language.personal(List.of());
    private String context;
    private String previous="";
    private boolean opening; // Of a sentence after the first.
    private float scale;

    Languages(InputStream weights,InputStream dictionary) throws IOException {
        english=Language.english(weights,dictionary);
        german=null;
    }

    Languages(Decoder.Assets assets) throws IOException {
        english=Language.english(assets.open("en_context.wmlm"),assets.open("english.txt"));
        german=Language.german(assets.open("de_context.wmlm"),assets.open("german.txt"),assets.open("german.bits"));
    }

    List<Language> all() { return german==null ? List.of(english,personal) : List.of(english,german,personal); }
    private List<Language> modeled() { return german==null ? List.of(english) : List.of(english,german); }

    /** Whether the word before asks for an adjective, so a German noun is no better than an English word. */
    boolean predicate() { return BEFORE_ADJECTIVE.contains(previous); }
    /** Whether the context leaves more than one language open. */
    boolean undecided() { return german!=null && german.active && english.active; }

    void personal(Set<String> words) { personal=Language.personal(words); }
    boolean isPersonal(String word) { return personal.find(word.toLowerCase(Locale.ROOT))>=0; }

    void reset() {
        for (Language l:modeled()) l.model.reset();
        context=null;
    }

    private static int start(String s,int end) {
        while (end>0 && (Character.isLetter(s.charAt(end-1)) ||
                "'’".indexOf(s.charAt(end-1))>=0 && end>1 && Character.isLetter(s.charAt(end-2)))) end--;
        return end;
    }

    private static float evidence(Language l,String word) {
        int at=l.find(word);
        return at<0 || l.name(at) ? UNSEEN : Math.max(UNSEEN+1,l.common(at));
    }

    /** Probability that the next word is German. Reads nothing that changes, so any thread may ask. */
    float share(String before) {
        if (german==null) return 0;
        // Look back over about a dozen words, then forget at a steady rate.
        List<String> words=new ArrayList<>();
        List<Boolean> ends=new ArrayList<>();
        boolean stop=false;
        for (int i=before.length();i>0 && words.size()<12;) {
            int from=start(before,i);
            if (from==i) {
                stop|=".!?\n".indexOf(before.charAt(--i))>=0;
                continue;
            }
            words.add(before.substring(from,i));
            ends.add(stop);
            stop=false;
            i=from;
        }
        float share=.5f;
        for (int i=words.size()-1;i>=0;i--) {
            String raw=words.get(i), word=Spelling.relaxed(raw.toLowerCase(Locale.ROOT).replace('’','\''));
            float de=evidence(german,word), en=evidence(english,word), gain=de-en;
            if (de==UNSEEN && en==UNSEEN)
                gain=word.chars().anyMatch(c->"äöüß".indexOf(c)>=0) || german.obscure(raw) || german.obscure(word) ? EVIDENCE : 0;
            if (NEUTRAL.contains(word)) gain=0;
            // "will", "war" and "so" are everyday words in both, whichever has them more often.
            float most=Math.min(de,en)>SHARED ? EVIDENCE/3 : EVIDENCE;
            float odds=(float)Math.exp(Math.max(-most,Math.min(most,gain)));
            share=share*odds/(share*odds+1-share);
            float change=ends.get(i) ? SENTENCE : SWITCH;
            share=share*(1-change)+(1-share)*change;
        }
        return share;
    }

    private static String relaxed(String text) {
        boolean run=false;
        for (int i=1;i<text.length() && !run;i++) run=text.charAt(i)==text.charAt(i-1);
        if (!run) return text;
        StringBuilder result=new StringBuilder();
        for (int i=0,from;i<text.length();) {
            for (from=i;i<text.length() && Character.isLetter(text.charAt(i));) i++;
            if (i>from) {
                String word=text.substring(from,i), lower=word.toLowerCase(Locale.ROOT), usual=Spelling.relaxed(lower);
                result.append(usual.equals(lower) ? word : usual);
            } else result.append(text.charAt(i++));
        }
        return result.toString();
    }

    void at(String before) {
        if (before.equals(context)) return;
        context=before;
        float de=share(before);
        int end=before.length();
        while (end>0 && Character.isSpaceChar(before.charAt(end-1))) end--;
        previous=before.substring(start(before,end),end).toLowerCase(Locale.ROOT);
        opening=end>0 && ".!?\n".indexOf(before.charAt(end-1))>=0;
        String usual=relaxed(before);
        for (Language l:modeled()) {
            float share=l==german ? de : 1-de;
            l.prior=(float)Math.log(share);
            l.active=share>=ACTIVE;
            if (l.active) l.model.prepare(usual);
        }
        scale=Float.NaN;
    }

    /** The language that the words before leave little doubt about, or null. The next sentence can be in the other one. */
    Language settled() {
        if (german==null) return english;
        if (opening) return null;
        return share(german)>=SETTLED ? german : share(english)>=SETTLED ? english : null;
    }

    /** Between 0 and 1 for the current context. */
    float share(Language l) { return l==personal ? 1 : (float)Math.exp(l.prior); }

    // The odds from Language, adjusted for the word before.
    private float form(Language l,int entry) {
        if (!l.twin(entry)) return 0;
        float odds=l.lean(entry);
        if (NOUN_PHRASES.contains(previous+" "+l.text(entry).toLowerCase(Locale.ROOT))) odds=5;
        else if (!l.formal(entry)) {
            if (SURELY_NOUN.contains(previous)) odds+=4;
            else if (BEFORE_NOUN.contains(previous)) odds+=2.3f;
            else if (BEFORE_VERB.contains(previous)) odds-=2.5f;
        }
        return -(float)Math.log1p(Math.exp(l.upper(entry) ? -odds : odds));
    }

    /** Natural log of the share of this language times the probability of this form in it. */
    float score(Language l,int entry) {
        if (l==personal) return Language.RARE;
        int token=l.token(entry);
        float p=l.active && token>=0 ? l.model.logProbability(token) : l.common(entry);
        return l.prior+p+(l==english ? borrowed(entry) : form(l,entry));
    }

    // "Meeting" is a German noun too. The more German the sentence, the less likely its lowercase form is.
    private float borrowed(int entry) {
        if (german==null) return 0;
        int at=german.find(english.text(entry));
        return at>=0 && german.upper(at) && !german.name(at) ? (float)Math.log1p(-.99f*share(german)) : 0;
    }

    private static float add(float a,float b) {
        if (a==Float.NEGATIVE_INFINITY) return b;
        if (b==Float.NEGATIVE_INFINITY) return a;
        float max=Math.max(a,b);
        return max+(float)Math.log1p(Math.exp(Math.min(a,b)-max));
    }

    /** The number of the entry with exactly this form, or -1. */
    static int exact(Language l,String word) {
        int at=l.find(word.toLowerCase(Locale.ROOT));
        if (at<0 || l.text(at).equals(word)) return at;
        return l.twin(at) && l.text(at+1).equals(word) ? at+1 : -1;
    }

    /** Log probability across languages. Negative infinity if no language has this spelling. */
    float score(String word) {
        float result=Float.NEGATIVE_INFINITY;
        String key=word.toLowerCase(Locale.ROOT);
        Language home=settled();
        for (Language l:all()) {
            int at=l.find(key);
            if (at<0) continue;
            int same=exact(l,word);
            if (l.bare(at)) continue;
            float p=same>=0 ? score(l,same) : score(l,at)-MISSING_CAPITAL;
            result=add(result,borrow(l,same>=0 ? same : at,p,home));
        }
        return result;
    }

    // In a settled sentence the other language lends rare words, so being common there is no advantage.
    private float borrow(Language l,int entry,float p,Language home) {
        if (home==null || l==home || l==personal) return p;
        float form=l==german ? form(l,entry) : 0;
        return Math.min(p-form,l.prior+BORROWED)+form;
    }

    /** The score of a word that only its first letters suggest. */
    float completion(Language l,int entry) { return borrow(l,entry,score(l,entry),settled()); }

    // Swipe scoring adds a bounded bonus for words that stand out from a typical one in the same context.
    private float scale() {
        if (Float.isNaN(scale)) {
            float sum=0, weight=0;
            for (Language l:modeled()) if (l.active) {
                float share=share(l);
                sum+=share*l.model.contrast();
                weight+=share;
            }
            scale=sum/weight;
        }
        return scale;
    }

    float evidence(int en,int de) {
        float p=en<0 ? Float.NEGATIVE_INFINITY : score(english,en);
        if (de>=0) p=add(p,score(german,de));
        return p==Float.NEGATIVE_INFINITY ? -1 : p+scale();
    }

    /** The same for a displayed word. NaN if no model has an output for it. */
    float evidence(String word) {
        int en=exact(english,word), de=german==null ? -1 : exact(german,word);
        if ((en<0 || english.token(en)<0) && (de<0 || german.token(de)<0)) return Float.NaN;
        return evidence(en,de);
    }

    private record Prediction(String word,float score) {}

    String[] next(int count,BooleanSupplier cancelled) {
        PriorityQueue<Prediction> best=new PriorityQueue<>(Comparator.comparingDouble(Prediction::score));
        for (Language l:modeled()) if (l.active) for (int id=0;id<WordModel.WORDS;id++) {
            if ((id&255)==0 && cancelled.getAsBoolean()) return new String[0];
            int at=l.forToken(id);
            if (at<0 || l.text(at).length()==1 && !l.text(at).equals("a") && !l.text(at).equals("i")) continue;
            if (l.twin(at) && form(l,at+1)>form(l,at)) at++;
            float score=score(l,at);
            // Leave room for a word that both languages or two forms share.
            if (best.size()==2*count && score<=best.peek().score) continue;
            best.add(new Prediction(l.text(at),score));
            if (best.size()>2*count) best.remove();
        }
        List<Prediction> order=new ArrayList<>(best);
        order.sort(Comparator.comparingDouble(Prediction::score).reversed());
        List<String> words=new ArrayList<>();
        for (Prediction p:order) if (words.size()<count && words.stream().noneMatch(p.word::equalsIgnoreCase)) words.add(p.word);
        return words.toArray(new String[0]);
    }

    /** How well each word fits between the text on both sides. Empty if cancelled or nothing follows. */
    float[] between(String left,List<String> words,String right,BooleanSupplier cancelled) {
        at(left);
        float[] result=new float[words.size()];
        Arrays.fill(result,Float.NEGATIVE_INFINITY);
        boolean any=false;
        for (Language l:modeled()) if (l.active) {
            int[] suffix=l.model.following(right);
            if (suffix.length==0) continue;
            any=true;
            float[] own=new float[words.size()];
            l.model.prepare(left);
            for (int i=0;i<own.length;i++) {
                int at=exact(l,words.get(i));
                own[i]=at<0 ? l.prior+Language.RARE : score(l,at);
            }
            for (int i=0;i<own.length;i++) {
                own[i]+=l.model.continuation(left,words.get(i),suffix,cancelled);
                if (cancelled.getAsBoolean()) return new float[0];
                result[i]=add(result[i],own[i]);
            }
        }
        context=null;
        return any ? result : new float[0];
    }
}
