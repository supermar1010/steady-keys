package dev.steady.keys.core;

import dev.steady.keys.core.Board.Point;
import java.io.*;
import java.util.*;

/** German and English in one keyboard. Every case runs without telling it the language. */
public final class BilingualTest {
    private static Decoder d;
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private static Point[] centers(String keys) {
        Point[] p = new Point[keys.length()];
        for (int i = 0; i < p.length; i++) if (Spelling.index(keys.charAt(i)) >= 0 && keys.charAt(i) != '\'')
            p[i] = Board.center(keys.charAt(i));
        return p;
    }

    /** What Space makes of these taps, at a strength from 1 to 3. */
    private static String fix(String left, String keys, int level) {
        var at = new EditorContext(left + keys, 0, left.length() + keys.length(), left.length() + keys.length());
        String result = d.rankTaps(keys, left, centers(keys.toLowerCase(Locale.ROOT)), true).correction(level);
        return result == null ? keys : at.word().matchCase(result);
    }
    private static void fixes(String left, String keys, String result) {
        String got = fix(left, keys, 2);
        check(got.equals(result), left + "[" + keys + "] became " + got + ", not " + result);
    }
    private static void keeps(String left, String... words) {
        for (String w : words) for (int level = 1; level <= 3; level++) {
            String got = fix(left, w, level);
            check(got.equals(w), left + "[" + w + "] became " + got + " at " + level);
        }
    }

    private static String swipe(String left, String word) {
        Random r = new Random(11);
        List<Point> path = new ArrayList<>();
        String letters = Spelling.path(word);
        for (int i = 0; i < letters.length(); i++) {
            Point k = Board.center(letters.charAt(i));
            k = new Point(k.x() + .12f * (float)r.nextGaussian(), k.y() + .1f * (float)r.nextGaussian());
            if (i == 0) path.add(k);
            else {
                Point a = path.get(path.size() - 1);
                for (int s = 1; s <= 8; s++) path.add(new Point(a.x() + s * (k.x() - a.x()) / 8, a.y() + s * (k.y() - a.y()) / 8));
            }
        }
        var found = d.decode(path, left, true);
        return found.isEmpty() ? "nothing" : found.get(0).word();
    }
    private static void swipes(String... sentences) {
        for (String s : sentences) {
            String left = "";
            for (String word : s.split(" ")) {
                // One key or two neighbors are too short for a swipe.
                if (word.length() == 1 || word.length() == 2 && Board.center(Character.toLowerCase(word.charAt(0))).distance2(Board.center(word.charAt(1))) < 1.5f) {
                    left += word + " ";
                    continue;
                }
                String got = swipe(left, word);
                check(left.isEmpty() ? got.equalsIgnoreCase(word) : got.equals(word), left + "<" + word + "> swiped as " + got);
                left += word + " ";
            }
        }
    }

    private static void language() {
        for (String s : List.of("Ich habe gestern ", "Kommst du ", "Wir sind im ", "Das war "))
            check(d.germanShare(s) > .8f, "German: " + s + d.germanShare(s));
        for (String s : List.of("I have been ", "Are you ", "We're at the ", "They said "))
            check(d.germanShare(s) < .2f, "English: " + s + d.germanShare(s));
        check(d.germanShare("") == .5f && d.germanShare("12 … ") == .5f, "neutral start");
        // One borrowed word doesn't change the language, a new sentence soon does.
        check(d.germanShare("Ich habe das Meeting ") > .7f, "loan");
        check(d.germanShare("Let's go to the Biergarten ") < .3f, "borrowed noun");
        check(d.germanShare("Ich bin gleich da. See you ") < .3f, "switch to English");
        check(d.germanShare("I'll be there. Bis gleich ") > .7f, "switch to German");
    }

