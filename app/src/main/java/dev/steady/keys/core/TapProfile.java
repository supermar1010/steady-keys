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
        // Fractional once old observations have been faded, so live typing can keep a running total.
        private final double[] n=new double[N];
        private final double[] x=new double[N], y=new double[N], xx=new double[N], yy=new double[N];

        /** Adds another builder's observations to this one. */
        public void merge(Builder other) {
            for (int i=0;i<N;i++) {
                n[i]+=other.n[i];
                x[i]+=other.x[i]; xx[i]+=other.xx[i];
                y[i]+=other.y[i]; yy[i]+=other.yy[i];
            }
        }

        /** Fades every observation, so a grip that changed is not outvoted by old taps forever. */
        public void fade(double factor) {
            for (int i=0;i<N;i++) {
                n[i]*=factor; x[i]*=factor; xx[i]*=factor; y[i]*=factor; yy[i]*=factor;
            }
        }

        public double taps() {
            double total=0;
            for (double v:n) total+=v;
            return total;
        }

        /**
         * Five sums a key, for private app storage. Nothing here says which words were typed, in what
         * order, or where any single touch landed.
         */
        public String save() {
            StringBuilder out=new StringBuilder("1");
            for (int i=0;i<N;i++) {
                if (n[i]<=0) continue;
                out.append(' ').append(i).append(':').append(fixed(n[i])).append(':').append(fixed(x[i]))
                        .append(':').append(fixed(xx[i])).append(':').append(fixed(y[i])).append(':').append(fixed(yy[i]));
            }
            return out.toString();
        }

        private static String fixed(double v) { return String.format(Locale.ROOT,"%.4f",v); }

        /** Reads {@link #save}. Anything unexpected gives an empty builder rather than an error. */
        public static Builder load(String saved) {
            Builder result=new Builder();
            if (saved==null || saved.isEmpty()) return result;
            String[] parts=saved.split(" ");
            if (!parts[0].equals("1")) return result;
            for (int i=1;i<parts.length;i++) {
                String[] f=parts[i].split(":");
                if (f.length!=6) continue;
                try {
                    int k=Integer.parseInt(f[0]);
                    if (k<0 || k>=N) continue;
                    double[] v=new double[5];
                    for (int j=0;j<5;j++) v[j]=Double.parseDouble(f[j+1]);
                    for (double d:v) if (!Double.isFinite(d) || d<0) throw new NumberFormatException();
                    result.n[k]=v[0]; result.x[k]=v[1]; result.xx[k]=v[2]; result.y[k]=v[3]; result.yy[k]=v[4];
                } catch (NumberFormatException ignored) { /* Drop a malformed key. */ }
            }
            return result;
        }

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
        double total=0;
        for (int i=0;i<N;i++) {
            double n=b.n[i];
            total+=n;
            char c=KEYS.charAt(i);
            Point prior=center(c);
            boolean space=c==' ';
            float w=(float)(n/(n+8));
            x[i]=space && n>=12 ? (float)(b.x[i]/n) : (float)((b.x[i]+8*prior.x())/(n+8));
            y[i]=(float)((b.y[i]+8*prior.y())/(n+8));
            sx[i]=space && n<12 ? 1.35f : spread(b.x[i],b.xx[i],n,w,space ? .40f : .26f);
            sy[i]=spread(b.y[i],b.yy[i],n,w,.20f);
        }
        count=(int)Math.round(total);
    }

    private static float spread(double sum,double squares,double n,float w,float prior) {
        double variance=n<2 ? 0 : Math.max(0,(squares-sum*sum/n)/(n-1));
        return (float)Math.max(prior*.8,Math.min(prior*1.6,Math.sqrt(w*variance+(1-w)*prior*prior)));
    }

    /**
     * Log likelihood of a touch on its literal key over another key. Near zero at a shared edge and
     * large deep inside the literal key. Wide tails keep any one touch from being decisive.
     */
    float ratio(char hit,char intended,Point p) {
        return (float)(Math.log(tailed(KEYS.indexOf(hit),p))-Math.log(tailed(KEYS.indexOf(intended),p)));
    }

    private double tailed(int i,Point p) {
        double dx=(p.x()-x[i])/sx[i], dy=(p.y()-y[i])/sy[i], r=dx*dx+dy*dy;
        double near=(.9*Math.exp(-.5*r)+.1/4*Math.exp(-.125*r))/sx[i];
        if (KEYS.charAt(i)==' ') {
            // Either thumb may use any part of Space, even after calibration.
            double edge=Math.max(0,Math.abs(p.x()-5.5)-1.8)/.35;
            r=edge*edge+dy*dy;
            near=.6*near+.4*(.9*Math.exp(-.5*r)+.1/4*Math.exp(-.125*r))/1.79;
        }
        return near/sy[i];
    }
}
