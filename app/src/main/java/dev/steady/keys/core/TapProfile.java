package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import java.util.*;

/** Touch-down distributions in fixed Board coordinates. Only game labels enter Builder. */
public final class TapProfile {
    private static final String KEYS="abcdefghijklmnopqrstuvwxyz .";
    private static final int N=KEYS.length();
    public static final TapProfile GENERIC=new Builder().build();
    public final int count;
    private final float[] x=new float[N], y=new float[N], sx=new float[N], sy=new float[N];

    public static final class Builder {
        private final int[] n=new int[N];
        private final double[] x=new double[N], y=new double[N], xx=new double[N], yy=new double[N];

        // Only use a pairing shared by every minimum-edit alignment. This excludes
        // dropped words, ambiguous repeats and insertions without shifting later labels.
        public void add(String target,String keys,List<Point> positions) {
            if (keys.length()!=positions.size() || keys.length()>160 || target.length()>120) return;
            String a=target.toLowerCase(Locale.ROOT), b=keys.toLowerCase(Locale.ROOT);
            int m=a.length(), k=b.length();
            if (k!=keys.length()) return;
            int[][] f=costs(a,b);
            if (f[m][k]>Math.max(2,m/3)) return;
            int[][] r=costs(new StringBuilder(a).reverse().toString(),new StringBuilder(b).reverse().toString());
            outer: for (int i=0;i<m;i++) {
                char c=a.charAt(i);
                int index=KEYS.indexOf(c);
                if (index<0) continue;
                int pos=-1;
                for (int j=0;j<=k;j++) {
                    if (f[i][j]+1+r[m-i-1][k-j]==f[m][k]) continue outer;
                    if (j<k && f[i][j]+(c==b.charAt(j) ? 0 : 1)+r[m-i-1][k-j-1]==f[m][k]) {
                        if (pos>=0) continue outer;
                        pos=j;
                    }
                }
                if (pos<0) continue;
                Point p=positions.get(pos);
                if (p==null || !Float.isFinite(p.x()) || !Float.isFinite(p.y())) continue;
                Board.Key hit=Board.LETTERS.hit(p.x(),p.y());
                if (hit==null || !hit.value().equals(b.substring(pos,pos+1))) continue;
                if (c==' ') {
                    if (p.x()<3.1f || p.x()>8.1f || p.y()<2.55f) continue;
                } else if (center(c).distance2(p)>1.1f) continue;
                n[index]++;
                x[index]+=p.x(); xx[index]+=p.x()*p.x();
                y[index]+=p.y(); yy[index]+=p.y()*p.y();
            }
        }

        private static int[][] costs(String a,String b) {
            int[][] d=new int[a.length()+1][b.length()+1];
            for (int i=0;i<=a.length();i++) d[i][0]=i;
            for (int j=0;j<=b.length();j++) d[0][j]=j;
            for (int i=1;i<=a.length();i++) for (int j=1;j<=b.length();j++)
                d[i][j]=Math.min(1+Math.min(d[i][j-1],d[i-1][j]),d[i-1][j-1]+(a.charAt(i-1)==b.charAt(j-1) ? 0 : 1));
            return d;
        }
        public TapProfile build() { return new TapProfile(this); }
    }

    private static Point center(char c) {
        return c==' ' ? new Point(5.5f,3.5f) : c=='.' ? new Point(8,3.5f) : Board.center(c);
    }

    // Shrink sparse keys toward their physical center. Keep a spread floor so
    // a few precise examples cannot make other touches impossibly unlikely.
    private TapProfile(Builder b) {
        int total=0;
        for (int i=0;i<N;i++) {
            int n=b.n[i];
            total+=n;
            char c=KEYS.charAt(i);
            Point prior=center(c);
            boolean space=c==' ';
            float w=n/(n+8f);
            x[i]=space && n>=12 ? (float)(b.x[i]/n) : (float)((b.x[i]+8*prior.x())/(n+8));
            y[i]=(float)((b.y[i]+8*prior.y())/(n+8));
            sx[i]=space && n<12 ? 1.35f : spread(b.x[i],b.xx[i],n,w,space ? .40f : .26f);
            sy[i]=spread(b.y[i],b.yy[i],n,w,.20f);
        }
        count=total;
    }

    private static float spread(double sum,double squares,int n,float w,float prior) {
        double variance=n<2 ? 0 : Math.max(0,(squares-sum*sum/n)/(n-1));
        return (float)Math.max(prior*.8,Math.min(prior*1.6,Math.sqrt(w*variance+(1-w)*prior*prior)));
    }

    private double density(int i,Point p) {
        float dx=(p.x()-x[i])/sx[i], dy=(p.y()-y[i])/sy[i];
        double horizontal=Math.exp(-.5*dx*dx)/sx[i];
        if (KEYS.charAt(i)==' ') {
            // Either thumb may use any part of Space, even after calibration.
            double edge=Math.max(0,Math.abs(p.x()-5.5)-2)/.3;
            horizontal=.80*horizontal+.20*.62*Math.exp(-.5*edge*edge);
        }
        return horizontal*Math.exp(-.5*dy*dy)/sy[i]+.0001;
    }

    /** Positive near a plausible missed key, negative deep inside the literal key. */
    public float support(char hit,char intended,Point p) {
        int a=KEYS.indexOf(hit), b=KEYS.indexOf(intended);
        if (p==null || a<0 || b<0 || a==b) return 0;
        double logRatio=Math.log(density(b,p)/density(a,p));
        return (float)Math.tanh((logRatio+2)/3);
    }

    // Only compare aligned substitutions. Insertions, transpositions and
    // completions retain their language and spelling scores.
    float bonus(String typed,String candidate,Point[] points) {
        if (points==null || typed.length()!=points.length || candidate.length()!=typed.length()) return 0;
        float result=0;
        for (int i=0;i<points.length;i++) {
            char a=typed.charAt(i), b=candidate.charAt(i);
            if (a==b) continue;
            if (i+1<typed.length() && typed.charAt(i+1)==b && candidate.charAt(i+1)==a) {
                i++;
                continue;
            }
            float support=support(a,b,points[i]);
            float weight=a==' ' || b==' ' ? .42f : .29f;
            result+=support>0 ? weight*support : .12f*support;
        }
        return Math.max(-.22f,Math.min(.62f,result));
    }
}
