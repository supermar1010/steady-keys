package dev.steady.keys.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** The spellings of one language, how common each one is, and the model that predicts them. */
final class Language {
    // The model's vocabulary is ordered by frequency, then has a tail of rare names and noise.
    private static final int TRUSTED=17000;
    private static final int KNOWN=1, PLAUSIBLE=2, NAME=4, UPPER=8, TWIN=16, FORMAL=32, BARE=64;
    private static final Pattern CONTRACTION=Pattern.compile("\\w+n't|i'm|\\w+'(ve|re|ll|d)|(he|she|it|that|what|there|here|who|where|how|let)'s");
    // Stands for any dictionary word that the model has no output for.
    static final float RARE=-16;
    private static final int BLOOM_HASHES=6, FILTER=750_000;

    final WordModel model; // Null for personal words.
    final TapSearch search=new TapSearch();
    private String[] text=new String[1<<16];
    private int[] token=new int[1<<16];
    private float[] common=new float[1<<16], lean=new float[1<<16];
    private byte[] flags=new byte[1<<16];
    private int size;
    private int[] byToken={};
    private byte[] rest={};

    // Set by Languages for the current context.
    boolean active;
    float prior;

    private Language(WordModel model) { this.model=model; }

    int size() { return size; }
    String text(int entry) { return text[entry]; }
    int token(int entry) { return token[entry]; }
    /** Natural log of the share of ordinary text. */
    float common(int entry) { return common[entry]; }
    boolean known(int entry) { return (flags[entry]&KNOWN)!=0; }
    boolean plausible(int entry) { return (flags[entry]&PLAUSIBLE)!=0; }
    boolean name(int entry) { return (flags[entry]&NAME)!=0; }
    boolean upper(int entry) { return (flags[entry]&UPPER)!=0; }
    /** Lowercase and capitalized forms of one word are neighbors, lowercase first. */
    boolean twin(int entry) { return (flags[entry]&TWIN)!=0; }
    /** An English contraction without its apostrophe that is no other word. */
    boolean bare(int entry) { return (flags[entry]&BARE)!=0; }
    boolean formal(int entry) { return (flags[entry]&FORMAL)!=0; }
    /** Log odds that a word with both forms is the capitalized one. */
    float lean(int entry) { return lean[entry]; }
    int forToken(int id) { return byToken[id]-1; }

    int find(String lower) { return search.find(lower); }

    private int add(String word,int token,float common,int flags) {
        if (size==text.length) resize(size*3/2);
        text[size]=word;
        this.token[size]=token;
        this.common[size]=common;
        this.flags[size]=(byte)flags;
        return size++;
    }

    private void resize(int n) {
        text=Arrays.copyOf(text,n);
        token=Arrays.copyOf(token,n);
        common=Arrays.copyOf(common,n);
        lean=Arrays.copyOf(lean,n);
        flags=Arrays.copyOf(flags,n);
    }

    private void finish() {
        resize(size);
        search.trim();
        byToken=new int[WordModel.WORDS];
        for (int i=size-1;i>=0;i--) if (token[i]>=0 && !model.piece(token[i])) byToken[token[i]]=i+1;
    }

    /** What the model expects without knowing the topic, averaged over openings that are common in any text. */
    private float[] usual(String... contexts) {
        double[] sum=new double[WordModel.WORDS];
        for (String s:contexts) {
            model.prepare(s);
            for (int i=0;i<sum.length;i++) sum[i]+=Math.exp(model.logProbability(i))/contexts.length;
        }
        float[] result=new float[sum.length];
        for (int i=0;i<sum.length;i++) result[i]=(float)Math.log(sum[i]);
        model.reset();
        return result;
    }

