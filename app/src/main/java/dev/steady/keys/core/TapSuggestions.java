package dev.steady.keys.core;

import java.util.*;
import dev.steady.keys.core.Board.Point;
import static dev.steady.keys.core.Decoder.TapResult;

/** Completions can be offered at any length. Only actual edits qualify for automatic replacement. */
final class TapSuggestions {
    TapProfile profile=TapProfile.GENERIC;
    private static final float ADJACENT=.68f, TWO_SLIPS=1.13f;
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz'";
    private static final Set<String> DOMAINS = Set.of("com","net","org","edu","gov","co","uk","me","io","ai",
            "app","dev","us","ca","de","fr","au","it","tv","in","info","xyz","tech","site","online");
    private final NavigableSet<String> words = new TreeSet<>();
    private final Map<Integer,List<String>> byLength=new HashMap<>();
    private final Set<String> modelOnly=new HashSet<>();
    void modelWord(String word) {
        modelOnly.add(word);
        if (word.length()>=5 && word.indexOf('\'')<0)
            byLength.computeIfAbsent(word.length(),n->new ArrayList<>()).add(word);
    }
    void dictionaryWord(String word) { modelOnly.remove(word); }
    void add(String word) { words.add(word); }
    void remove(String word) { words.remove(word); }

    private void offer(Map<String, Float> options, String word, float cost) {
        if (words.contains(word)) options.merge(word, cost, Math::min);
    }

    private static float substitution(char a, char b) {
        if (a == '\'' || b == '\'') return 1.2f;
        return Board.center(a).distance2(Board.center(b)) <= 2.3f ? ADJACENT : 1.23f;
    }

    private Map<String,Float> candidates(String prefix, boolean completions) {
        int n = prefix.length();
        Map<String, Float> options = new HashMap<>();
        if (completions) for (String word : words.tailSet(prefix)) {
            if (!word.startsWith(prefix)) break;
            if (word.length() > n) options.put(word, .16f + .105f * (word.length() - n));
        }
        if (n >= 2) {
            for (int i = 0; i <= n; i++) {
                String left = prefix.substring(0, i), right = prefix.substring(i);
                if (i < n) {
                    offer(options, left + right.substring(1), .87f);
                    if (i + 1 < n) offer(options,
                            left + right.charAt(1) + right.charAt(0) + right.substring(2), .34f);
                }
                for (int j = 0; j < ALPHABET.length(); j++) {
                    char c = ALPHABET.charAt(j);
                    offer(options, left + c + right, c == '\'' ? .18f : .79f);
                    if (i < n && c != right.charAt(0))
                        offer(options, left + c + right.substring(1), substitution(c, right.charAt(0)));
                }
            }
        }
        options.remove(prefix);
        return options;
    }

    private boolean token(String s, WordModel model, Set<String> personal) {
        return (s.length() >= 2 || s.equals("i") || s.equals("a")) &&
                (model.ids.containsKey(s) || personal.contains(s));
    }

    // Score both halves conditionally. Limit model work to splits with two whole-word tokens.
    private void splits(String typed, String left, WordModel model, Set<String> personal,
                        Map<String,Float> costs, Map<String,Integer> levels) {
        if (typed.length() < 4 || personal.contains(typed)) return;
        boolean known=words.contains(typed);
        // "Goodnight" and "good night" can both be intentional. Offer strong
        // splits for compounds but keep a recognized spelling intact.
        if (known && (typed.length()<6 || model.evidence(typed)>2f)) return;
        boolean dotted = typed.contains(".");
        int remaining = 6;
        for (int i=1; i<typed.length()-1 && remaining>0; i++) {
            char middle = typed.charAt(i);
            if (dotted && middle != '.') continue;
            String first = typed.substring(0,i);
            if (!token(first,model,personal)) continue;
            for (int skip = dotted ? 1 : 0; skip <= 1; skip++) {
                if (skip == 1 && (known || "bnm.".indexOf(middle) < 0)) continue;
                String second = typed.substring(i+skip);
                if (!token(second,model,personal) || dotted &&
                        (DOMAINS.contains(second) || first.equals("www") || second.length()<3)) continue;
                float a = model.evidence(first);
                model.prepare(left + first + " ");
                float b = model.evidence(second);
                model.prepare(left);
                remaining--;
                boolean shortPart = first.length()<2 || second.length()<2;
                float evidence = (a+b)*.5f;
                if (known && (shortPart || evidence<2.5f)) continue;
                float cost = (skip==1 ? .39f : .49f) + (shortPart ? .42f : 0) - .114f*evidence;
                String phrase = first + " " + second;
                costs.put(phrase,cost);
                int level = evidence >= 4 && !shortPart ? 1 : evidence >= 1.6f ? 2 : 3;
                if (Math.min(a,b)<-1 || shortPart || first.length()+second.length()<5) level = Math.max(level,3);
                if (known || evidence < .2f || dotted && (first.length()<2 || b<0)) level=4;
                if (dotted && first.length()==2 && evidence<3) level=4;
                levels.put(phrase,level);
            }
        }
    }