    private static void umlauts() {
        fixes("das ist ", "fur", "für");
        fixes("", "fur", "für");
        fixes("ich gehe ", "uber", "über");
        fixes("die ", "strasse", "Straße");
        fixes("wir ", "mussen", "müssen");
        fixes("ich ", "heisse", "heiße");
        fixes("das Wetter ist sehr ", "schon", "schön");
        fixes("das ist ", "fuer", "für");
        fixes("ein ", "maedchen", "Mädchen");
        fixes("", "Uber", "Über");
        // The same keys are also words.
        keeps("ich habe das ", "schon");
        keeps("er ", "konnte", "musste");
        keeps("das ", "wurde");
        check(d.rankTaps("schon", "das ist ", centers("schon")).choices().contains("schön"), "offered");
        // Someone held a key for these.
        keeps("das ist ", "schön", "für", "groß");
        keeps("", "über", "Über", "ähnlich");
        keeps("ich ", "würde", "müsste", "heiße");
        for (var c : d.rankTaps("schöm", "das ist ", centers("schöm")).choices())
            check(c.indexOf('ö') >= 0, "kept umlaut in " + c);
        fixes("das ist ", "schöm", "schön");
    }

    private static void nouns() {
        fixes("das ", "haus", "Haus");
        fixes("mein ", "handy", "Handy");
        fixes("ich habe keine ", "zeit", "Zeit");
        fixes("wir fahren nach ", "berlin", "Berlin");
        fixes("ich habe eine ", "frage", "Frage");
        fixes("ich habe das ", "meeting", "Meeting");
        keeps("wir wollen ", "essen");
        keeps("ich ", "arbeite", "glaube");
        keeps("i like the ", "house", "garden", "hand", "wind", "film");
        keeps("the ", "hand", "name", "problem", "band", "house");
        keeps("she has a ", "plan", "problem", "name");
        // Shift always wins.
        keeps("wir wollen ", "Essen");
        keeps("i like the ", "House");
    }

    private static void friends() {
        keeps("i don't want to ", "die");
        keeps("before the ", "war");
        keeps("she is ", "also", "not", "so", "bad");
        keeps("he wore a ", "hat");
        keeps("that ", "was", "will");
        keeps("a birthday ", "gift");
        keeps("this tool is ", "handy");
        keeps("we live ", "in");
        keeps("wo ist ", "die");
        keeps("das ", "war", "will", "hat");
        keeps("ich komme ", "also", "so", "in");
        keeps("", "die", "war", "also", "not", "hat", "was", "will", "so", "in", "man", "am", "an", "wer");
        // A word from the other language is no typo.
        keeps("Das war ", "nice", "awesome");
        keeps("Ich finde das ", "cute", "weird");
        keeps("i say ", "tschüss", "danke", "genau");
        keeps("we had some ", "schnitzel");
        keeps("the ", "uber");
        keeps("that is ", "sus");
        // Repairs of English words that are fine in German.
        keeps("wo ", "were");
        keeps("wir ", "were");
        keeps("ich ", "ill");
        check("we're".equals(d.rankTaps("were leaving", "i think ", centers("were leaving")).choices().get(0).split(" ")[0]), "English repair");
    }

    /** A whole message, with the following word free to settle the one before. */
    private static void message(String typed, String result) {
        String got = CompareTaps.replay(d, typed + " ", 2, centers(typed + " ")).strip();
        check(got.equals(result), "[" + typed + "] became [" + got + "]");
    }

    private static void messages() {
        // "im" is a word in one language and a missing apostrophe in the other.
        fixes("i think ", "im", "I'm");
        message("im tired", "I'm tired");
        message("im back", "I'm back");
        message("yeahh im coming", "yeahh I'm coming");
        message("das ist gut. im tired", "das ist gut. I'm tired");
        for (String s : List.of("ich bin im Park", "im Moment nicht", "im Prinzip ja", "treffen wir uns im Park", "ok im Sommer dann"))
            message(s, s);
        message("thanks a lot. im Moment nicht", "thanks a lot. im Moment nicht");
        check(d.rankTaps("im", "", centers("im")).choices().contains("i'm"), "offered while undecided");
        fixes("i ", "didnt", "didn't");
        fixes("", "isnt", "isn't");
        fixes("i ", "wasnt", "wasn't");
        keeps("i ", "didn't", "wasn't");
        // Short slips.
        fixes("", "sk", "so");
        fixes("that is ", "sk", "so");
        fixes("i want ", "ti", "to");
        message("ohh nd that that", "ohh and that that");
        message("nd was machst du", "und was machst du");
        message("du nd ich", "du und ich");
        message("das its gut", "das ist gut");
        message("dad ist gut", "das ist gut");
        // Drawn-out words are on purpose, and say as much as the plain ones.
        keeps("", "ohh", "yeahh", "okk", "sooo", "jaa", "heyy");
        check(d.germanShare("yeahh ") == d.germanShare("yeah ") && d.germanShare("okk ") == .5f, "drawn out");
        // Neither slips nor words of a settled language.
        keeps("my ", "cv", "pc", "gpu");
        keeps("meet ", "mo");
        keeps("das ist echt ", "nice", "cute");
        for (String s : List.of("she was ill last week", "the dog lost its ball", "jo and bo are in la", "der LKW ist da"))
            message(s, s);
    }

