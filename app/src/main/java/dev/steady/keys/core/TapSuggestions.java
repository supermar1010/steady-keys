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
    private static final Set<String> DOMAINS = Set.of("com","net","org","edu","gov","co","uk","me","io","ai",
            "app","dev","us","ca","de","fr","au","it","tv","in","info","xyz","tech","site","online");
    // Dictionary words outside the model's vocabulary, and strings in neither.
    private static final float RARE=16, UNKNOWN=17, UNKNOWN_LETTER=.5f, PERSONAL=6, STOP=2.5f;
    // Everyday shorthand that neither word list has. It is only protected, never suggested.
    private static final Set<String> CHAT=Set.of("lol","lmao","omg","idk","btw","tbh","imo","pls","plz","thx","brb",
            "ngl","fyi","asap","wifi","rn","ur","tmrw","jk","nvm","ily","smh","irl","dm","fb","gif","app","apps","url","html",
            "eta","diy","bbq","ikr","wtf","bff","faq","pdf","usb","gps","ok","ty","np","hr","pm","am","tv","vs","mr","mrs","dr","st",
            "lg","vg","mfg","glg","hdl","kp","ka","zb","evtl","vlt","iwie","iwas","jz","nh","bzw","usw","gg","sbf","ubf",
            "ui","ux","qa","pr","cv","cpu","gpu","ram","ssd","aws","gcp","dns","vpn","ssh","sql","css","api","sdk","ios","cto",
            "ceo","cfo","coo","gpa","phd","mba","bsc","msc","nyc","ufc","tmi","fam","bnb","lkw","pkw","ard","zdf","wdr","ndr",
            "swr","mdr","rbb","cdu","csu","spd","fdp","afd","bvg","hbf","adac","bwl","vwl","std","min","nr","wlan","wg","bg","hh",
            "ec","ice","nich","joa","nö","nee","jap","ey","nem","ner","nen","ma","isses","gehts","lia","lea","ole","bo","mo","jo",
            "lu","udo","ida","ina","ada","leo","mia","kai");
    // Below this share a language only lends words to the other one.
    private static final float GUEST=.35f;
    private static final float UMLAUT_MARGIN=1.5f;
    // A short word this unlikely gives way to one that is likelier by this much. Abbreviations stay below.
    private static final float DOUBTFUL=12, CLEAR=6;
    private static final int NEVER=4, BOLD=3, BALANCED=2, CAREFUL=1;
    private final Languages languages;
    TapSuggestions(Languages languages) { this.languages=languages; }

    /** {@code edits} counts spelling edits and wrong boundaries. {@code gap} means a boundary moved. */
    private record Reading(String text,float score,float taps,int edits,boolean gap) {}

    private final class Session {
        final String left;
        final Map<String,Reading> readings=new HashMap<>();
        float best=Float.POSITIVE_INFINITY; // Including the literal reading.

        Session(String left) { this.left=left; }

        void at(String context) { languages.at(context); }

        float language(String word) {
            float p=-languages.score(word);
            boolean german=german();
            if (p==Float.POSITIVE_INFINITY) p=german && valid(word) ? RARE+(word.equals(Spelling.capitalize(word)) ? 0 : 1) :
                    // Few names or abbreviations run past eight letters. Two joined words often do, but German joins them on purpose.
                    UNKNOWN+UNKNOWN_LETTER*word.length()+Math.max(0,word.length()-8)*Math.min(1,2*languages.share(languages.english));
            return languages.isPersonal(word) ? Math.min(p,PERSONAL) : p;
        }

        void offer(String text,float language,float taps,int edits,boolean gap) {
            if (text.indexOf(' ')<0 && text.indexOf('.')<0 && !plausible(text)) return;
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
    private boolean german() { return languages.german!=null && languages.share(languages.german)>=GUEST; }
    /** German spellings that the word list leaves out. */
    private boolean valid(String s) {
        return s.length()>=4 && (languages.german.obscure(s) || languages.german.obscure(Spelling.capitalize(s))) || compound(s);
    }
    private boolean compound(String s) { return s.length()>=8 && languages.german.compound(s.toLowerCase(Locale.ROOT)); }
    /** Whether a language has this exact form, other than as a name. */
    private boolean has(Language l,String s) {
        int at=Languages.exact(l,s);
        return at>=0 && l.known(at);
    }
    /** A valid word in any language, perhaps still without its capital. */
    private boolean known(String s) {
        if (CHAT.contains(s)) return true;
        String key=s.toLowerCase(Locale.ROOT);
        for (Language l:languages.all()) {
            int at=l.find(key);
            if (at>=0 && l.known(at) && (l!=languages.german || !l.name(at) || german())) return true;
        }
        return german() && valid(s);
    }
    /** Whether no language has this word, so it is a name, slang or a mistake. Doesn't depend on the context. */
    boolean unknown(String word) {
        String key=word.toLowerCase(Locale.ROOT).replace('’','\'');
        if (key.length()<3 || CHAT.contains(key) || !Spelling.relaxed(key).equals(key)) return false;
        for (Language l:languages.all()) {
            int at=l.find(key);
            if (at>=0 && (l.known(at) || l.bare(at))) return false;
        }
        return languages.german==null || !languages.german.obscure(key) &&
                !languages.german.obscure(Spelling.capitalize(key)) && !languages.german.compound(key);
    }
    private boolean plausible(String s) {
        boolean found=false;
        for (Language l:languages.all()) {
            int at=Languages.exact(l,s);
            if (at>=0 && l.plausible(at)) return true;
            found|=at>=0;
        }
        return !found;
    }

    /** Spellings from every language. A guest has less room for mistakes, since its words are unlikely anyway. */
    private List<TapSearch.Match> whole(String keys,Point[] points,int from,float limit) {
        return search((l,room)->l.search.whole(keys,points,from,profile,room),limit);
    }
    private List<TapSearch.Match> search(java.util.function.BiFunction<Language,Float,List<TapSearch.Match>> find,float limit) {
        Map<String,TapSearch.Match> result=new LinkedHashMap<>();
        for (Language l:languages.all()) {
            float room=l.active ? limit : limit+Math.max(-3,l.prior);
            for (var m:find.apply(l,room)) for (int e=m.entry();e<=m.entry()+(l.twin(m.entry()) ? 1 : 0);e++) {
                String word=l.text(e);
                result.merge(word+m.end(),word.equals(m.word()) ? m : new TapSearch.Match(e,word,m.end(),m.cost(),m.edits()),
                        (a,b)->a.cost()<=b.cost() ? a : b);
            }
        }
        return new ArrayList<>(result.values());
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
        for (var m:search((l,room)->l.search.heads(keys,points,from,profile,room,
                h->part(h.word()) && h.end()+2<=n && h.edits()<=2),6.5f)) {
            // Short words need cleaner evidence.
            if (m.word().length()==1 && m.edits()>0 || m.word().length()==2 && m.edits()>1) continue;
            float language=s.language(m.word());
            if (language>=RARE || !plausible(m.word())) continue;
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
        int rivals=languages.undecided() ? 10 : 5;
        for (Head h:heads) {
            if (s.hopeless(h.score) || tested.size()==rivals) break;
            if (!tested.add(h.word)) continue;
            for (Head same:heads) if (same.word.equals(h.word))
                for (var t:tails.computeIfAbsent(same.next,i->whole(keys,points,i,6.5f))) {
                    int letters=t.word().length();
                    if (!part(t.word()) || letters==1 && (t.edits()>0 || same.taps>5) || letters==2 && t.edits()>1) continue;
                    float taps=same.taps+t.cost();
                    if (taps>15 || s.hopeless(same.score+t.cost())) continue;
                    s.at(s.left+before+h.word+" ");
                    float language=s.language(t.word());
                    if (language<RARE && plausible(t.word())) s.offer(before+h.word+" "+t.word(),same.score-same.taps+language,taps,same.edits+t.edits(),true);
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

    TapResult suggest(String typed, String left, Point[] points, boolean space) {
        String keys = typed.toLowerCase(Locale.ROOT).replace('’', '\'');
        int n = keys.length();
        if (n == 0 || n > 30 || !keys.chars().allMatch(c -> Spelling.index((char)c)>=0 || c=='.'))
            return new TapResult(List.of(),NEVER);
        boolean dotted=keys.indexOf('.')>=0, upper=Character.isUpperCase(typed.charAt(0));
        Session s=new Session(left);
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
        // Sentence capitals and Shift look the same. Either way the capital stays.
        if (upper && !dotted) literal=Math.min(literal,s.language(Spelling.capitalize(keys)));
        s.best=literal;
        // A dot inside a word can also be a low M.
        if (n>=2 && (!dotted || !address(keys))) for (var m:whole(keys,points,0,limit(n)))
            if (m.edits()>0 || !(upper ? m.word().equalsIgnoreCase(keys) : m.word().equals(keys)))
                s.offer(m.word(),s.language(m.word()),m.cost(),m.edits(),false);
        boolean known=known(keys), personal=languages.isPersonal(keys);
        // A noun that no list has still gets its capital.
        if (known && !upper && !dotted && german() && missingCapital(keys))
            s.offer(Spelling.capitalize(keys),RARE,0,0,false);
        if (!personal && (!dotted || !literalDot(keys)) && (!known || n>=6))
            splits(s,keys,points,0,"",new Head("",0,0,0,0));
        // M sits directly above the period.
        if (space && !known && !dotted && n>=3 && keys.endsWith("m")) {
            float stop=STOP+Math.max(.5f,TapSearch.slip('m','.',points==null ? null : points[n-1],profile));
            for (var m:whole(keys.substring(0,n-1),points==null ? null : Arrays.copyOf(points,n-1),0,5.5f))
                if (m.edits()<=1) s.offer(m.word()+".",s.language(m.word()),m.cost()+stop,m.edits()+1,false);
        }
        List<Reading> edits=s.ranked();
        String correction=null;
        int level=NEVER;
        // The reading the correction comes from, so its margin and kind can be reported.
        Reading chosen=null;
        float chosenMargin=0;
        if (!edits.isEmpty()) {
            Reading best=edits.get(0);
            float margin=literal-best.score, rival=edits.size()>1 ? edits.get(1).score-best.score : 20;
            correction=best.text;
            chosen=best;
            chosenMargin=margin;
            level=strength(margin,rival,best,n);
            boolean contraction=best.text.replace("'","").equals(keys);
            if (best.edits==0) level=restored(keys,best,margin);
            // Two-letter entries in the word lists include many abbreviations that are more often typos.
            else if (n<=3 && !CHAT.contains(keys) && !best.gap && literal>=DOUBTFUL && margin>=CLEAR && rival>=2 && best.edits==1) level=Math.min(BALANCED,level);
            else if (contraction && !apart(keys)) level=Math.min(level,margin>=4 ? BALANCED : margin>=2.5f ? BOLD : NEVER);
            else if (n==2 && !CHAT.contains(keys)) level=margin>=(contraction ? 5 : 6.5f) && best.edits==1 && !best.gap ? BOLD : NEVER;
            else if (known) {
                level=realWord(keys,best,margin,points);
                // Borrowed words are rarely hit off center right next to an everyday word.
                if (level==BOLD && rival>=2 && guest(keys)) level=BALANCED;
            }
            // A rival that the taps don't support shouldn't keep a noun from getting its capital.
            if (level==NEVER && best.edits>0 && known && !dotted) for (Reading r:edits) if (r.edits==0) {
                level=restored(keys,r,literal-r.score);
                if (level<NEVER) {
                    correction=r.text;
                    chosen=r;
                    chosenMargin=literal-r.score;
                }
                break;
            }
            if (dotted) level=Math.max(level,margin<4 ? NEVER : best.edits==1 ? BALANCED : BOLD);
            if (foreign(correction) || personal || Spelling.drawnOut(keys,correction) || typed.substring(1).chars().anyMatch(Character::isUpperCase)) level=NEVER;
        }
        // Completions are for the strip. They never compete for an automatic change on Space.
        Map<String,Float> strip=new HashMap<>();
        for (Reading r:edits) strip.put(r.text,r.score);
        if (!dotted) for (Language l:languages.all()) l.search.completions(keys,(entry,length,cost)->{
            if (length<=n) return;
            for (int e=entry;e<=entry+(l.twin(entry) ? 1 : 0);e++)
                strip.merge(l.text(e),1.6f+1.05f*(length-n)+cost-languages.completion(l,e),Math::min);
        });
        // The strip has room for three words, not three forms of one.
        List<String> best=new ArrayList<>();
        List<String> order=new ArrayList<>(strip.keySet());
        order.sort(Comparator.<String,Float>comparing(strip::get).thenComparing(Comparator.naturalOrder()));
        for (String w:order) {
            if (best.size()==3) break;
            if (best.stream().noneMatch(w::equalsIgnoreCase)) best.add(w);
        }
        if (level<NEVER && !best.contains(correction)) best.set(best.size()-1,correction);
        CorrectionFeedback.Kind kind=level<NEVER ?
                CorrectionFeedback.classify(keys,correction,chosen.edits,chosen.gap) : null;
        return new TapResult(best,level,level<NEVER ? correction : null,kind,chosenMargin);
    }

    /** Whether English also has this contraction as a word without its apostrophe, such as "were" and "id". */
    /** Whether only another language than the one being typed has this word. */
    private boolean guest(String keys) {
        Language home=languages.settled();
        return home!=null && !CHAT.contains(keys) && !has(home,keys) && !has(home,Spelling.capitalize(keys));
    }
    private boolean foreign(String word,String context) {
        languages.at(context);
        return guest(word);
    }
    private boolean bare(String s) {
        int at=languages.english.find(s);
        return at>=0 && languages.english.bare(at);
    }
    private boolean apart(String keys) { return has(languages.english,keys); }

    private boolean missingCapital(String keys) {
        for (Language l:languages.all()) if (l.find(keys)>=0) return false;
        return compound(keys) || languages.german.obscure(Spelling.capitalize(keys)) && !languages.german.obscure(keys);
    }

    /** An English contraction in a German sentence, such as "we're" for "were". */
    private boolean foreign(String text) {
        return languages.german!=null && text.indexOf('\'')>=0 && languages.share(languages.english)<GUEST &&
                Arrays.stream(text.split(" ")).anyMatch(w->w.indexOf('\'')>=0 && !has(languages.german,w));
    }

    // The same keys with capitals, umlauts or ß. Nothing was mistyped, so this only depends on what else the
    // plain spelling could be. A word from the other language gives way if that language is unlikely here.
    private int restored(String keys,Reading best,float margin) {
        if (CHAT.contains(keys) && (languages.share(languages.english)>=GUEST || !best.text.equalsIgnoreCase(keys))) return NEVER;
        // "Uber" and "sus" are no German words in an English sentence. A capital does no harm there.
        if (!german() && !best.text.equalsIgnoreCase(keys)) return NEVER;
        boolean plain=german() && languages.german.obscure(keys), shared=false;
        float share=plain ? languages.share(languages.german) : 0;
        for (Language l:languages.all()) if (has(l,keys)) {
            plain=true;
            share=Math.max(share,languages.share(l));
            shared|=has(l,best.text);
        }
        if (plain && languages.predicate() && !shared && best.text.equalsIgnoreCase(keys)) return NEVER;
        if (!plain || share<GUEST) return margin>=1.5f ? CAREFUL : best.text.equalsIgnoreCase(keys) && margin>=(share<GUEST/2 ? 0 : .5f) ? BALANCED : NEVER;
        if (!shared) return margin>=5 && share<1-GUEST ? BALANCED : NEVER;
        return margin>=(best.text.equalsIgnoreCase(keys) ? 1.2f : UMLAUT_MARGIN) ? BALANCED : NEVER;
    }

    // Both spellings are words, so the taps alone can't show a mistake. Require one touch near the
    // edge of its key and a large difference in context. A missing apostrophe can wait for the next word.
    // The model knows nothing about rarer dictionary words, so the alternative must itself be expected.
    private int realWord(String keys,Reading best,float margin,Point[] points) {
        // The other language is no mistake. Compare as if the sentence were in the language of the typed word.
        float guest=Float.NEGATIVE_INFINITY;
        boolean modeled=false;
        for (Language l:languages.all()) {
            int at=l.find(keys);
            if (at<0) continue;
            guest=Math.max(guest,l.prior);
            modeled|=l.token(at)>=0;
        }
        if (guest>Float.NEGATIVE_INFINITY) margin+=guest;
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
    TapResult joins(String raw, String left, Point[] points) {
        TapResult none=new TapResult(List.of(),NEVER);
        String keys=raw.toLowerCase(Locale.ROOT).replace('’','\'');
        if (raw.length()>30 || !keys.matches("["+Spelling.LOWER+"]["+Spelling.LOWER+"']* {1,2}["+Spelling.LOWER+"']+") || !raw.substring(1).equals(raw.substring(1).toLowerCase(Locale.ROOT)))
            return none;
        int gap=keys.indexOf(' '), next=keys.lastIndexOf(' ')+1, n=keys.length();
        String a=keys.substring(0,gap), b=keys.substring(next);
        boolean twice=next-gap>1, upper=Character.isUpperCase(raw.charAt(0));
        if (languages.isPersonal(a) || languages.isPersonal(b) || Spelling.drawnOut(a,"") || gap<2 && !twice) return none;

        // The game or editor already changed this word, so its touches no longer line up.
        boolean settled=points!=null && points[0]==null;
        Session s=new Session(left);
        s.at(left);
        boolean aKnown=known(a), bKnown=known(b);
        float first=s.language(a);
        boolean doubtful=gap<=3 && first>=DOUBTFUL && !CHAT.contains(a);
        if (upper && s.language(Spelling.capitalize(a))<first) first=s.language(a=Spelling.capitalize(a));
        String typed=a;
        // A lone letter can be the start of a list or a label. Only attach it to a fragment,
        // or drop it after a word that already ends with that letter.
        boolean fragment=b.length()==1 && !twice;
        boolean echo=fragment && settled && a.endsWith(b);
        if (fragment && !echo && (b.equals("a") || b.equals("i") || aKnown)) return none;
        s.at(left+a+" ");
        float literal=first+s.language(b)+(twice ? TapSearch.REPEATED : 0), kept=literal;
        var tails=whole(keys,points,next,limit(b.length()));
        if (!german()) tails.removeIf(t->t.edits()==0 && !t.word().equalsIgnoreCase(b));
        for (var t:tails) kept=Math.min(kept,first+t.cost()+s.language(t.word())+(twice ? TapSearch.REPEATED : 0));
        s.best=kept;
        s.at(left);
        if (echo) s.offer(a,first,TapSearch.SWAPPED,1,true);
        else if (!twice && a.length()+b.length()>=3) for (var m:whole(keys,points,0,12)) {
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
            for (var m:whole(head,d.points==null ? null : Arrays.copyOf(d.points,d.end),0,room)) {
                if (!part(m.word()) || (upper ? m.word().equalsIgnoreCase(typed) : m.word().equals(typed)) || !plausible(m.word())) continue;
                heads.add(new Head(m.word(),0,d.cost+m.cost(),d.cost+m.cost()+s.language(m.word()),m.edits()+(d.cost>0 ? 1 : 0)));
            }
            // Only the second space can be a letter if the first word stays as it is.
            if (twice && d.end==gap) heads.add(new Head(a,0,0,first,0));
            heads.sort(Comparator.comparingDouble(Head::score).thenComparing(Head::word));
            var endings=moved ? whole(d.keys,d.points,d.start,room) : tails;
            for (Head h:heads.subList(0,Math.min(3,heads.size()))) {
                if (s.hopeless(h.score)) break;
                s.at(left+h.word+" ");
                if (tail.indexOf(' ')<0 && (!moved || known(tail)))
                    s.offer(h.word+" "+tail,h.score-h.taps+s.language(tail),h.taps,h.edits,moved);
                for (var t:endings) if ((t.edits()>0 || !t.word().equals(b)) && part(t.word()) && plausible(t.word()) && !(twice && t.word().equals(b)))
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
        boolean contraction=head.replace("'","").equals(a.replace("'","")) || Spelling.restores(a,head);
        if (best.gap) {
            boolean intact=aKnown && bKnown;
            if (margin>=(intact ? 3.5f : 2)) level=intact || best.edits>1 || margin<4 ? BOLD : BALANCED;
        } else if (contraction) level=a.indexOf('\'')>=0 && !settled ? NEVER : margin>=(bare(a) ? 2 : 4) ? BALANCED : margin>=2.5f ? BOLD : NEVER;
        else if (settled) level=NEVER;
        else if ((!aKnown || doubtful) && best.edits==1 && margin>=(first>=15 && best.taps<=TapSearch.MISSED_FIRST+.5f ? 3.3f : CLEAR)) level=BALANCED;
        else if (gap<=3 && best.edits==1 && best.taps<=6 && margin>=CLEAR+2 && foreign(a,left+best.text+" ")) level=BALANCED;
        else if (!aKnown || a.length()==2 && !CHAT.contains(a) && margin>=6.5f) level=margin>=3 ? BOLD : NEVER;
        else if (points!=null && best.taps<=5 && margin>=6) level=BOLD;
        s.at(left+best.text+" ");
        if (foreign(best.text)) level=NEVER;
        s.at(left);
        if (level==NEVER && margin<0) return none;
        CorrectionFeedback.Kind kind=level<NEVER ?
                CorrectionFeedback.classify(keys,best.text,best.edits,best.gap) : null;
        return new TapResult(List.of(best.text),level,level<NEVER ? best.text : null,kind,margin);
    }
}
