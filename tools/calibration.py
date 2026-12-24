"""Summarize an explicit Night Crossing run. Only read the game file over USB."""
import argparse
import hashlib
import collections
import json
import math
import os
from pathlib import Path
import statistics
import subprocess
import sys

OLD_LAYOUT, LAYOUT = "steady-en-qwerty-v1", "steady-de-qwertz-v1"
CENTERS = {c: (i + (10 - len(row)) / 2 + .5, j + .5)
           for j, row in enumerate(("qwertyuiop", "asdfghjkl", "zxcvbnm"))
           for i, c in enumerate(row)}


def moved(layout, word):
    """Whether an older recording used keys that are elsewhere now."""
    return layout == OLD_LAYOUT and not set("yz").isdisjoint(word.lower())


def resample(path, n=40):
    """Equal-distance samples. Timing is preserved in the source for later fitting."""
    lengths = [0.]
    for a, b in zip(path, path[1:]):
        lengths.append(lengths[-1] + math.dist(a, b))
    if lengths[-1] == 0:
        return [path[0]] * n
    result = []
    j = 1
    for i in range(n):
        t = lengths[-1] * (i / (n - 1))
        while j < len(path)-1 and lengths[j] <= t:
            j += 1
        width = lengths[j] - lengths[j-1]
        f = (t-lengths[j-1])/width if width else 1
        result.append(tuple(a+(b-a)*f for a,b in zip(path[j-1],path[j])))
    return result


def rounding(path, radius):
    """Cut the corners without skipping or reordering a letter."""
    out = [path[0]]
    for a,b,c in zip(path, path[1:], path[2:]):
        for other in (a,c):
            frac = min(.45, radius/max(.001, math.dist(other,b)))
            out.append(tuple(x + frac*(y-x) for x,y in zip(b,other)))
    return out + [path[-1]]


def hypothesis(xy, word):
    # These are alternative explanations to inspect, never changes to a label.
    letters = word.replace("'", "")
    observed = resample(xy)

    def error(path):
        return statistics.fmean(math.dist(p,q) for p,q in zip(observed, resample(path)))

    def scores(spelling):
        path = [CENTERS[c] for c in spelling]
        return [error(path), *(error(rounding(path, r)) for r in (.35, .7))]

    base = scores(letters)
    best = min(base)
    alternatives = []
    for i in range(1, len(letters)-1):
        dropped = letters[:i] + letters[i+1:]
        alternatives.append((min(scores(dropped)), "omit " + letters[i] + " → " + dropped))
        if i+2 < len(letters) and letters[i] != letters[i+1]:
            swap = letters[:i] + letters[i:i+2][::-1] + letters[i+2:]
            alternatives.append((min(scores(swap)), "swap → " + swap))
    if alternatives:
        cost, edit = min(alternatives)
        if best-cost > .22 and cost < .65*best and cost < .65:
            return edit
    if base[0]-best > .10 and best < .75*base[0]:
        return "rounded turns"
    return ""


def metrics(entry):
    xy = [(x, y) for x, y, _ in entry["points"]]
    keys = [CENTERS[c] for c in entry["target"] if c in CENTERS]
    keys = [k for i, k in enumerate(keys) if not i or k != keys[i - 1]]
    end, prev = keys[-1], keys[-2]
    # Positive when the touch lifts before reaching the last key along the final leg.
    short = sum((a - b) * (a - c) for a, b, c in zip(end, xy[-1], prev)) / math.dist(end, prev)
    return dict(hint=hypothesis(xy, entry["target"]), start=math.dist(xy[0], keys[0]), end=math.dist(xy[-1], end), short=short,
                duration=entry["points"][-1][2], dx=xy[-1][0]-end[0], dy=xy[-1][1]-end[1])


def validate(data):
    if data.get("version") != 1 or data.get("layout") != OLD_LAYOUT:
        raise ValueError("Unknown calibration format")
    if not 0 <= len(data["attempts"]) <= data["total"] == 88:
        raise ValueError("Invalid prompt count")
    for a in data["attempts"]:
        if a["skipped"]:
            continue
        points = a["points"]
        if len(points) < 2 or points[0][2] != 0 or any(
                not (math.isfinite(x) and math.isfinite(y) and 0 <= ms <= points[-1][2])
                or (i and ms < points[i-1][2]) for i, (x,y,ms) in enumerate(points)):
            raise ValueError("Malformed or unordered path")


def replay(data, generic=False):
    rows, records = [], []
    for index, a in enumerate(data["attempts"]):
        # The decoder only knows the current keys.
        if a["skipped"] or moved(data["layout"], a["target"]):
            continue
        records.append((index, a))
        rows.append(str(index) + " " + " ".join(f"{x},{y},{ms}" for x,y,ms in a["points"]))
    cmd = ["java", "-cp", "build/replay", "dev.steady.keys.core.Replay"]
    output = subprocess.run(cmd + (["--generic"] if generic else []),
                            text=True, input="\n".join(rows), capture_output=True, check=True).stdout
    for (i, a), line in zip(records, output.splitlines(), strict=True):
        word, before, gate, geo, prior, fused, raw_rank, rank, count, start, end = line.split("\t")
        if word != a["target"] or before != a["context"]:
            raise ValueError(f"Prompt mismatch at word {i+1}")
        yield dict(i=i+1, word=word, gate=gate, geo=geo.split(","), prior=prior.split(","),
                   fused=fused.split(","), raw_rank=int(raw_rank), rank=int(rank), trained_on=int(count),
                   fit_start=float(start), fit_end=float(end), **metrics(a))


