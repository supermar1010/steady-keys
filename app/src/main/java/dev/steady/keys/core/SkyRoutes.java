package dev.steady.keys.core;

import java.util.*;

/** Offline sentence deck. Each row combines two sets of independently compatible words. */
public final class SkyRoutes {
    private SkyRoutes() {}
    private static final List<String> INTRO = List.of(
        "Please bring your purple jacket tomorrow.",
        "They were waiting outside the theater.",
        "We're finally getting some quiet time.",
        "Our neighbors ordered too much pizza.",
        "She carefully checked the temperature.",
        "The little fox disappeared into the bushes.",
        "We should meet before the concert.",
        "Nobody knows where they met yesterday.",
        "Please double check the delivery address.",
        "It's easier when the room stays cool.",
        "The robot found its charging station.",
        "Bright yellow leaves covered the sidewalk."
    );

    private static final String[] FRAMES = {
        "Please leave the @ near the %.", "package blanket flashlight newspaper letter suitcase basket umbrella", "door window elevator staircase entrance bench fireplace counter",
        "The @ were already % when we arrived.", "guests students neighbors children musicians passengers volunteers dancers", "waiting talking laughing eating cheering sitting leaving singing",
        "We found fresh @ at the %.", "peaches apples strawberries oranges cherries pears blueberries carrots", "market farm festival store supermarket fair stall shop",
        "Our @ carefully checked the %.", "teacher manager friend assistant neighbor supervisor partner colleague", "schedule instructions numbers details spelling results address measurements",
        "The @ looked % after the storm.", "garden forest harbor valley mountain river beach island", "beautiful peaceful different familiar wild mysterious quiet empty",
        "She @ the % before breakfast.", "opened closed cleaned checked unlocked inspected photographed painted", "window door cabinet cupboard gate mailbox shed garage",

        "Could you send the @ by %?", "report invoice photos list proposal receipt tickets form", "tomorrow noon tonight midnight morning Friday Monday Wednesday",
        "We'll @ together after %.", "walk practice study cook travel read exercise play", "work lunch dinner school class rehearsal breakfast sunset",
        "Try adding some @ to the %.", "cinnamon sugar honey yogurt cocoa vanilla ginger chocolate", "mixture batter pudding porridge oatmeal filling dough dessert",
        "Her @ explained the % in detail.", "brother mother cousin friend professor father sister uncle", "decision process situation problem rules experiment procedure design",
        "Several @ crossed the % at dawn.", "runners hikers cyclists travelers horses visitors people tourists", "bridge road meadow valley border square field trail",
        "He @ his % on the kitchen table.", "left placed found noticed dropped spotted kept forgot", "keys phone glasses wallet notebook gloves camera watch",

        "Let's meet outside the @ on %.", "library office museum bakery theater stadium restaurant hotel", "Tuesday Thursday Saturday Sunday Monday Friday Wednesday Christmas",
        "They're @ about the new %.", "excited curious nervous worried talking thinking optimistic enthusiastic", "project plan schedule exhibit movie building policy program",
        "We ordered @ with extra %.", "pasta noodles soup rice tacos dumplings pizza potatoes", "sauce cheese pepper garlic mushrooms onions vegetables herbs",
        "The @ requires more % than expected.", "project design prototype experiment renovation repair software research", "time work attention testing patience planning money preparation",
        "We could hear the @ from the %.", "thunder music traffic crowd applause fireworks bells wind", "balcony kitchen bedroom porch classroom hallway basement rooftop",
        "Our @ keeps % at night.", "cat dog puppy kitten parrot hamster rabbit baby", "moving waking jumping crying hiding playing wandering eating",

        "Remember to pack your @ for the %.", "charger camera jacket shoes passport headphones backpack sunglasses", "trip journey weekend flight vacation cruise tour adventure",
        "Our @ will meet us at the %.", "friends parents cousins teammates colleagues neighbors classmates relatives", "station park airport entrance fountain playground corner terminal",
        "The @ smells especially good this %.", "bread coffee soup cake stew curry tea pie", "morning evening afternoon week weekend Monday Friday Sunday",
        "Please @ the % before sending it.", "read review check edit proofread save sign print", "document statement letter agreement contract proposal application manuscript",
        "The @ slowly vanished behind the %.", "sun moon plane balloon helicopter kite eagle hawk", "mountain tower hill trees skyline ridge bridge clouds",
        "That @ looks too % for this room.", "chair table sofa lamp desk painting mirror cabinet", "large small dark bright expensive modern colorful delicate",

        "Have you seen my @ %?", "blue purple yellow orange green black silver brown", "sweater glasses scarf wallet shoes jacket backpack umbrella",
        "We might @ the % again tomorrow.", "watch discuss review film record schedule cancel announce", "show performance concert match race game interview ceremony",
        "She bought @ and % for dinner.", "salmon chicken beans mushrooms shrimp pasta rice bread", "spinach broccoli potatoes tomatoes vegetables garlic squash salad",
        "The team discovered an @ % during testing.", "unexpected unusual interesting obvious odd important unfamiliar alarming", "pattern problem result issue change error behavior detail",
        "Some @ gathered around the %.", "birds children friends visitors students families tourists volunteers", "fountain pond statue garden entrance tree pool playground",
        "The @ needs to be % soon.", "car bicycle truck motorcycle van engine scooter boat", "repaired checked cleaned moved replaced inspected tested serviced",

        "Please @ the % when you get home.", "bring collect wash fold dry pack sort check", "towels blankets sheets clothes shirts socks uniforms curtains",
        "We're planning to @ this %.", "move travel visit camp drive swim hike relax", "week month spring summer winter weekend afternoon evening",
        "The @ served warm % for breakfast.", "chef restaurant hotel cafe bakery family host diner", "bread pancakes muffins rolls waffles biscuits pastries eggs",
        "They @ the % without any trouble.", "finished completed passed handled solved reviewed understood explained", "exercise assignment test challenge puzzle task problem question",
        "Everyone watched the @ from the %.", "sunset parade race fireworks sunrise crowd procession game", "bridge terrace hill balcony rooftop tower street park",
        "My @ taught me how to %.", "grandmother grandfather brother sister friend aunt father mother", "swim cook drive sew skate paint draw dance"
    };

    public static final int PER_ROUND = 6;
    public static final int ROUNDS = (INTRO.size() + FRAMES.length / 3 * 64) / PER_ROUND;

    /** One-based number. An invertible stride visits all 64 pairs per frame before cycling. */
    public static List<String> lines(int number) {
        if (number < 1) throw new IllegalArgumentException("Invalid round");
        int round = (number - 1) % ROUNDS;
        if (round < INTRO.size() / PER_ROUND)
            return INTRO.subList(round * PER_ROUND, (round + 1) * PER_ROUND);
        round -= INTRO.size() / PER_ROUND;
        List<String> result = new ArrayList<>();
        int groups = FRAMES.length / (3 * PER_ROUND);
        for (int slot = 0; slot < PER_ROUND; slot++) {
            int frame = PER_ROUND * ((round + slot * 5) % groups) + slot;
            int pair = (round / groups * 27 + frame * 19) % 64;
            int i = 3 * frame;
            result.add(FRAMES[i].replace("@", FRAMES[i+1].split(" ")[pair % 8])
                    .replace("%", FRAMES[i+2].split(" ")[pair / 8]));
        }
        return List.copyOf(result);
    }
}
