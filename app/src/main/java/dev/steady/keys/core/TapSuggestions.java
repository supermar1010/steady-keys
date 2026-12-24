package dev.steady.keys.core;

import java.util.*;
import dev.steady.keys.core.Board.Point;
import static dev.steady.keys.core.Decoder.TapResult;

/**
 * Explains taps as words. Every reading, including the literal one, gets a single score:
 * how unlikely the taps are for that spelling plus how unlikely the words are in context.
 * Lower is better. Spelling edits, missing spaces and stray spaces all compete on it.
 * The margin over the literal reading and the kind of edit decide which strength may apply it.
 */
final class TapSuggestions {
    TapProfile profile=TapProfile.GENERIC;
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz'";
    private static final Set<String> DOMAINS = Set.of("com","net","org","edu","gov","co","uk","me","io","ai",
            "app","dev","us","ca","de","fr","au","it","tv","in","info","xyz","tech","site","online");
    // Dictionary words outside the model's vocabulary, and strings in neither.
    private static final float RARE=16, UNKNOWN=17, UNKNOWN_LETTER=.5f, PERSONAL=6, STOP=2.5f;
    // Everyday shorthand that neither word list has. It is only protected, never suggested.
    private static final Set<String> CHAT=Set.of("lol","lmao","omg","idk","btw","tbh","imo","pls","plz","thx","brb",
            "ngl","fyi","asap","wifi","rn","ur","tmrw","jk","nvm","ily","smh","irl","dm","fb","gif","app","apps","url","html",
            "eta","diy","bbq","ikr","wtf","bff","faq","pdf","usb","gps","ok","ty","np","hr","pm","am","tv","vs","mr","mrs","dr","st");
    // The model's vocabulary is ordered by frequency, then has a tail of rare names and noise.
    private static final int TRUSTED=17000;
    private static final int NEVER=4, BOLD=3, BALANCED=2, CAREFUL=1;
    private final TapSearch words=new TapSearch();
    private final Set<String> modelOnly=new HashSet<>();
    void modelWord(String word) { modelOnly.add(word); }
    void dictionaryWord(String word) { modelOnly.remove(word); }
    void add(String word) { words.add(word); }
    void remove(String word) { words.remove(word); }

    /** {@code edits} counts spelling edits and wrong boundaries. {@code gap} means a boundary moved. */
    private record Reading(String text,float score,float taps,int edits,boolean gap) {}

    private final class Session {
        final WordModel model;
        final Set<String> personal;
        final String left;
        final Map<String,Reading> readings=new HashMap<>();
        float best=Float.POSITIVE_INFINITY; // Including the literal reading.

        Session(String left,WordModel model,Set<String> personal) {
            this.left=left;
            this.model=model;
            this.personal=personal;
        }

        void at(String context) { model.prepare(context); }

        float language(String word) {
            float p=-model.logProbability(word);
            // Few names or abbreviations run past eight letters. Two joined words often do.
            if (Float.isNaN(p)) p=words.contains(word) ? RARE :
                    UNKNOWN+UNKNOWN_LETTER*word.length()+Math.max(0,word.length()-8);
            return personal.contains(word) ? Math.min(p,PERSONAL) : p;
        }

        void offer(String text,float language,float taps,int edits,boolean gap) {
            if (text.indexOf(' ')<0 && text.indexOf('.')<0 && !plausible(text,model)) return;
            best=Math.min(best,language+taps);
            readings.merge(text,new Reading(text,language+taps,taps,edits,gap),
                    (a,b)->a.score<=b.score ? a : b);
        }

        /** A partial score can only grow. Leave room for a rival to lower our confidence. */
        boolean hopeless(float partial) { return partial>best+2; }

        List<Reading> ranked() {
            List<Reading> result=new ArrayList<>(readings.values());
            result.sort(Comparator.comparingDouble(Reading::score).thenComparing(Reading::text));
            return result;
        }
    }

