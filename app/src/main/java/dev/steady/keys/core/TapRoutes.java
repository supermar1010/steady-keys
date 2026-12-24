package dev.steady.keys.core;

import java.util.*;
import dev.steady.keys.core.Crossing.Prompt;

/** Each label spans a whole sentence, including punctuation and spaces. */
public final class TapRoutes {
    private TapRoutes() {}

    public static List<Prompt> prompts(List<String> lines) {
        List<Prompt> result=new ArrayList<>();
        for (int i=0;i<lines.size();i++)
            result.add(new Prompt(i,0,lines.get(i).length(),lines.get(i)));
        return List.copyOf(result);
    }

    // Align insertions and deletions so a single missed space only costs one edit.
    public static int distance(String target, String typed) {
        int[] a=target.toLowerCase(Locale.ROOT).codePoints().toArray();
        int[] b=typed.toLowerCase(Locale.ROOT).codePoints().toArray();
        int[] cost=new int[b.length+1];
        for (int j=0;j<=b.length;j++) cost[j]=j;
        for (int i=1;i<=a.length;i++) {
            int previous=cost[0];
            cost[0]=i;
            for (int j=1;j<=b.length;j++) {
                int old=cost[j];
                cost[j]=Math.min(previous+(a[i-1]==b[j-1] ? 0 : 1),1+Math.min(old,cost[j-1]));
                previous=old;
            }
        }
        return cost[b.length];
    }

    public static String accuracy(int edits, int length) {
        if (edits==0 && length>0) return "100%";
        return String.format(Locale.ROOT,"%.1f%%",length==0 ? 0 : Math.max(0,100.0*(length-edits)/length));
    }
}