    // Look for two independent adjacent-key slips. A scan over one length bucket
    // avoids constructing the quadratic set of two-edit strings on each tap.
    private void nearby(String raw,Map<String,Float> found) {
        if (raw.length()<5 || raw.indexOf('\'')>=0) return;
        int space=raw.indexOf(' ');
        next: for (String w:byLength.getOrDefault(raw.length(),List.of())) {
            int errors=0;
            for (int i=0;i<w.length();i++) {
                char a=raw.charAt(i), b=w.charAt(i);
                if (a==b) continue;
                if (++errors>2) continue next;
                if (a==' ' ? "vbnmc".indexOf(b)<0 : Board.center(a).distance2(Board.center(b))>1.3f)
                    continue next;
            }
            if (errors==2) found.merge(w,space<0 ? TWO_SLIPS : .97f,Math::min);
        }
    }

    // A space can be an extra tap or stand in for one of its neighbors.
    // Compare the merged spelling to the literal pair in its own context.
    TapResult joins(String raw, String left, WordModel model, Set<String> personal,Point[] points) {
        if (raw.length()>30 || !raw.matches("[A-Za-z][a-z]+ [a-z]+")) return new TapResult(List.of(),4);
        String[] parts=raw.toLowerCase(Locale.ROOT).split(" ");
        String a=parts[0], b=parts[1];
        if (personal.contains(a) || personal.contains(b)) return new TapResult(List.of(),4);
        Map<String,Float> found=new HashMap<>();
        offer(found,a+b,.55f);
        for (char c : "vbnmc".toCharArray())
            offer(found,a+c+b,c=='c' || c=='v' ? .56f : .30f);
        boolean fragment=b.length()==1;
        if (fragment && (b.equals("a") || b.equals("i") || words.contains(a)))
            return new TapResult(List.of(),4);
        boolean compound=found.isEmpty() && (!words.contains(a) || !words.contains(b)) && raw.length()>=6;
        if (compound) nearby(a+" "+b,found);
        if (found.isEmpty()) return new TapResult(List.of(),4);
        model.prepare(left);
        float first=model.evidence(a);
        found.replaceAll((w,c)->c-profile.bonus(a+" "+b,w,points)-.12f*model.evidence(w)-(personal.contains(w) ? .8f : 0));
        String best=Collections.min(found.keySet(),Comparator.<String>comparingDouble(found::get).thenComparing(Comparator.naturalOrder()));
        float merged=model.evidence(best);
        model.prepare(left+a+" ");
        float second=model.evidence(b);
        model.prepare(left);
        boolean neighbor=best.length()==raw.length();
        boolean weakPart=!model.ids.containsKey(a) || !model.ids.containsKey(b) ||
                Math.min(first,second)<1.0f;
        int level=4;
        if (personal.contains(best) || model.ids.containsKey(best) && merged>=.6f) {
            if (weakPart && merged>=1.5f) level=2;
            else if (neighbor && merged+2>=Math.min(first,second) && Math.max(first,second)<7) level=3;
            if (neighbor && merged>Math.min(first,second)+1.2f && second<6) level=2;
        }
        if (!neighbor && !weakPart) level=4;
        if (compound || fragment) level=merged>=2.5f && weakPart ? 3 : 4;
        if (level==4 && (!weakPart && Math.min(first,second)>merged || merged<0))
            return new TapResult(List.of(),4);
        return new TapResult(List.of(best),level);
    }

    private static boolean spaceKey(char key) { return "bnm".indexOf(key)>=0; }

    // Only combine edits with a mistyped space when both halves look like words.
    // Keep either a literal model token or nearby dictionary alternatives.
    private Map<String,Float> half(String input, WordModel model, Set<String> personal) {
        if (token(input,model,personal)) return Map.of(input,0f);
        if (input.length()>24) return Map.of();
        Map<String,Float> options=candidates(input,false);
        options.entrySet().removeIf(e->e.getValue()>1 || e.getKey().length()<3 ||
                !token(e.getKey(),model,personal));
        return options;
    }