    private boolean part(String s) { return s.length()>=2 || s.equals("i") || s.equals("a"); }
    private boolean known(String s, WordModel model) {
        if (CHAT.contains(s)) return true;
        if (!words.contains(s)) return false;
        return modelOnly.contains(s) ? model.ids.getOrDefault(s,WordModel.WORDS)<TRUSTED : true;
    }
    private boolean plausible(String s, WordModel model) {
        if (!modelOnly.contains(s) || model.ids.getOrDefault(s,WordModel.WORDS)<TRUSTED) return true;
        int mark=s.indexOf('\'');
        return mark>0 && part(s.substring(0,mark)) && words.contains(s.substring(0,mark));
    }

    private static float limit(int letters) { return letters<=3 ? 8 : 11; }

    private record Head(String word,int next,float taps,float score,int edits) {}

    // Look for word boundaries inside the taps. The cheapest first words get a
    // model state each, which is then shared by every spelling of the second word.
    // A long run can hide a second boundary.
    private void splits(Session s,String keys,Point[] points,int from,String before,Head so) {
        int n=keys.length();
        boolean dotted=keys.indexOf('.')>=0;
        List<Head> heads=new ArrayList<>();
        s.at(s.left+before);
        for (var m:words.heads(keys,points,from,profile,6.5f,h->part(h.word()) && h.end()+2<=n && h.edits()<=2)) {
            // Short words need cleaner evidence.
            if (m.word().length()==1 && m.edits()>0 || m.word().length()==2 && m.edits()>1) continue;
            float language=s.language(m.word());
            if (language>=RARE || !plausible(m.word(),s.model)) continue;
            for (int skip=0;skip<=1;skip++) {
                int next=m.end()+skip;
                char c=keys.charAt(m.end());
                if (dotted && (skip==0 || c!='.') || skip==1 && c!='.' && !TapSearch.spaceKey(c)) continue;
                if (n-next<2 && (skip==0 || "ai".indexOf(keys.charAt(next))<0)) continue;
                float gap=skip==0 ? TapSearch.MISSED_SPACE :
                        Math.max(.5f,TapSearch.slip(c,' ',points==null ? null : points[m.end()],profile));
                float taps=so.taps+m.cost()+gap;
                if (taps<=15) heads.add(new Head(m.word(),next,taps,so.score+m.cost()+gap+language,so.edits+m.edits()+1));
            }
        }
        heads.sort(Comparator.comparingDouble(Head::score).thenComparing(Head::word).thenComparing(Head::next));
        Map<Integer,List<TapSearch.Match>> tails=new HashMap<>();
        Set<String> tested=new HashSet<>();
        for (Head h:heads) {
            if (s.hopeless(h.score) || tested.size()==5) break;
            if (!tested.add(h.word)) continue;
            for (Head same:heads) if (same.word.equals(h.word))
                for (var t:tails.computeIfAbsent(same.next,i->words.whole(keys,points,i,profile,6.5f))) {
                    int letters=t.word().length();
                    if (!part(t.word()) || letters==1 && (t.edits()>0 || same.taps>5) || letters==2 && t.edits()>1) continue;
                    float taps=same.taps+t.cost();
                    if (taps>15 || s.hopeless(same.score+t.cost())) continue;
                    s.at(s.left+before+h.word+" ");
                    float language=s.language(t.word());
                    if (language<RARE && plausible(t.word(),s.model)) s.offer(before+h.word+" "+t.word(),same.score-same.taps+language,taps,same.edits+t.edits(),true);
                }
        }
        if (before.isEmpty() && !dotted) for (Head h:heads.subList(0,Math.min(4,heads.size())))
            if (n-h.next>=6 && h.edits<=2 && !s.hopeless(h.score)) splits(s,keys,points,h.next,h.word+" ",h);
        s.at(s.left);
    }

