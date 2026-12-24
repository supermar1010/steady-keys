"""Generate Steady Keys' offline English and German emoji index from pinned Unicode data."""
from pathlib import Path
import xml.etree.ElementTree as ET
import re
import unicodedata
from assets import ROOT, fetch

CLDR = "https://raw.githubusercontent.com/unicode-org/cldr/release-48/common/"
SOURCES = {
    "annotations": (CLDR + "annotations/en.xml", "8511aadd046fdba2f0ffe590266ced8bbf48175ad139b2675d85d7141057b235"),
    "derived": (CLDR + "annotationsDerived/en.xml", "d76bd041c8c9e7b00b716aff8b7d9dbf509877010e191d5efd068be2553e066e"),
    "annotations_de": (CLDR + "annotations/de.xml", "12eb92612539223d4dcfaec3c45437a31a82022b1c59160873fa4d4439dd7d07"),
    "derived_de": (CLDR + "annotationsDerived/de.xml", "c7511229fdfa1471cecba195ff4a094d70507a320e5364e0edc8ca5c72eeae09"),
    "emoji": ("https://www.unicode.org/Public/17.0.0/emoji/emoji-test.txt", "1d8a944f88d7952f7ef7c5167fef3c67995bcae24543949710231b03a201acda"),
    "license": ("https://www.unicode.org/license.txt", "e7a93b009565cfce55919a381437ac4db883e9da2126fa28b91d12732bc53d96"),
}
GROUPS = ["Smileys & Emotion", "People & Body", "Animals & Nature", "Food & Drink",
          "Travel & Places", "Activities", "Objects", "Symbols", "Flags"]


def normalized(text):
    """Without case, accents and umlauts, and with ß as ss. EmojiIndex folds queries the same way."""
    plain = "".join(c for c in unicodedata.normalize("NFKD", text.casefold()) if not unicodedata.combining(c))
    return " ".join(re.findall("[a-z0-9]+", plain))


def annotations(*sources):
    tags, names = {}, {}
    for source in sources:
        for entry in ET.fromstring(source).iter("annotation"):
            (names if entry.get("type") == "tts" else tags)[entry.get("cp")] = entry.text or ""
    return tags, names


def generate(data):
    tags, _ = annotations(data["annotations"], data["derived"])
    german, names = annotations(data["annotations_de"], data["derived_de"])
    rows = []
    for line in data["emoji"].decode().splitlines():
        if line.startswith("# group: "):
            group = line[9:]
        if "; fully-qualified" not in line:
            continue
        codes, annotation = line.split(";", 1)
        emoji = "".join(chr(int(code, 16)) for code in codes.split())
        name = annotation.split("# ", 1)[1].split(" ", 2)[2]
        key = emoji.replace("\ufe0f", "")
        translated = normalized(names.get(key, ""))
        keywords = normalized(tags.get(key, "") + " " + german.get(key, ""))
        terms = " ".join(dict.fromkeys(keywords.split()))
        rows.append(f"{GROUPS.index(group)}\t{emoji}\t{name}\t{normalized(name)}\t{translated}\t{terms}\n")
    assert len(rows) > 3900
    (ROOT / "emoji.txt").write_text("".join(rows), encoding="utf-8")
    (ROOT / "UNICODE-LICENSE.txt").write_bytes(data["license"])
    print(f"{len(rows)} fully qualified emoji")


if __name__ == "__main__":
    generate({key: fetch(*spec) for key, spec in SOURCES.items()})