    private static void typos() {
        fixes("ich komme ", "mrogen", "morgen");
        fixes("ich habe es ", "vergesen", "vergessen");
        fixes("das ist ", "nihct", "nicht");
        fixes("wir sehen uns ", "spaeter", "später");
        fixes("i will be there ", "tomorow", "tomorrow");
        fixes("ich habe ", "gesterm", "gestern");
        // No list has every compound.
        keeps("wir brauchen ", "Haustürschlüssel", "Kaffeemaschinenreiniger", "Fahrradschlossschlüssel");
        keeps("der ", "Wohnungsbesichtigungstermin");
        keeps("ich habe ", "herumgesessen", "durchgeblättert");
    }

    private static void completes(String left, String keys, String... without) {
        List<String> words = d.rankTaps(keys, left, centers(keys)).choices();
        check(words.size() == 3 && Collections.disjoint(words, List.of(without)), left + "[" + keys + "] offers " + words);
    }
    private static void predictions() {
        List<String> de = List.of(d.nextWords("Vielen ")), en = List.of(d.nextWords("Thank "));
        check(de.contains("Dank"), "Vielen " + de);
        check(en.contains("you"), "Thank " + en);
        for (String w : d.nextWords("Wir haben kein ")) check(Character.isLetter(w.charAt(0)), w);
        check(Arrays.stream(d.nextWords("Ich habe keine ")).anyMatch(w -> List.of("Ahnung", "Zeit", "Lust", "Angst").contains(w)), "nouns");
        // One letter fits everyday words of the other language, which a settled sentence rarely needs.
        completes("They were going to the ", "w", "wir", "wo");
        completes("I think that ", "d", "der", "die", "du");
        completes("Wir gehen heute in die ", "w", "we", "what", "with");
        completes("Ich habe das ", "d", "do", "did");
        List<String> open = d.rankTaps("w", "", centers("w")).choices();
        check(open.contains("we") && open.contains("wir"), "either language at first " + open);
    }

    private static void personal() {
        d.setPersonalWords(Set.of("Döneria", "moinsen"));
        keeps("wir gehen in die ", "Döneria");
        check(swipe("wir gehen in die ", "Döneria").equals("Döneria"), "saved capital and umlaut");
        check(swipe("", "moinsen").equals("moinsen"), "saved word");
        d.setPersonalWords(Set.of());
        check(Decoder.validWord("Straßenbahn") && Decoder.validWord("don't") && !Decoder.validWord("naïve") && !Decoder.validWord("a1b"), "letters");
    }

    private static void revisit() {
        List<Point> path = new ArrayList<>();
        for (char c : "schon".toCharArray()) path.add(Board.center(c));
        var stroke = new Swipe(path, List.of());
        check(d.revisit(stroke, "Das ist wirklich ", " geworden", () -> false).size() > 1, "both spellings");
        check(d.revisit(stroke, "Ich habe das ", " gemacht", () -> false).get(0).word().equals("schon"), "schon gemacht");
        check(d.revisit(stroke, "Das Wetter ist sehr ", " heute", () -> false).get(0).word().equals("schön"), "sehr schön");
    }

    public static void main(String[] args) throws Exception {
        d = new Decoder(name -> new FileInputStream("app/src/main/assets/" + name));
        language();
        umlauts();
        nouns();
        friends();
        messages();
        typos();
        predictions();
        personal();
        revisit();
        swipes("Ich gehe heute Abend mit meiner Schwester ins Kino", "Kannst du mir bitte die Adresse schicken",
                "We are going to the beach with some friends tomorrow", "Das Wetter ist heute sehr schön",
                "Ich habe das Meeting auf morgen verschoben", "Wir müssen noch die Küche putzen",
                "I left my keys in the kitchen", "Die Straße ist gesperrt");
        System.out.println("Passed language, umlaut, noun, false friend, typo, compound, prediction, personal and swipe checks");
    }
}
