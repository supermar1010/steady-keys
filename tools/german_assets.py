"""Generate the German word list from pinned, permissively licensed sources.

german.txt has one spelling per line with a log-scale frequency and an optional mark:
  +  usually lowercase, but also a noun (essen, weg)    f  also a formal pronoun (sie)
  -  usually a noun, but also a verb form (Reisen)      x  a name or abbreviation, no evidence of German text
german.bits is a Bloom filter over the remaining valid spellings. They are left alone, never suggested.
"""
import gzip
import re
from assets import ROOT, fetch

ENZ = "https://raw.githubusercontent.com/enz/german-wordlist/1071d87d9535b57b80ec076c699f2578a28ee9dc/"
AOSP = ("https://raw.githubusercontent.com/wasi-master/wmkeyboard-data/"
        "2c05d4a419a983724ca2479c87f04e712bc5559d/data/")
SOURCES = {
    "words": (ENZ + "words", "20095928ca70974fb5d86e44f10181cee16e2831b0d4b1a4ddd12c261aebc5e9"),
    "aosp": (AOSP + "de/de_aosp.txt.gz", "53588263ac29db119cee47106c8d57aae1b6d66e707770f0f0a767a394417a58"),
    "license": (AOSP + "LICENSE-AOSP-APACHE-2.0.txt", "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"),
}
SPELLING = re.compile("[A-ZÄÖÜa-zäöüßé][a-zäöüßé]*|[A-ZÄÖÜ]{2,5}")
BITS = 6_000_000
HASHES = 6

# The frequencies come from encyclopedic text. Raise what people write to each other.
SPOKEN = {
    204: "ich", 199: "du", 197: "ist das nicht", 194: "hab habe mir mich dir", 192: "dich ja", 190: "mal wir uns bin hast",
    186: "bist ihr nein kannst jetzt schon danke", 182: "hallo okay ok gut heute morgen dann bitte denn wo warum gerade gerne",
    178: "euch dein deine deinen mein meine meinen willst musst weiß bisschen bissl nochmal", 174: "tschüss genau leider "
    "vielleicht gerne komme kommst gehst mach machst machen gehen kommen sagen guten eben halt gibt",
    168: "hey hi klar sicher super toll schön cool sorry würde könnte hätte wäre könntest hättest würdest wärst sollen sollte",
    160: "glaube denke finde weißt sag brauche brauchst möchte möchtest gleich nachher später gestern abends lieber liebe",
    150: "ach ne nee nö jo jep oh naja tja quatsch geil krass echt voll total doof blöd kaputt müde hunger durst lust kein keine "
    "überhaupt irgendwie irgendwas irgendwo trotzdem deswegen wollte wolltest konntest warst warte schau guck schreib ruf melde",
    140: "mama papa oma opa schatz bescheid pizza kaffee bier handy büro feierabend wochenende termin einkaufen lecker essen "
    "schlafen frühstück mittag abend hoffentlich natürlich übrigens unbedingt sofort endlich fertig schreibst rufst holst "
    "bringst kaufst nimmst siehst fährst schläfst isst trinkst meinst findest bleibst wohnst arbeitest kriegst kriege",
    125: "überwiesen moin servus haha hihi hm hmm döner späti kiez wg lidl aldi edeka rewe dm bvg bahn ubahn sbahn tram kita "
    "kindergarten vergiss umarmung küsschen hdl spazieren losfahren losfährst aufstehen pünktlich verspätung kaution miete",
    115: "bus job auto zug bahn fahrrad roller helm schlüssel tasche rucksack koffer jacke hose hemd kleid schuhe socken mütze "
    "schal brille regenschirm akku ladekabel kabel steckdose laptop drucker fernseher kühlschrank herd ofen spülmaschine "
    "waschmaschine wäsche müll bad dusche klo sofa bett tisch stuhl schrank regal lampe matratze balkon keller treppe tür "
    "fenster schwimmbad freibad supermarkt bäcker bäckerei apotheke arzt ärztin zahnarzt krankenhaus kino konzert party feier "
    "geburtstag geschenk kuchen torte brot brötchen butter käse wurst schinken milch joghurt eier nudeln reis kartoffeln "
    "tomaten gurke paprika zwiebel zwiebeln knoblauch salat suppe soße gemüse obst apfel äpfel banane erdbeeren zitrone "
    "schokolade eis saft wasser tee wein sekt salz pfeffer zucker mehl öl nachbar nachbarin nachbarn kollege kollegin "
    "kollegen freundin kumpel bruder schwester eltern kinder katze hund wetter regen schnee sonne wolken nachricht foto "
    "fotos rechnung konto geld überweisung paket post briefkasten schule uni lehrer lehrerin hausaufgaben prüfung klausur "
    "urlaub flug flughafen hotel strand kopfschmerzen husten schnupfen fieber erkältung tabletten",
    112: "freue freust freut gefreut trinke trinken esse gegessen getrunken schlafe geschlafen hole hol holen abholen schaue "
    "gucken gucke lese koche kochen gekocht backe backen putze putzen geputzt räume aufräumen aufgeräumt vergessen verloren "
    "gefunden gekauft bestellt bezahlt bezahlen angerufen anrufen geschrieben geschickt schicke schicken klappt geklappt "
    "passt gepasst überlegt überlegen lass lasst treffen getroffen verabredet verschoben verschieben abgesagt absagen "
    "fahre laufe renne sitze stehe liege ausruhen aufhängen aufwachen aufgewacht einschlafen eingeschlafen kaputt lustig "
    "langweilig anstrengend nett süß lecker hungrig durstig nass kalt warm heiß",
}
# English nouns that everyone uses, capitalized like any other noun.
LOANS = "Account App Backup Barbecue Browser Brunch Budget Bug Burger Call Chat Date Deadline Deal Display Download Drink Event " \
        "Feature Feedback Flyer Gym Homeoffice Interview Job Laptop Link Livestream Login Lunch Mail Meeting Onlineshop Party " \
        "Playlist Podcast Release Review Screenshot Selfie Shop Smartphone Snack Sneaker Software Song Sprint Startup Story " \
        "Style Tablet Team Ticket Tickets Trailer Update Upload Video Workshop Workout Netflix Spotify Instagram WhatsApp " \
        "YouTube Google Amazon PayPal Bluetooth"
