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
    record Match(int entry, String word, int end, float cost, int edits) {}
    interface Completion { void accept(int entry, int length, float cost); }

    static final float MISSED=5.5f, MISSED_FIRST=7, MISSED_DOUBLE=4, MISSED_SPACE=4.8f, APOSTROPHE=1,
            EXTRA=5.5f, EXTRA_FAR=8, REPEATED=4, EXTRA_SPACE=5.5f, SWAPPED=4, FAR=9, VOWEL=6.5f,
            UMLAUT=.7f, DIGRAPH=1.2f;
    private static final String SPACE_NEIGHBORS="cvbnm";

    // First child / next sibling keeps a large word list in a few flat arrays.
    private int[] child=new int[1<<18], sibling=new int[1<<18];
    private char[] letter=new char[1<<18];
    private int[] ends=new int[1<<18]; // One more than the caller's number for the word.
    private int size=1;

    void add(String word,int entry) {
        int at=node(word,true); // May replace the arrays.
        ends[at]=entry+1;
    }
    void trim() { resize(size); }
    /** The number passed to {@link #add}, or -1. */
    int find(String word) {
        int at=node(word,false);
        return at>0 ? ends[at]-1 : -1;
    }

    private void resize(int n) {
        child=Arrays.copyOf(child,n);
        sibling=Arrays.copyOf(sibling,n);
        letter=Arrays.copyOf(letter,n);
        ends=Arrays.copyOf(ends,n);
    }

    private int node(String word,boolean create) {
        int at=0;
        for (int i=0;i<word.length();i++) {
            char c=word.charAt(i);
            int next=child[at];
            while (next!=0 && letter[next]!=c) next=sibling[next];
            if (next==0) {
                if (!create) return -1;
                if (size==child.length) resize(size*3/2);
                next=size++;
                letter[next]=c;
                sibling[next]=child[at];
                child[at]=next;
            }
            at=next;
        }
        return at;
    }

    /** Longer words that start with these keys, with or without their umlauts. */
    void completions(String prefix,Completion receive) { prefix(0,prefix,0,0,0,receive); }
    private void prefix(int at,String keys,int i,int depth,float cost,Completion receive) {
        if (i==keys.length()) { complete(child[at],depth+1,cost,receive); return; }
        char typed=keys.charAt(i), pair=i+1<keys.length() ? Spelling.digraph(typed,keys.charAt(i+1)) : 0;
        for (int next=child[at];next!=0;next=sibling[next]) {
            char c=letter[next];
            if (c==typed) prefix(next,keys,i+1,depth+1,cost,receive);
            else if (Spelling.extra(c)) {
                if (Spelling.base(c)==typed) prefix(next,keys,i+1,depth+1,cost+UMLAUT,receive);
                if (c==pair) prefix(next,keys,i+2,depth+1,cost+DIGRAPH,receive);
            }
        }
    }
    private void complete(int at,int depth,float cost,Completion receive) {
        for (;at!=0;at=sibling[at]) {
            if (ends[at]>0) receive.accept(ends[at]-1,depth,cost);
            complete(child[at],depth+1,cost,receive);
        }
    }

    static boolean spaceKey(char c) { return SPACE_NEIGHBORS.indexOf(c)>=0; }

    /** What it costs to read a tap on one key as another. Without a position, use the distance between keys. */
    static float slip(char hit,char intended,Point p,TapProfile profile) {
        if (hit==intended) return 0;
        // Someone held a key for this letter. A tap on the base letter can still mean the umlaut.
        if (Spelling.extra(hit)) return FAR*2;
        if (Spelling.extra(intended)) return UMLAUT+slip(hit,Spelling.base(intended),p,profile);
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
        final char[] word, pairs;

        Scan(String keys,Point[] points,int from,TapProfile profile,float limit,Predicate<Match> accept) {
            this.keys=keys;
            this.from=from;
            this.limit=limit;
            this.accept=accept;
            n=keys.length()-from;
            int depth=n+3;
            slips=new float[n][Spelling.COUNT];
            pairs=new char[n];
            extra=new float[n];
            cost=new float[depth+1][n+1];
            edits=new byte[depth+1][n+1];
            word=new char[depth+1];
            for (int j=0;j<n;j++) {
                char hit=keys.charAt(from+j);
                Point p=points==null ? null : points[from+j];
                for (int c=0;c<Spelling.COUNT;c++) slips[j][c]=slip(hit,Spelling.letter(c),p,profile);
                if (j>0) pairs[j]=Spelling.digraph(keys.charAt(from+j-1),hit);
                boolean repeated=j>0 && hit==keys.charAt(from+j-1);
                extra[j]=hit==' ' ? EXTRA_SPACE : hit=='.' ? FAR : Spelling.extra(hit) ? FAR*2 : hit=='\'' ? 3 : repeated ? REPEATED :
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

        float read(int j,char c) { return slips[j][Spelling.index(c)]; }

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
                    char hit=keys.charAt(from+j-1);
                    int e=before[j-1]+(hit==c || Spelling.extra(c) && Spelling.base(c)==hit ? 0 : 1);
                    float v=up[j]+miss;
                    if (v<best) { best=v; e=before[j]+1; }
                    v=row[j-1]+extra[j-1];
                    if (v<best) { best=v; e=count[j-1]+1; }
                    if (j>1 && pairs[j-1]==c && (v=up[j-2]+DIGRAPH)<best) { best=v; e=before[j-2]; }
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
                if (ends[at]>0) for (int j=accept==null ? n : 1;j<=n;j++) if (row[j]<=limit) {
                    Match m=new Match(ends[at]-1,new String(word,1,d),from+j,row[j],count[j]);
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