    private static boolean address(String typed) {
        int dot=typed.indexOf('.');
        return typed.length()<4 || dot!=typed.lastIndexOf('.') || typed.startsWith("www.") || DOMAINS.contains(typed.substring(dot+1));
    }

    private static boolean literalDot(String typed) {
        int dot=typed.indexOf('.');
        String tail=typed.substring(dot+1);
        return dot<2 || tail.length()<3 || address(typed);
    }

    private static int strength(float margin,float rival,Reading r,int letters) {
        if (margin<1.5f) return NEVER;
        if (r.edits>=2 || letters<=3 && r.taps>TapSearch.SWAPPED || margin<4 || rival<1) return BOLD;
        return r.taps<=TapSearch.SWAPPED && margin>=6 && rival>=2 ? CAREFUL : BALANCED;
    }

    TapResult suggest(String typed, String left, WordModel model, Set<String> personal, Point[] points, boolean space) {
        String keys = typed.toLowerCase(Locale.ROOT).replace('’', '\'');
        int n = keys.length();
        if (n == 0 || n > 30 || !keys.chars().allMatch(c -> ALPHABET.indexOf(c)>=0 || c=='.'))
            return new TapResult(List.of(),NEVER);
        boolean dotted=keys.indexOf('.')>=0;
        Session s=new Session(left,model,personal);
        s.at(left);
        float literal;
        if (dotted) {
            int dot=keys.indexOf('.');
            literal=s.language(keys.substring(0,dot))+STOP+TapSearch.MISSED_SPACE;
            if (dot<n-1) {
                s.at(left+keys.substring(0,dot+1)+" ");
                literal+=s.language(keys.substring(dot+1));
                s.at(left);
            }
        } else literal=s.language(keys);
        s.best=literal;
        // A dot inside a word can also be a low M.
        if (n>=2 && (!dotted || !address(keys))) for (var m:words.whole(keys,points,0,profile,limit(n)))
            if (m.edits()>0) s.offer(m.word(),s.language(m.word()),m.cost(),m.edits(),false);
        boolean known=known(keys,model);
        if (!personal.contains(keys) && (!dotted || !literalDot(keys)) && (!known || n>=6))
            splits(s,keys,points,0,"",new Head("",0,0,0,0));
        // M sits directly above the period.
        if (space && !known && !dotted && n>=3 && keys.endsWith("m")) {
            float stop=STOP+Math.max(.5f,TapSearch.slip('m','.',points==null ? null : points[n-1],profile));
            for (var m:words.whole(keys.substring(0,n-1),points==null ? null : Arrays.copyOf(points,n-1),0,profile,5.5f))
                if (m.edits()<=1) s.offer(m.word()+".",s.language(m.word()),m.cost()+stop,m.edits()+1,false);
        }
        List<Reading> edits=s.ranked();
        String correction=null;
        int level=NEVER;
        if (!edits.isEmpty()) {
            Reading best=edits.get(0);
            float margin=literal-best.score, rival=edits.size()>1 ? edits.get(1).score-best.score : 20;
            correction=best.text;
            level=strength(margin,rival,best,n);
            boolean contraction=best.text.replace("'","").equals(keys);
            // Two-letter entries in the word lists include many abbreviations that are more often typos.
            if (n==2 && !CHAT.contains(keys)) level=margin>=(contraction ? 5 : 6.5f) && best.edits==1 && !best.gap ? BOLD : NEVER;
            else if (known) level=realWord(keys,best,margin,points,model.ids.containsKey(keys));
            if (dotted) level=Math.max(level,margin<4 ? NEVER : best.edits==1 ? BALANCED : BOLD);
            if (personal.contains(keys) || typed.substring(1).chars().anyMatch(Character::isUpperCase)) level=NEVER;
        }
        // Completions are for the strip. They never compete for an automatic change on Space.
        Map<String,Float> strip=new HashMap<>();
        for (Reading r:edits) strip.put(r.text,r.score);
        if (!dotted) for (String w:words.completions(keys)) if (w.length()>n)
            strip.merge(w,1.6f+1.05f*(w.length()-n)+s.language(w),Math::min);
        List<String> best=new ArrayList<>(strip.keySet());
        best.sort(Comparator.<String,Float>comparing(strip::get).thenComparing(Comparator.naturalOrder()));
        if (best.size()>3) best=new ArrayList<>(best.subList(0,3));
        if (level<NEVER && !best.contains(correction)) best.set(best.size()-1,correction);
        return new TapResult(best,level,level<NEVER ? correction : null);
    }

