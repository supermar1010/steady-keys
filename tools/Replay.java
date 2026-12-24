package dev.steady.keys.core;

import java.io.*;
import java.util.*;
import dev.steady.keys.core.Board.Point;
import dev.steady.keys.core.Decoder.Choice;

/** Input is one prompt index and a list of normalized x,y,ms triples per line.
 * The target sentence is withheld from profile fitting. The decoder only sees left context and the stroke.
 */
public final class Replay {
    private static final String DIR = "app/src/main/assets/";

    private static String words(List<Choice> result) {
        StringJoiner names = new StringJoiner(",");
        for (Choice c : result) names.add(c.word());
        return names.length() == 0 ? "-" : names.toString();
    }

    private static String rank(List<Choice> list, String word) {
        for (int i = 0; i < list.size(); i++)
            if (list.get(i).word().equals(word)) return Integer.toString(i + 1);
        return "0";
    }

    public static void main(String[] args) throws IOException {
        Decoder d = new Decoder(new FileInputStream(DIR + "en_context.wmlm"),
                new FileInputStream(DIR + "english.txt"));
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        boolean generic = Arrays.asList(args).contains("--generic");
        Crossing game = new Crossing();
        for (String line; (line = in.readLine()) != null;) {
            String[] fields = line.split(" ");
            int index = Integer.parseInt(fields[0]);
            if (index < game.position() || index >= Crossing.PROMPTS.size())
                throw new IOException("Invalid prompt order");
            while (game.position() < index) game.advance(null);
            List<Crossing.Sample> samples = new ArrayList<>();
            for (int i = 1; i < fields.length; i++) {
                String[] coords = fields[i].split(",");
                samples.add(new Crossing.Sample(Float.parseFloat(coords[0]), Float.parseFloat(coords[1]), Long.parseLong(coords[2])));
            }
            if (!game.advance(new Crossing.Trace(1, 1, samples))) throw new IOException("Invalid trace");
        }
        Map<Integer, SwipeProfile> profiles = new HashMap<>();
        for (int index = 0; index < game.position(); index++) {
            if (game.at(index) == null) continue;
            Crossing.Prompt prompt = Crossing.PROMPTS.get(index);
            SwipeProfile profile = generic ? SwipeProfile.GENERIC :
                    profiles.computeIfAbsent(prompt.line(), k -> SwipeProfile.fit(game, k));
            d.setProfile(profile);
            GameGuess.Stroke stroke = GameGuess.filter(game.at(index));
            Swipe path = stroke.swipe();
            Point first = path.points().get(0);
            String gate = stroke.route();
            String context = prompt.before();
            List<Choice> geometry = d.rankCandidates(path, "", false);
            String prior = words(d.decode(path, "", true));
            List<Choice> fused = d.rankCandidates(path, context, true);
            String target = prompt.word();
            Point down = profile.predicted(target.charAt(0), 0);
            Point lift = profile.predicted(target.charAt(target.length()-1), 2);
            List<Crossing.Sample> raw = game.at(index).samples();
            Crossing.Sample last = raw.get(raw.size()-1);
            System.out.println(String.join("\t", prompt.word(), context, gate, words(Decoder.visible(geometry)),
                    prior, words(Decoder.visible(fused)), rank(geometry, target), rank(fused, target),
                    Integer.toString(profile.count), Double.toString(Math.sqrt(first.distance2(down))),
                    Double.toString(Math.hypot(last.x()-lift.x(), last.y()-lift.y()))));
        }
    }
}