# One of the two forms is so rare that it is almost always a mistake.
LOWER = "lecker bisschen albern doppelt"
UPPER = "hause käse gift deal style sorge dank matte wand braut kraft box predigt schuld last"
DROP = "are want these same take made most see seen first after put go net beg poul"
# Contractions that none of the lists have.
CONTRACTIONS = "gibt's geht's hab's ist's war's wird's wär's mach's macht's hat's wie's wenn's weil's dass's ob's tut's stimmt's"
COLLOQUIAL = "gibts gehts habs wirds macht's nen ner nem hm hmm haha hihi hehe hey hi okay ok jep nö nee ne jo ach mega wg lidl " \
             "aldi edeka rewe dm bvg ubahn sbahn bissl nochmal hdl sorry super cool"
NOUNS = "liebe weite stille fremde tat sucht gute kochen"  # Also adjectives, which rarely act as nouns otherwise.
CAPITALS = {"wg": "WG", "ok": "ok", "lidl": "Lidl", "aldi": "Aldi", "edeka": "Edeka", "rewe": "Rewe", "bvg": "BVG", "dm": "dm",
            "ubahn": "Ubahn", "sbahn": "Sbahn"}
ABBREVIATIONS = "km cm mm kg mg ml ca etc max min bzw usw evtl ggf inkl de van"
# An article in front says nothing about their case, unlike for other words with two forms.
FORMAL = "sie ihr ihnen ihre ihren ihrem ihrer ihres morgen"
ENDINGS = ["", "e", "en", "er", "es", "em", "st", "est", "t", "et", "te", "ten", "test", "tet", "s", "n"]


def rank(word, frequency):
    """Long compounds need more evidence than everyday words, which this source undercounts."""
    return frequency >= 35 + 2 * min(12, len(word))


def noun(key, valid):
    """Whether a capitalized form is more than an adjective or an infinitive used as a noun."""
    def capital(word):
        return word.capitalize() in valid.get(word, ())

    if key in NOUNS.split():
        return True
    stem = re.sub("(e|en|er|es|em)$", "", key)
    adjective = stem + "em" in valid.get(stem + "em", ()) and stem + "er" in valid.get(stem + "er", ())
    if adjective:
        return stem == key and capital(key + "s")
    return any(map(capital, (key + "s", key + "es", key + "n", key[:-1], key[:-2])))