    // Both spellings are words, so the taps alone can't show a mistake. Require one touch near the
    // edge of its key and a large difference in context. A missing apostrophe can wait for the next word.
    // The model knows nothing about rarer dictionary words, so the alternative must itself be expected.
    private int realWord(String keys,Reading best,float margin,Point[] points,boolean modeled) {
        if (best.text.endsWith("n't") && best.text.replace("'","").equals(keys)) return margin>=3 ? BALANCED : NEVER;
        if (best.gap) return NEVER;
        return points!=null && keys.length()>=3 && best.edits==1 && best.text.length()==keys.length() &&
                best.taps<=2.5f && margin>=5 && (modeled || best.score-best.taps<=8) ? BOLD : NEVER;
    }

    /** One way to divide the taps into two words. The cost covers a space that is out of place. */
    private record Division(String keys,Point[] points,int end,int start,float cost) {}

    private static Division swapped(String keys,Point[] points,int i,int end) {
        char[] c=keys.toCharArray();
        char first=c[i];
        c[i]=c[i+1];
        c[i+1]=first;
        Point[] moved=points==null ? null : points.clone();
        if (moved!=null) {
            Point p=moved[i];
            moved[i]=moved[i+1];
            moved[i+1]=p;
        }
        return new Division(new String(c),moved,end,end+1,TapSearch.SWAPPED);
    }