def report(data, show_all, generic=False):
    records = list(replay(data, generic))
    print("Generic profile" if generic else "Profile fit excludes the entire sentence being scored.")
    n = len(records)
    total = len(data["attempts"])
    print(f"{total}/{data['total']} prompts completed, {n} swipes, {total-n} skips")
    if not n:
        return
    print("IME routing", dict(collections.Counter(r["gate"] for r in records)))
    for key, label in (("geo","Path alone"), ("prior","Path + sentence-start prior"), ("fused","Path + preceding words")):
        top = sum(r["gate"] == "swipe" and r[key][0] == r["word"] for r in records)
        strip = sum(r["gate"] == "swipe" and r["word"] in r[key] for r in records)
        print(f"{label:32} first {top}/{n}, in strip {strip}/{n}")
    eligible = [r for r in records if r["gate"]=="swipe"]
    present = [r for r in eligible if r["rank"]]
    print(f"Target reached the 128-word shortlist for {len(present)}/{len(eligible)} routed swipes. "
          f"{len(eligible)-len(present)} outside the final ranking.")
    gained = [r for r in records if r["gate"] == "swipe" and r["prior"][0] != r["word"] == r["fused"][0]]
    lost = [r for r in records if r["gate"] == "swipe" and r["prior"][0] == r["word"] != r["fused"][0]]
    print(f"Preceding words helped {len(gained)}, hurt {len(lost)} vs the same model at sentence start.")
    def median(field):
        return statistics.median(r[field] for r in records)
    print(f"Median start / end error {median('start'):.2f} / {median('end'):.2f} key units. "
          f"Median duration {median('duration'):.0f} ms.")
    print(f"Median end offset x {median('dx'):+.2f}, y {median('dy'):+.2f} (right, down). "
          f"Median signed shortfall {median('short'):+.2f}.")
    print(f"{sum(r['short']>.5 for r in records)}/{n} ended over half a key short along the last segment. "
          f"{sum(max(r['start'],r['end'])>1.4 for r in records)} outside the 1.4-key endpoint radius.")
    fitted = [r for r in records if r["trained_on"]]
    if fitted:
        for label, field in (("Touch-down", "start"), ("Lift", "end")):
            raw = statistics.median(r[field] for r in fitted)
            adjusted = statistics.median(r["fit_" + field] for r in fitted)
            print(f"{label} median error on {len(fitted)} held-out swipes: "
                  f"centers {raw:.3f}, fitted positions {adjusted:.3f} key units.")
    elif not generic:
        print("Too few training swipes after withholding sentences. Using the generic profile.")
    print("Shapes worth inspecting (heuristic, not evidence of intent):",
          dict(collections.Counter(r['hint'].split()[0] for r in records if r["hint"])))
    print("All swipes" if show_all else "Misses, context changes and shape hypotheses")
    print("  #   target         path           start prior    in context     end err   short   rank     route")
    for r in records:
        if not show_all and not r['hint'] and r['gate']=='swipe' and r['word']==r['fused'][0]==r['prior'][0]:
            continue
        print(f"{r['i']:3}   {r['word']:14} {r['geo'][0]:14} {r['prior'][0]:14} {r['fused'][0]:14} "
              f"{r['end']:7.2f} {r['short']:+7.2f}   {r['raw_rank']:2}→{r['rank']:<2}   {r['gate']}  {r['hint']}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--usb", action="store_true", help="Read the game file on one USB phone")
    source.add_argument("--file", type=Path, help="Read a saved JSON copy")
    parser.add_argument("--all", action="store_true", help="List every swipe")
    parser.add_argument("--generic", action="store_true", help="Disable the personal swipe profile")
    args = parser.parse_args()
    if args.usb:
        raw = subprocess.check_output(["adb", "-d", "exec-out", "run-as", os.environ.get("STEADY_APP_ID", "dev.steady.keys.fork"),
                                       "cat", "no_backup/crossing-v1.json"])
        if not raw.startswith(b"{"):
            sys.exit("No saved crossing found. Start the game and swipe at least one word.")
    else:
        raw = args.file.read_bytes()
    data = json.loads(raw)
    validate(data)
    report(data, args.all, args.generic)
    if args.usb:
        os.umask(0o077)
        directory = Path(".local/calibration")
        directory.mkdir(parents=True, exist_ok=True)
        target = directory / ("crossing-" + hashlib.sha256(raw).hexdigest()[:16] + ".json")
        if not target.exists():
            with target.open("xb") as stream:
                stream.write(raw)
        elif target.read_bytes() != raw:
            sys.exit("Existing local copy differs. Left both originals untouched.")
        print(f"Private local copy saved in {target}")


if __name__ == "__main__":
    main()
