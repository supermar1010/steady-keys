package dev.steady.keys.core;

import java.util.*;
import java.util.function.Predicate;
import dev.steady.keys.core.Board.Point;

/**
 * Finds spellings that could explain a run of taps. Costs are in nats: how much less likely the
 * taps are under that spelling than under the literal keys. A slip near a key's edge is cheap.
 */
final class TapSearch {
    /** One word that accounts for the taps from the start of a scan up to {@code end}. */
    record Match(String word, int end, float cost, int edits, boolean slip) {}

    static final float MISSED=5.5f, MISSED_FIRST=7, MISSED_DOUBLE=4, MISSED_SPACE=4.8f, APOSTROPHE=1,
            EXTRA=5.5f, EXTRA_FAR=8, REPEATED=4, EXTRA_SPACE=5.5f, SWAPPED=4, FAR=9, VOWEL=6.5f;
    private static final String SPACE_NEIGHBORS="cvbnm";

    // First child / next sibling keeps 83k words in a few flat arrays.
    private int[] child=new int[1<<18], sibling=new int[1<<18];
    private char[] letter=new char[1<<18];
    private boolean[] ends=new boolean[1<<18];
    private int size=1;

    void add(String word) { ends[node(word,true)]=true; }
    void remove(String word) {
        int at=node(word,false);
        if (at>0) ends[at]=false;
    }
    boolean contains(String word) {
        int at=node(word,false);
        return at>0 && ends[at];
    }

    private int node(String word,boolean create) {
        int at=0;
        for (int i=0;i<word.length();i++) {
            char c=word.charAt(i);
            int next=child[at];
            while (next!=0 && letter[next]!=c) next=sibling[next];
            if (next==0) {
                if (!create) return -1;
                if (size==child.length) {
                    child=Arrays.copyOf(child,size*2);
                    sibling=Arrays.copyOf(sibling,size*2);
                    letter=Arrays.copyOf(letter,size*2);
                    ends=Arrays.copyOf(ends,size*2);
                }
                next=size++;
                letter[next]=c;
                sibling[next]=child[at];
                child[at]=next;
            }
            at=next;
        }
        return at;
    }

    List<String> completions(String prefix) {
        List<String> result=new ArrayList<>();
        int at=node(prefix,false);
        if (at>=0) complete(child[at],new StringBuilder(prefix),result);
        return result;
    }
    private void complete(int at,StringBuilder text,List<String> result) {
        for (;at!=0;at=sibling[at]) {
            text.append(letter[at]);
            if (ends[at]) result.add(text.toString());
            complete(child[at],text,result);
            text.setLength(text.length()-1);
        }
    }

    static boolean spaceKey(char c) { return SPACE_NEIGHBORS.indexOf(c)>=0; }

    /** What it costs to read a tap on one key as another. Without a position, use the distance between keys. */
    static float slip(char hit,char intended,Point p,TapProfile profile) {
        if (hit==intended) return 0;
        boolean space=hit==' ' || intended==' ', dot=hit=='.' || intended=='.';
        float limit, spare=1;
        if (space || dot) {
            char other=hit==' ' || hit=='.' && intended!=' ' ? intended : hit;
            boolean near=space && dot || (space ? spaceKey(other) : other=='m');
            if (!near) return FAR*2;
            limit=5;
            // A centered letter is strong evidence against Space. The bar is wide and easy to
            // brush, so where a stray Space landed says less about the letter it replaced.
            spare=hit==' ' ? 1 : 3;
        } else if (hit=='\'' || intended=='\'') return FAR;
        else {
            float d=Board.center(hit).distance2(Board.center(intended));
            limit=d<=1.01f ? 4.5f : d<=1.3f ? 5 : d<=2.3f ? 7.5f :
                    "aeiou".indexOf(hit)>=0 && "aeiou".indexOf(intended)>=0 ? VOWEL : FAR;
            if (d>2.3f) return limit;
        }
        return p==null ? limit : Math.max(-.5f,Math.min(limit+spare,profile.ratio(hit,intended,p)));
    }

    private final class Scan {
        final String keys;
        final int from, n;
        final float limit;
        final float[][] slips;
        final float[] extra;
        final Predicate<Match> accept;
        final float[][] cost;
        final byte[][] edits;
        final char[] word;