    /** Reconsider the previous word and the space after it, now that the next word is complete. */
    TapResult joins(String raw, String left, WordModel model, Set<String> personal, Point[] points) {
        TapResult none=new TapResult(List.of(),NEVER);
        String keys=raw.toLowerCase(Locale.ROOT).replace('’','\'');
        if (raw.length()>30 || !keys.matches("[a-z][a-z']* {1,2}[a-z']+") || !raw.substring(1).equals(raw.substring(1).toLowerCase(Locale.ROOT)))
            return none;
        int gap=keys.indexOf(' '), next=keys.lastIndexOf(' ')+1, n=keys.length();
        String a=keys.substring(0,gap), b=keys.substring(next);
        boolean twice=next-gap>1;
        if (personal.contains(a) || personal.contains(b) || gap<2 && !twice) return none;
        boolean aKnown=known(a,model), bKnown=known(b,model);
        // The game or editor already changed this word, so its touches no longer line up.
        boolean settled=points!=null && points[0]==null;
        Session s=new Session(left,model,personal);
        s.at(left);
        float first=s.language(a);
        // A lone letter can be the start of a list or a label. Only attach it to a fragment,
        // or drop it after a word that already ends with that letter.
        boolean fragment=b.length()==1 && !twice;
        boolean echo=fragment && settled && a.endsWith(b);
        if (fragment && !echo && (b.equals("a") || b.equals("i") || aKnown)) return none;
        s.at(left+a+" ");
        float literal=first+s.language(b)+(twice ? TapSearch.REPEATED : 0), kept=literal;
        var tails=words.whole(keys,points,next,profile,limit(b.length()));
        for (var t:tails) kept=Math.min(kept,first+t.cost()+s.language(t.word())+(twice ? TapSearch.REPEATED : 0));
        s.best=kept;
        s.at(left);
        if (echo) s.offer(a,first,TapSearch.SWAPPED,1,true);
        else if (!twice && a.length()+b.length()>=3) for (var m:words.whole(keys,points,0,profile,12)) {
            // Keep every letter. Only the space is in doubt.
            if (m.word().length()<a.length()+b.length() || fragment && m.word().charAt(m.word().length()-1)!=b.charAt(0)) continue;
            s.offer(m.word(),s.language(m.word()),m.cost(),m.edits(),true);
        }
        List<Division> divisions=new ArrayList<>();
        if (twice) {
            // One of the two spaces was a letter from the row above.
            divisions.add(new Division(keys,points,gap+1,next,0));
            divisions.add(new Division(keys,points,gap,gap+1,0));
        } else if (!fragment) {
            divisions.add(new Division(keys,points,gap,next,0));
            if (!settled && b.length()>1) divisions.add(swapped(keys,points,gap,gap+1));
            if (!settled && gap>1) divisions.add(swapped(keys,points,gap-1,gap-1));
        }
        for (Division d:divisions) {
            boolean moved=twice || d.cost>0;
            String head=d.keys.substring(0,d.end), tail=d.keys.substring(d.start);
            float room=twice ? 8 : moved ? 5.5f : limit(gap);
            List<Head> heads=new ArrayList<>();
            s.at(left);
            for (var m:words.whole(head,d.points==null ? null : Arrays.copyOf(d.points,d.end),0,profile,room)) {
                if (!part(m.word()) || m.word().equals(a) || !plausible(m.word(),model)) continue;
                heads.add(new Head(m.word(),0,d.cost+m.cost(),d.cost+m.cost()+s.language(m.word()),m.edits()+(d.cost>0 ? 1 : 0)));
            }
            // Only the second space can be a letter if the first word stays as it is.
            if (twice && d.end==gap) heads.add(new Head(a,0,0,first,0));
            heads.sort(Comparator.comparingDouble(Head::score).thenComparing(Head::word));
            var endings=moved ? words.whole(d.keys,d.points,d.start,profile,room) : tails;
            for (Head h:heads.subList(0,Math.min(3,heads.size()))) {
                if (s.hopeless(h.score)) break;
                s.at(left+h.word+" ");
                if (tail.indexOf(' ')<0 && (!moved || known(tail,model)))
                    s.offer(h.word+" "+tail,h.score-h.taps+s.language(tail),h.taps,h.edits,moved);
                for (var t:endings) if (t.edits()>0 && part(t.word()) && plausible(t.word(),model) && !(twice && t.word().equals(b)))
                    s.offer(h.word+" "+t.word(),h.score-h.taps+s.language(t.word()),h.taps+t.cost(),h.edits+t.edits(),moved);
            }
        }
        s.at(left);
        List<Reading> found=s.ranked();
        if (found.isEmpty()) return none;
        Reading best=found.get(0);
        // It also has to beat correcting the current word alone.
        float margin=kept-best.score;
        int level=NEVER;
        int space=best.text.indexOf(' ');
        String head=space<0 ? "" : best.text.substring(0,space);
        boolean contraction=head.replace("'","").equals(a.replace("'",""));
        if (best.gap) {
            boolean intact=aKnown && bKnown;
            if (margin>=(intact ? 3.5f : 2)) level=intact || best.edits>1 || margin<4 ? BOLD : BALANCED;
        } else if (contraction) level=a.indexOf('\'')>=0 && !settled ? NEVER : margin>=4 ? BALANCED : margin>=2.5f ? BOLD : NEVER;
        else if (settled) level=NEVER;
        else if (!aKnown || a.length()==2 && !CHAT.contains(a) && margin>=6.5f) level=margin>=3 ? BOLD : NEVER;
        else if (points!=null && best.taps<=5 && margin>=6) level=BOLD;
        if (level==NEVER && margin<0) return none;
        return new TapResult(List.of(best.text),level,level<NEVER ? best.text : null);
    }
}
