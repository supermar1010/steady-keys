package dev.steady.keys.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import dev.steady.keys.core.Board.Point;

/** Synthetic swipes over whole sentences, scored with the intended words before them. Arguments: corpus files, --all. */
public class SimulateSwipes {
    private static Point mix(Point a,Point b,float f) { return new Point(a.x()+f*(b.x()-a.x()),a.y()+f*(b.y()-a.y())); }

    // Miss the key centers, round the corners and vary the sampling.
    static List<Point> swipe(String letters,double noise,Random r) {
        List<Point> p=new ArrayList<>();
        for (char c:letters.toCharArray()) {
            Point k=Board.center(c);
            if (!p.isEmpty() && c==letters.charAt(p.size()-1)) k=p.get(p.size()-1);
            p.add(new Point(k.x()+(float)(noise*1.15*r.nextGaussian()),k.y()+(float)(noise*r.nextGaussian())));
        }
        List<Point> result=new ArrayList<>(List.of(p.get(0)));
        for (int i=1;i<p.size();i++) {
            Point a=p.get(i-1), b=p.get(i);
            float margin=Math.min(.30f,.32f/(float)Math.sqrt(Math.max(.01,a.distance2(b))));
            Point from=i==1 ? a : mix(a,b,margin), to=i==p.size()-1 ? b : mix(b,a,margin);
            int steps=4+r.nextInt(8);
            for (int s=0;s<=steps;s++) result.add(mix(from,to,(float)s/steps));
        }
        return result;
    }

    static String letters(String word) {
        return word.toLowerCase(Locale.ROOT).replace('ä','a').replace('ö','o').replace('ü','u').replace('ß','s').replaceAll("[^a-z]","");
    }

    public static void main(String[] args) throws Exception {
        Decoder d=CompareTaps.decoder();
        boolean show=List.of(args).contains("--all");
        System.out.printf("%-28s %6s %6s %9s %9s %9s %8s%n","corpus","noise","words","first","any case","top 3","ms");
        for (String file:args) {
            if (file.startsWith("--")) continue;
            for (double noise:new double[]{.15,.25}) {
                Random r=new Random(23);
                int words=0, first=0, folded=0, three=0;
                long spent=0;
                for (String line:Files.readAllLines(Path.of(file))) {
                    String left="";
                    for (String token:line.split(" ")) {
                        String word=token.replaceAll("[.,!?]+$","");
                        if (letters(word).chars().distinct().count()>1) {
                            var path=swipe(letters(word),noise,r);
                            long t=System.nanoTime();
                            var found=d.decode(path,left,true);
                            spent+=System.nanoTime()-t;
                            words++;
                            // The keyboard capitalizes the first word of a sentence and "I" by itself.
                            boolean start=left.isEmpty() || left.matches(".*[.!?] $");
                            String best=found.isEmpty() ? "" : found.get(0).word();
                            boolean pronoun=word.startsWith("I'");
                            if (start || pronoun ? best.equalsIgnoreCase(word) : best.equals(word)) first++;
                            else if (show && noise<.2) System.out.println("  "+left+"["+word+"] "+found.stream().map(Decoder.Choice::word).toList());
                            if (best.equalsIgnoreCase(word)) folded++;
                            if (found.stream().anyMatch(c->c.word().equalsIgnoreCase(word))) three++;
                        }
                        left+=token+" ";
                    }
                }
                System.out.printf("%-28s %6.2f %6d %8.1f%% %8.1f%% %8.1f%% %8.2f%n",Path.of(file).getFileName(),noise,words,
                        100.0*first/words,100.0*folded/words,100.0*three/words,spent/1e6/words);
            }
        }
    }
}