    // A second missed space can leave three good tokens. Require intact words
    // and score each in sequence. Don't search arbitrary multi-word rewrites.
    private void triple(String typed,String left,WordModel model,Map<String,Float> costs,Map<String,Integer> levels) {
        if (typed.length()<11) return;
        for (int i=3;i<=typed.length()-8;i++) {
            if (!spaceKey(typed.charAt(i))) continue;
            String a=typed.substring(0,i);
            if (!model.ids.containsKey(a) || model.evidence(a)<2) continue;
            for (int j=i+4;j<=typed.length()-4;j++) {
                if (!spaceKey(typed.charAt(j))) continue;
                String b=typed.substring(i+1,j), c=typed.substring(j+1);
                if (!model.ids.containsKey(b) || !model.ids.containsKey(c)) continue;
                model.prepare(left+a+" ");
                float second=model.evidence(b);
                model.prepare(left+a+" "+b+" ");
                float third=model.evidence(c);
                model.prepare(left);
                if (second<2 || third<2) continue;
                String phrase=a+" "+b+" "+c;
                costs.put(phrase,1.1f-.038f*(model.evidence(a)+second+third));
                levels.put(phrase,3);
            }
        }
    }

    // Try one local spelling edit on either side of a missing boundary.
    // Do the cheap dictionary search first. Reuse one model state for all
    // second-word alternatives and cap the number of distinct first words.
    private void splitEdits(String typed,String left,WordModel model,Set<String> personal,
                            Map<String,Float> costs,Map<String,Integer> levels) {
        if (typed.length()<7 || words.contains(typed) || typed.contains(".") || personal.contains(typed)) return;
        triple(typed,left,model,costs,levels);
        record Pair(String a,String b,float edit,boolean stray,boolean both) {}
        List<Pair> pairs=new ArrayList<>();
        for (int i=3;i<=typed.length()-3;i++) {
            String a=typed.substring(0,i);
            boolean first=token(a,model,personal);
            for (int skip=0;skip<=1;skip++) {
                if (skip==1 && (!spaceKey(typed.charAt(i)) || i+4>typed.length())) continue;
                String b=typed.substring(i+skip);
                boolean second=token(b,model,personal);
                if (first && second || !first && !second && (skip==0 || typed.length()<10)) continue;
                var heads=half(a,model,personal);
                if (heads.isEmpty()) continue;
                var tails=half(b,model,personal);
                for (var h:heads.entrySet()) for (var t:tails.entrySet()) {
                    if (!first && !second && (h.getValue()>.7f || t.getValue()>.7f ||
                            model.evidence(h.getKey())<3)) continue;
                    pairs.add(new Pair(h.getKey(),t.getKey(),h.getValue()+t.getValue(),skip==1,!first && !second));
                }
            }
        }
        pairs.sort(Comparator.comparingDouble((Pair p)->p.edit-.09*model.evidence(p.a))
                .thenComparing(Pair::a).thenComparing(Pair::b));
        Set<String> tested=new HashSet<>();
        for (Pair p:pairs) {
            if (!tested.add(p.a)) continue;
            if (tested.size()>4) break;
            float a=model.evidence(p.a);
            if (a<0) continue;
            model.prepare(left+p.a+" ");
            for (Pair candidate:pairs) if (candidate.a.equals(p.a)) {
                float b=model.evidence(candidate.b);
                if (b<0) continue;
                String phrase=p.a+" "+candidate.b;
                if (candidate.both && (b<1 || a+b<10)) continue;
                float cost=(candidate.stray ? .74f : .84f)+candidate.edit-.057f*(a+b);
                if (cost>=costs.getOrDefault(phrase,Float.POSITIVE_INFINITY)) continue;
                costs.put(phrase,cost);
                levels.put(phrase, !candidate.stray && Math.min(a,b)>=2 && a+b>=12 ? 2 : a+b>=6 ? 3 : 4);
            }
            model.prepare(left);
        }
    }

    // A period by the edge of Space can hide a boundary even if the next
    // word also contains typos. Keep recognizable domains and short suffixes.
    private void dottedEdits(String raw,String left,WordModel model,Set<String> personal,
                             Point[] points,Map<String,Float> costs,Map<String,Integer> levels) {
        int i=raw.indexOf('.');
        if (points==null || i<3 || i!=raw.lastIndexOf('.') || raw.length()-i<6 ||
                profile.support('.',' ',points[i])<.4f) return;
        String a=raw.substring(0,i), b=raw.substring(i+1);
        if (a.equals("www") || !token(a,model,personal) || words.contains(b) || DOMAINS.contains(b)
                || personal.contains(a) || personal.contains(b) || model.evidence(a)<2) return;
        var options=candidates(b,false);
        nearby(b,options);
        model.prepare(left+a+" ");
        for (var e:options.entrySet()) {
            String w=e.getKey();
            float evidence=model.evidence(w);
            if (w.length()!=b.length() || evidence<3 || DOMAINS.contains(w)) continue;
            String phrase=a+" "+w;
            costs.put(phrase,.74f+e.getValue()-.10f*evidence);
            levels.put(phrase,evidence>=5 ? 3 : 4);
        }
        model.prepare(left);
    }

