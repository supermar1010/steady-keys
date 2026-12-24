package dev.steady.keys.core;

import java.util.*;

/** Letters that taps and swipes can spell. The board only has a key for the base letter of the last five. */
public final class Spelling {
    private Spelling() {}
    private static final String EXTRA="äöüßé", BASE="aouse";
    static final int COUNT=27+EXTRA.length();
    /** The inside of a character class. */
    public static final String LETTERS="A-Za-zÄÖÜäöüßẞÉé", LOWER="a-zäöüßé";

    static int index(char c) { return c>='a' && c<='z' ? c-'a' : c=='\'' ? 26 : EXTRA.indexOf(c)<0 ? -1 : 27+EXTRA.indexOf(c); }
    static char letter(int index) { return index<26 ? (char)('a'+index) : index==26 ? '\'' : EXTRA.charAt(index-27); }
    static boolean extra(char c) { return c>'z' && EXTRA.indexOf(c)>=0; }
    static char base(char c) { return extra(c) ? BASE.charAt(EXTRA.indexOf(c)) : c; }
    /** The letter that two others stand for on a keyboard without it, or 0. */
    static char digraph(char a, char b) {
        return a=='s' && b=='s' ? 'ß' : b!='e' ? 0 : a=='a' ? 'ä' : a=='o' ? 'ö' : a=='u' ? 'ü' : 0;
    }

    /** One of the alternates that spell words. Digits and other symbols end a word. */
    public static boolean alternate(String key) { return key.length()==1 && extra(Character.toLowerCase(key.charAt(0))); }

    /** The keys that a swipe has to visit. */
    static String path(String word) {
        String s=word.toLowerCase(Locale.ROOT);
        boolean plain=true;
        for (int i=0;i<s.length() && plain;i++) plain=s.charAt(i)>='a' && s.charAt(i)<='z';
        if (plain) return s;
        StringBuilder result=new StringBuilder();
        for (char c:s.toCharArray()) if (c!='\'') result.append(base(c));
        return result.toString();
    }

    private static String expand(String s,boolean pairs) {
        StringBuilder result=new StringBuilder();
        for (char c:s.toLowerCase(Locale.ROOT).toCharArray()) {
            result.append(base(c));
            if (c=='ß') result.append('s');
            else if (pairs && extra(c) && c!='é') result.append('e');
        }
        return result.toString();
    }

    /** Whether a word only adds capitals, umlauts or ß to what was typed. Letters the typist chose stay. */
    static boolean restores(String typed,String word) {
        String a=typed.toLowerCase(Locale.ROOT), b=word.toLowerCase(Locale.ROOT);
        for (int i=0;i<a.length();i++) if (extra(a.charAt(i)) && b.indexOf(a.charAt(i))<0) return false;
        return a.equals(b) || path(a).equals(path(b)) || expand(a,false).equals(expand(b,false)) || a.equals(expand(b,true));
    }

    private static final Set<String> DRAWN_OUT=Set.of("oh","ok","yeah","yes","yep","hey","hi","no","ja","ah","aw","hm","uh","ne","na","jo","yo","so",
            "nein","omg","lol","wow","boah","ey","please","bitte","okay","haha","hallo","hello","bro","ups","mhm","ugh","ach","nice");
    /** "ohh", "yesss" and "sooo" without the extra letters. Expects lowercase. */
    static String relaxed(String s) {
        int n=s.length(), from=n-1;
        if (n<3) return s;
        while (from>0 && s.charAt(from-1)==s.charAt(from)) from--;
        String shorter=s.substring(0,from+1);
        if (n-from>=2 && DRAWN_OUT.contains(shorter)) return shorter;
        StringBuilder result=null;
        for (int i=0;i<n;i++) {
            boolean third=i>1 && s.charAt(i)==s.charAt(i-1) && s.charAt(i)==s.charAt(i-2) && Character.isLetter(s.charAt(i));
            if (third && result==null) result=new StringBuilder(s.substring(0,i-1));
            else if (result!=null && s.charAt(i)!=s.charAt(i-1)) result.append(s.charAt(i));
        }
        return result==null ? s : result.toString();
    }

    /** Whether the extra letters are on purpose, so that {@code word} would only take them away. */
    static boolean drawnOut(String typed,String word) {
        String s=relaxed(typed);
        return !s.equals(typed) && (DRAWN_OUT.contains(s) || s.equalsIgnoreCase(word));
    }

    static String capitalize(String word) {
        return word.isEmpty() ? word : Character.toUpperCase(word.charAt(0))+word.substring(1);
    }
}