        Scan(String keys,Point[] points,int from,TapProfile profile,float limit,Predicate<Match> accept) {
            this.keys=keys;
            this.from=from;
            this.limit=limit;
            this.accept=accept;
            n=keys.length()-from;
            int depth=n+3;
            slips=new float[n][27];
            extra=new float[n];
            cost=new float[depth+1][n+1];
            edits=new byte[depth+1][n+1];
            word=new char[depth+1];
            for (int j=0;j<n;j++) {
                char hit=keys.charAt(from+j);
                Point p=points==null ? null : points[from+j];
                for (int c=0;c<26;c++) slips[j][c]=slip(hit,(char)('a'+c),p,profile);
                slips[j][26]=slip(hit,'\'',p,profile);
                boolean repeated=j>0 && hit==keys.charAt(from+j-1);
                extra[j]=hit==' ' ? EXTRA_SPACE : hit=='.' ? FAR : hit=='\'' ? 3 : repeated ? REPEATED :
                        beside(hit,j>0 ? keys.charAt(from+j-1) : ' ') || beside(hit,j+1<n ? keys.charAt(from+j+1) : ' ') ? EXTRA : EXTRA_FAR;
                // A thumb can brush the row above Space on its way to a deliberate Space.
                if ((j==n-1 || keys.charAt(from+j+1)==' ') && spaceKey(hit) && p!=null)
                    extra[j]=Math.min(extra[j],3+Math.max(0,slip(hit,' ',p,profile)));
            }
            for (int j=1;j<=n;j++) {
                cost[0][j]=cost[0][j-1]+extra[j-1];
                edits[0][j]=(byte)j;
            }
        }

        // A stray touch usually lands next to a key the thumb was already using.
        private static boolean beside(char a,char b) {
            return Character.isLetter(a) && Character.isLetter(b) && Board.center(a).distance2(Board.center(b))<=1.3f;
        }

        float read(int j,char c) { return slips[j][c=='\'' ? 26 : c-'a']; }

        void walk(int at,int d) {
            if (d>=cost.length) return;
            float[] row=cost[d], up=cost[d-1];
            byte[] count=edits[d], before=edits[d-1];
            for (;at!=0;at=sibling[at]) {
                char c=letter[at];
                word[d]=c;
                float miss=c=='\'' ? APOSTROPHE : d==1 ? MISSED_FIRST : c==word[d-1] ? MISSED_DOUBLE : MISSED;
                row[0]=up[0]+miss;
                count[0]=(byte)(before[0]+1);
                float least=row[0];
                for (int j=1;j<=n;j++) {
                    float s=read(j-1,c);
                    float best=up[j-1]+s;
                    int e=before[j-1]+(keys.charAt(from+j-1)==c ? 0 : 1);
                    float v=up[j]+miss;
                    if (v<best) { best=v; e=before[j]+1; }
                    v=row[j-1]+extra[j-1];
                    if (v<best) { best=v; e=count[j-1]+1; }
                    if (j>1 && d>1 && c!=word[d-1]) {
                        // Two keys can arrive in the wrong order and one of them can also be a slip.
                        float x=read(j-2,c), y=read(j-1,word[d-1]);
                        v=cost[d-2][j-2]+SWAPPED+Math.max(0,x)+Math.max(0,y);
                        boolean exact=keys.charAt(from+j-2)==c, other=keys.charAt(from+j-1)==word[d-1];
                        if ((exact || other) && v<best) {
                            best=v;
                            e=edits[d-2][j-2]+(exact && other ? 1 : 2);
                        }
                    }
                    row[j]=best;
                    count[j]=(byte)Math.min(9,e);
                    least=Math.min(least,best);
                }
                if (least>limit) continue;
                if (ends[at]) for (int j=1;j<=n;j++) if (row[j]<=limit) {
                    String w=null;
                    if (j==n || accept!=null) w=new String(word,1,d);
                    if (w==null) continue;
                    boolean slip=d==j && !keys.startsWith(w,from);
                    Match m=new Match(w,from+j,row[j],count[j],slip);
                    if (accept==null || accept.test(m)) found.add(m);
                }
                walk(child[at],d+1);
            }
        }
        final List<Match> found=new ArrayList<>();
    }

    /** Spellings of all remaining taps. */
    List<Match> whole(String keys,Point[] points,int from,TapProfile profile,float limit) {
        Scan s=new Scan(keys,points,from,profile,limit,null);
        s.walk(child[0],1);
        return s.found;
    }

    /** Spellings of any leading part of the taps that the filter accepts. */
    List<Match> heads(String keys,Point[] points,int from,TapProfile profile,float limit,Predicate<Match> accept) {
        Scan s=new Scan(keys,points,from,profile,limit,accept);
        s.walk(child[0],1);
        return s.found;
    }
}