def generate(words, aosp, english):
    valid = {}
    for word in words.split():
        valid.setdefault(word.lower(), set()).add(word)
    frequency, given = {}, {}
    for line in aosp.splitlines():
        if line.startswith("#"):
            continue
        word, count = line.split()
        key = word.lower()
        if int(count) > frequency.get(key, -1):
            frequency[key], given[key] = int(count), word
    spoken = {w: level for level, group in SPOKEN.items() for w in group.split()}
    # Inflections of common words, such as the second person, are often missing from the frequencies.
    related = {}
    for key, count in frequency.items():
        if count >= 60 and key in valid:
            for ending in ENDINGS:
                if key.endswith(ending) and len(key) - len(ending) >= 3:
                    stem = key[:len(key) - len(ending)]
                    related[stem] = max(count, related.get(stem, 0))
    for key in valid:
        if key not in frequency and 3 <= len(key) <= 13 and any(w[0].islower() for w in valid[key]):
            best = max((related.get(key[:len(key) - len(e)], 0) for e in ENDINGS
                        if key.endswith(e) and len(key) - len(e) >= 3), default=0)
            if best >= 75:
                frequency[key] = min(70, best - 25)
    for key, level in spoken.items():
        frequency[key] = max(level, frequency.get(key, 0))
    for key in COLLOQUIAL.split() + CONTRACTIONS.split():
        frequency[key] = max(100, frequency.get(key, 0))
    loans = {w.lower(): w for w in LOANS.split()}
    for key in loans:
        frequency[key] = max(110, frequency.get(key, 0))
    capitals = CAPITALS | loans | {w: w.capitalize() for w in UPPER.split()}
    extra = set(COLLOQUIAL.split()) | set(CONTRACTIONS.split()) | set(LOWER.split()) | set(capitals)
    formal = set(FORMAL.split())
    rows, skipped = [], []
    for key, count in sorted(frequency.items()):
        if key in DROP.split():
            continue
        forms = valid.get(key, set())
        upper = {w for w in forms if w[0].isupper()}
        lower = forms - upper
        if key in extra:
            rows.append((capitals.get(key, key), count, ""))
            continue
        word = given.get(key, key)
        if not forms:
            # Names and abbreviations. English words and Swiss spellings would only get in the way.
            swiss = "ss" in key and any(key[:i] + "ß" + key[i + 2:] in valid
                                        for i in range(len(key) - 1) if key[i:i + 2] == "ss")
            common = word[1:].islower() and count >= 90 and word[0].isupper() or key in ABBREVIATIONS.split()
            if swiss or not SPELLING.fullmatch(word) or not rank(key, count) or not common and (
                    key in english or word.isupper() or len(key) < 3):
                continue
            rows.append((word, count, "x"))
            continue
        if not rank(key, count) or len(key) < 2:
            skipped.extend(forms)
            continue
        mark = ""
        if not lower:
            word = min(upper)
        elif not upper:
            word = min(lower)
        elif word[0].islower():
            word = key
            mark = "f" if key in formal else "+" if noun(key, valid) else ""
        else:
            word = key.capitalize()
            # The list also allows imperatives like "zeit". Keep verb forms people use.
            mark = "-" if key.endswith(("e", "en", "ern", "eln")) else ""
        if SPELLING.fullmatch(word):
            rows.append((word, count, mark))
    kept = {row[0].lower() for row in rows}
    for key, forms in valid.items():
        if key not in kept:
            skipped.extend(forms)
    return rows, sorted(set(skipped))


def bloom(words):
    """Double hashing over 64-bit FNV-1a, as in the app."""
    bits = bytearray(BITS // 8)
    for word in words:
        h = 0xcbf29ce484222325
        for byte in word.encode():
            h = (h ^ byte) * 0x100000001b3 & 0xffffffffffffffff
        a, b = h & 0xffffffff, h >> 32 | 1
        for i in range(HASHES):
            at = (a + i * b) % BITS
            bits[at >> 3] |= 1 << (at & 7)
    return bytes(bits)


if __name__ == "__main__":
    data = {key: fetch(*spec) for key, spec in SOURCES.items()}
    english = set((ROOT / "english.txt").read_text().split())
    rows, rest = generate(data["words"].decode(), gzip.decompress(data["aosp"]).decode(), english)
    assert len(rows) > 90_000
    (ROOT / "german.txt").write_text("".join(f"{w}\t{f}{m}\n" for w, f, m in rows), encoding="utf-8")
    (ROOT / "german.bits").write_bytes(bloom(rest))
    notice = ("German word list\n\nSpellings: https://github.com/enz/german-wordlist (CC0 1.0, public domain).\n"
              "Frequencies, names and abbreviations: AOSP LatinIME de_wordlist.combined, Copyright (C) The Android Open "
              "Source Project, under the Apache License 2.0 below. Steady Keys selects, merges and adjusts the entries.\n\n")
    (ROOT / "AOSP-LICENSE.txt").write_text(notice + data["license"].decode(), encoding="utf-8")
    print(f"{len(rows):,} German entries, {len(rest):,} more spellings in the filter")