    private static BufferedReader reader(InputStream in) {
        return new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8),1<<16);
    }

    static boolean spelled(String word) {
        for (int i=0;i<word.length();i++) {
            char c=word.charAt(i);
            if ((c<'a' || c>'z') && (c!='\'' || i==0 || i==word.length()-1 || word.charAt(i-1)=='\'')) return false;
        }
        return !word.isEmpty();
    }

    static Language english(InputStream weights,InputStream dictionary) throws IOException {
        Language l=new Language(new WordModel(weights,WordModel.Export.ENGLISH));
        float[] usual=l.usual("","i","and","the","it is","you","we have","to","in the","but","what","please");
        String[] vocabulary=new String[WordModel.WORDS];
        l.model.ids.forEach((word,id)->vocabulary[id]=word);
        for (int id=0;id<vocabulary.length;id++) if (spelled(vocabulary[id]))
            l.search.add(vocabulary[id],l.add(vocabulary[id],id,Math.max(-15,usual[id]),id<TRUSTED ? KNOWN|PLAUSIBLE : 0));
        int modeled=l.size;
        Set<String> words=new HashSet<>();
        try (BufferedReader in=reader(dictionary)) {
            for (String word;(word=in.readLine())!=null;) {
                words.add(word);
                int at=l.find(word);
                if (at<0) l.search.add(word,l.add(word,-1,RARE,KNOWN|PLAUSIBLE));
                else l.flags[at]|=KNOWN|PLAUSIBLE;
            }
        }
        for (int i=0;i<modeled;i++) if (!l.plausible(i)) {
            int mark=l.text[i].indexOf('\'');
            if (mark<0) continue;
            String stem=l.text[i].substring(0,mark);
            if ((mark>1 || stem.equals("i") || stem.equals("a")) && l.find(stem)>=0) l.flags[i]|=PLAUSIBLE;
        }
        // People type "im" and "dont" so often that the model has them as words. No dictionary does.
        for (int i=0;i<modeled;i++) {
            if (!CONTRACTION.matcher(l.text[i]).matches()) continue;
            l.flags[i]|=KNOWN|PLAUSIBLE; // The stem of "didn't" is no word.
            int at=l.find(l.text[i].replace("'",""));
            if (at>=0 && !words.contains(l.text[at])) {
                l.flags[at]&=~(KNOWN|PLAUSIBLE);
                l.flags[at]|=BARE;
            }
        }
        l.finish();
        return l;
    }

    static Language german(InputStream weights,InputStream dictionary,InputStream filter) throws IOException {
        Language l=new Language(new WordModel(weights,WordModel.Export.GERMAN));
        try (var in=new DataInputStream(filter)) {
            l.rest=new byte[FILTER];
            in.readFully(l.rest);
        }
        float[] usual=l.usual("","ich","und","das ist","du","wir haben","in","aber","ich habe","der","was","bitte");
        // The vocabulary is lowercase. Whether a word can be a noun shows in what may precede it.
        float[] noun=l.usual("ein neuer","der erste","die neue","das kleine","mit meinem","einen guten","keine","unsere",
                "im letzten","eine große","ein altes","dem ersten",
                "seit drei","viele","die neuen","von den alten");
        float[] other=l.usual("ich","man","nicht","es ist","wir","und dann","er hat","sehr","sie","aber","ich will","das ist");
        try (BufferedReader in=reader(dictionary)) {
            for (String line;(line=in.readLine())!=null;) {
                int tab=line.indexOf('\t'), end=line.length();
                char mark=line.charAt(end-1);
                if (mark>='0' && mark<='9') mark=0;
                else end--;
                int level=Integer.parseInt(line.substring(tab+1,end));
                String word=line.substring(0,tab), key=word.toLowerCase(Locale.ROOT);
                // The list and the model come from different kinds of text.
                float share=-3.35f-.067f*(216-level);
                Integer id=l.model.ids.get(key);
                if (id==null && level>=130) id=l.model.ids.get("▁"+key);
                int flags=KNOWN|PLAUSIBLE|(mark=='x' ? NAME : 0)|(mark=='f' ? FORMAL : 0);
                if (id!=null) share=(share+Math.max(-15,l.model.piece(id) ? share : usual[id]))/2;
                int t=id==null ? -1 : id;
                if (mark!='+' && mark!='-' && mark!='f') {
                    l.search.add(key,l.add(word,t,share,flags|(Character.isUpperCase(word.charAt(0)) ? UPPER : 0)));
                    continue;
                }
                float lean=mark=='f' ? -2 : t<0 || l.model.piece(t) ? (mark=='-' ? 1.5f : -1.5f) :
                        Math.max(-5,Math.min(5,noun[t]-other[t]-(mark=='-' ? 0 : 1.5f)));
                int first=l.add(key,t,share,flags|TWIN);
                l.add(Spelling.capitalize(key),t,share,flags|TWIN|UPPER);
                l.lean[first]=l.lean[first+1]=lean;
                l.search.add(key,first);
            }
        }
        l.finish();
        return l;
    }

    /** Explicitly saved spellings. They have no frequency of their own. */
    static Language personal(Collection<String> words) {
        Language l=new Language(null);
        for (String word:words) {
            String key=word.toLowerCase(Locale.ROOT);
            l.search.add(key,l.add(word,-1,RARE,KNOWN|PLAUSIBLE|(key.equals(word) ? 0 : UPPER)));
        }
        l.resize(l.size);
        l.search.trim();
        l.active=true;
        return l;
    }

    /** Valid spellings that are too rare to suggest. One in a hundred other strings also passes. */
    boolean obscure(String word) {
        if (rest.length==0) return false;
        long h=0xcbf29ce484222325L;
        for (byte b:word.getBytes(StandardCharsets.UTF_8)) h=(h^(b&255))*0x100000001b3L;
        long a=h&0xffffffffL, step=h>>>32|1, bits=rest.length*8L;
        for (int i=0;i<BLOOM_HASHES;i++) {
            int at=(int)((a+i*step)%bits);
            if ((rest[at>>3]>>(at&7)&1)==0) return false;
        }
        return true;
    }

    private static final String[] JOINTS={"","s","n","en","es","er"};

    /** German joins nouns freely, so no list has them all. Accept known nouns with a usual joint between them. */
    boolean compound(String key) {
        if (rest.length==0) return false;
        for (int i=3;i<=key.length()-3;i++) {
            if (!part(key.substring(0,i))) continue;
            for (String joint:JOINTS) {
                if (!key.startsWith(joint,i) || key.length()-i-joint.length()<3) continue;
                String tail=key.substring(i+joint.length());
                if (part(tail) || tail.length()>=6 && compound(tail)) return true;
            }
        }
        return false;
    }
    private boolean part(String s) {
        int at=find(s);
        if (at>=0 && twin(at)) return lean[at]>0 && common[at]>-13;
        return at>=0 && upper(at) && !name(at) && common[at]>(s.length()==3 ? -11 : -13);
    }
}