    // Require a single neighboring slip, a clear physical preference for the
    // alternative and a large contextual advantage before touching a real word.
    private boolean strongSlip(String raw,String word,Point[] points) {
        if (points==null || raw.length()!=word.length() || profile.count<100) return false;
        for (int i=0;i<raw.length();i++) {
            char a=raw.charAt(i),b=word.charAt(i);
            if (a!=b) {
                Point p=points[i];
                return p!=null && Board.center(a).distance2(p)>=.16f &&
                        Board.center(b).distance2(p)<.48f && profile.support(a,b,p)>.7f;
            }
        }
        return false;
    }

    TapResult suggest(String typed, String left, WordModel model, Set<String> personal,Point[] points) {
        String prefix = typed.toLowerCase(Locale.ROOT).replace('’', '\'');
        int n = prefix.length();
        if (n == 0 || n > 30 || !prefix.chars().allMatch(c -> ALPHABET.indexOf(c)>=0 || c=='.'))
            return new TapResult(List.of(),4);
        Map<String,Float> options = prefix.contains(".") ? new HashMap<>() : candidates(prefix,true);
        Map<String,Integer> levels = new HashMap<>();
        boolean known = words.contains(prefix);
        if (!known && !prefix.contains(".")) nearby(prefix,options);
        options.replaceAll((word,cost) -> {
            float evidence = model.ids.containsKey(word) ? model.evidence(word) : -1;
            float edit = n == 2 && !word.startsWith(prefix) ? .60f : 0;
            // Prefix completion never fires on a space. Avoid overwriting valid spellings.
            if (n >= 3 && !word.startsWith(prefix) && !known && model.ids.containsKey(word)) {
                int level = cost <= .35f ? 1 : cost <= .88f ? 2 : 3;
                if (evidence < 1 || n==3 && cost>.35f) level = Math.max(level,3);
                if (evidence < -1) level = 4;
                if (cost==TWO_SLIPS && (evidence<.5f || n==5 && evidence<3)) level=4;
                levels.put(word,level);
            } else if (n>=3 && cost==ADJACENT && modelOnly.contains(prefix) && !modelOnly.contains(word)
                    && model.evidence(prefix)<-1 && evidence>10 && typed.equals(prefix)) {
                // Model tokens include noisy spellings absent from the spelling dictionary.
                levels.put(word,3);
            } else if (known && n>=3 && cost==ADJACENT && typed.equals(prefix) &&
                    !personal.contains(prefix) && !modelOnly.contains(word) && evidence>=6 &&
                    evidence-model.evidence(prefix)>5 && model.evidence(prefix)<2 &&
                    strongSlip(prefix,word,points)) {
                levels.put(word,3);
            } else if (word.endsWith("n't") && word.replace("'","").equals(prefix)
                    && evidence-model.evidence(prefix)>4 && !prefix.equals("cant")) levels.put(word,2);
            return cost + edit - .102f * evidence - (personal.contains(word) ? .9f : 0);
        });
        splits(prefix, left, model, personal, options, levels);
        splitEdits(prefix,left,model,personal,options,levels);
        dottedEdits(prefix,left,model,personal,points,options,levels);
        if (points!=null) options.replaceAll((word,cost)->cost-profile.bonus(prefix,word,points));
        List<String> best = options.keySet().stream().sorted(Comparator.<String,Float>comparing(options::get)
                .thenComparing(Comparator.naturalOrder())).limit(3).collect(java.util.stream.Collectors.toList());
        if (best.isEmpty() || personal.contains(prefix) || typed.substring(1).chars().anyMatch(Character::isUpperCase))
            return new TapResult(best,4);
        int level = levels.getOrDefault(best.get(0),4);
        if (best.size()>1) {
            float margin = options.get(best.get(1))-options.get(best.get(0));
            if (margin < .065f) level = Math.max(level,3);
            else if (margin < .22f) level = Math.max(level,2);
        }
        return new TapResult(best,level);
    }
}
