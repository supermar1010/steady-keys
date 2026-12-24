package dev.steady.keys.core;

import java.io.*;
import java.util.*;
import dev.steady.keys.core.Crossing.*;
import dev.steady.keys.core.Decoder.Ranking;
import dev.steady.keys.core.SwipeProfile.Observation;

/** Chronological, single-word replay with the same calibration cutoff as the phone. */
public final class Compare {
    private record Prior(long round, Observation point) {}
    private static final List<Prior> history = new ArrayList<>();

    private static SwipeProfile profile(long round) {
        List<Observation> observations = new ArrayList<>();
        for (int i=history.size()-1; i>=0 && observations.size()<2048; i--) {
            Prior prior = history.get(i);
            if (prior.round < round) observations.add(prior.point);
        }
        return SwipeProfile.fit(observations);
    }

    private static String predict(Decoder d, Swipe swipe, String before, Ranking ranking) {
        StringJoiner result = new StringJoiner(",");
        for (Decoder.Choice choice : Decoder.visible(d.rankCandidates(swipe, before, true, ranking)))
            result.add(choice.word());
        return result.toString();
    }

    public static void main(String[] args) throws IOException {
        String assets = "app/src/main/assets/";
        Decoder d = new Decoder(new FileInputStream(assets + "en_context.wmlm"),
                new FileInputStream(assets + "english.txt"));
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        long lastRound = -1;
        SwipeProfile fitted = SwipeProfile.GENERIC;
        for (String line; (line=in.readLine())!=null;) {
            String[] f = line.split("\t",-1);
            long round = Long.parseLong(f[0]);
            int trained = Integer.parseInt(f[1]);
            if (lastRound != round) {
                fitted = profile(round);
                lastRound = round;
            }
            List<Sample> samples = new ArrayList<>();
            for (String triple : f[4].split(" ")) {
                String[] p = triple.split(",");
                samples.add(new Sample(Float.parseFloat(p[0]), Float.parseFloat(p[1]), Long.parseLong(p[2])));
            }
            Trace trace = new Trace(1,1,samples);
            if (trained >= 0) {
                SwipeProfile active = trained == 0 ? SwipeProfile.GENERIC : fitted;
                d.setProfile(active);
                GameGuess.Stroke input = GameGuess.filter(trace);
                if (input.route().equals("swipe")) {
                    Swipe timed = input.swipe(), plain = new Swipe(timed.points(),List.of());
                    System.out.println(String.join("\t", Integer.toString(active.count),
                            predict(d,plain,f[3],Ranking.BASE), predict(d,timed,f[3],Ranking.BASE),
                            predict(d,plain,f[3],Ranking.ADAPTIVE), predict(d,timed,f[3],Ranking.ADAPTIVE),
                            predict(d,timed,f[3],Ranking.CONTRAST)));
                } else {
                    String word = String.join(",",GameGuess.recognize(d,trace,f[3]).words());
                    System.out.println(String.join("\t",Integer.toString(active.count),word,word,word,word,word));
                }
            }
            // Targets become available for fitting only after the prediction.
            if (trace.excursion() >= .68f) history.add(new Prior(round,Observation.from(f[2],trace)));
        }
    }
}
