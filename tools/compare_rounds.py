"""Compare offline decoders. Supply a local .db snapshot or exported JSON Lines file."""
import argparse
from pathlib import Path
import subprocess
from calibration import LAYOUT, OLD_LAYOUT, moved
from rounds import database_rows, exported


def compare(rows):
    inputs, scored = [], []
    for r in rows:
        if r["game"] == "taps" or not r["active"] or r["skipped"]:
            continue
        if r["version"] != 2 or r["layout"] not in (OLD_LAYOUT, LAYOUT):
            raise ValueError("Unsupported archive")
        if moved(r["layout"], r["target"]):
            continue
        trained = -1 if r["route"] == "legacy" else r["profileCount"]
        points = " ".join(f"{x},{y},{ms}" for x,y,ms in r["points"])
        inputs.append("\t".join([str(r["roundId"]), str(trained), r["target"], r["context"], points]))
        if trained >= 0:
            scored.append(r)
    output = subprocess.run(["java", "-cp", "build/compare-rounds", "dev.steady.keys.core.Compare"],
                            input="\n".join(inputs), text=True, stdout=subprocess.PIPE, check=True).stdout
    for row, line in zip(scored, output.splitlines(), strict=True):
        count, *results = line.split("\t")
        yield row, int(count), [s.split(",") if s else [] for s in results]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("--tap-folds", action="store_true", help="Replay each tap round with a profile fit to all other rounds")
    parser.add_argument("--taps", action="store_true", help="Replay tapped sentences with the current autocorrect")
    parser.add_argument("--all", action="store_true", help="Show per-word results")
    parser.add_argument("--version", help="Score only attempts made on this app version, keeping prior calibration")
    args = parser.parse_args()
    reader = database_rows if args.archive.suffix == ".db" else exported
    if args.taps or args.tap_folds:
        from compare_taps import compare_taps
        return compare_taps(reader(args.archive), args.all, args.version, args.tap_folds)
    records = list(compare(reader(args.archive)))
    if args.version:
        records = [record for record in records if record[0].get("decoderVersion", "0.4.0") == args.version]
    if not records:
        raise SystemExit("No scored game strokes in this archive.")
    print("Active, scored game strokes with intended preceding words and the base dictionary")
    print("Fixed / lost compares each row with v0.4, except v0.6 which compares with v0.5.")
    print("                                First          Top 3       First word     Fixed / lost")
    for index, title in enumerate(["v0.4 replay", "Timing only", "Confidence only", "v0.5 combined", "v0.6 close calls"]):
        correct = strip = opening = starts = fixed = lost = 0
        for row, _, results in records:
            word = row["target"]
            hit = results[index][:1] == [word]
            prior = results[3 if index == 4 else 0][:1] == [word]
            correct += hit
            strip += word in results[index]
            opening += hit and not row["context"]
            starts += not row["context"]
            fixed += hit and not prior
            lost += prior and not hit
        n = len(records)
        print(f"{title:27} {correct:5}/{n:<6} {strip:6}/{n:<6} {opening:6}/{starts:<6} {fixed:8} / {lost}")
    print("Profile count mismatches:", sum(c != r["profileCount"] for r,c,_ in records))
    for version, index in [("0.4.0", 0), ("0.5.0", 3), ("0.6.0", 4), ("0.7.0", 4), ("0.8.0", 4), ("0.9.0", 4), ("0.9.1", 4), ("0.9.2", 4), ("0.10.0", 4), ("0.10.1", 4), ("0.11.0", 4), ("0.11.1", 4), ("0.12.0", 4), ("0.12.1", 4), ("0.13.0", 4), ("0.14.0", 4), ("0.15.0", 4), ("0.15.1", 4), ("0.15.2", 4)]:
        subset = [(r,res) for r,_,res in records if r.get("decoderVersion","0.4.0") == version]
        if subset:
            matches = sum(r["choices"] == res[index] for r,res in subset)
            print(f"Recorded lists matching v{version} replay: {matches}/{len(subset)}")
    if args.all:
        for row,_,results in records:
            print(row["game"],row["round"],row["step"],row["target"],
                  *(v[0] if v else "-" for v in results),sep="\t")


if __name__ == "__main__":
    main()
