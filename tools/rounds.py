"""Read historical game predictions. The phone and earlier snapshots are never modified."""
import argparse
import collections
import hashlib
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import tempfile
import time
from calibration import LAYOUT, OLD_LAYOUT


def database_rows(path):
    db = sqlite3.connect(path.absolute().as_uri() + "?mode=ro&immutable=1", uri=True)
    try:
        if db.execute("pragma user_version").fetchone() != (1,) or db.execute("pragma quick_check").fetchone() != ("ok",):
            raise ValueError("Unknown or inconsistent game archive")
        sql = """select r.game, r.number, a.step, a.active, a.route, a.choices, a.trained, a.capture, a.id, r.id
                 from attempts a join rounds r on r.id=a.round_id order by a.id"""
        for game, num, step, active, route, choices, count, entry, uid, rid in db.execute(sql):
            yield dict({"layout": OLD_LAYOUT} | json.loads(entry), version=2, game=game,
                       round=num, step=step, active=bool(active), route=route, choices=json.loads(choices),
                       profileCount=count, id=uid, roundId=rid)
    finally:
        db.close()


def snapshot():
    directory = Path(".local/calibration")
    directory.mkdir(exist_ok=True, parents=True)
    cmd = ["adb", "-d", "exec-out", "run-as", os.environ.get("STEADY_APP_ID", "dev.steady.keys.fork")]
    source = "no_backup/rounds.db"
    with tempfile.TemporaryDirectory(dir=directory) as work:
        tmp = Path(work) / "snapshot.db"
        for attempt in range(6):
            if attempt:
                time.sleep(1)
            with tmp.open("wb") as out:
                subprocess.run(cmd + ["cat", source], check=True, stdout=out)
            with tmp.open("rb") as inp:
                header = inp.read(100)
            if not header.startswith(b"SQLite format 3"):
                raise SystemExit("No archive yet. Open Steady Keys once after installing v0.4.")
            # The rollback-journal format advances the change counter on each commit.
            if header != subprocess.check_output(cmd + ["head", "-c", "100", source]):
                continue
            try:
                next(database_rows(tmp), None)
            except (sqlite3.Error, ValueError):
                continue
            digest = hashlib.sha256()
            with tmp.open("rb") as inp:
                for chunk in iter(lambda: inp.read(1 << 20), b""):
                    digest.update(chunk)
            target = directory / ("rounds-" + digest.hexdigest()[:24] + ".db")
            if not target.exists():
                tmp.rename(target)
            return target
    raise SystemExit("The archive changed during transfer. Pause the game and retry.")


def exported(path):
    with path.open(encoding="utf-8") as stream:
        for line in stream:
            yield json.loads(line)


def report(rows, show_all=False):
    counts = collections.defaultdict(collections.Counter)
    for row in rows:
        if row["version"] != 2 or row["layout"] not in (OLD_LAYOUT, LAYOUT):
            raise ValueError("Unsupported archive")
        c = counts[row["game"], row["round"]]
        if not row["active"]:
            c["retry"] += 1
            continue
        if row["skipped"]:
            c["skip"] += 1
            continue
        c["saved"] += 1
        if row["game"] == "taps":
            c["exact"] += int(row["typed"].lower() == row["target"].lower())
            c["chars"] += len(row["target"])
            c["errors"] += row["distance"]
            events = [event for part in row["segments"] for event in part["actions"]]
            c["actions"] += len(events)
            c["corrections"] += sum(" → " in event["result"] for event in events)
            if show_all:
                keys = "".join(e["key"] if len(e["key"]) == 1 else "[" + e["key"] + "]" for e in events)
                print("taps", row["round"], row["step"] + 1, repr(row["target"]),
                      "keys", repr(keys), "final", repr(row["typed"]))
            continue
        if row["route"] != "legacy":
            guesses = row["choices"]
            c["scored"] += 1
            c["first"] += int(guesses[:1] == [row["target"]])
            c["strip"] += int(row["target"] in guesses)
        if show_all:
            print(row["game"], row["round"], row["step"] + 1, row["target"], row["route"], *row["choices"])
    for (game, number), c in counts.items():
        if game == "taps":
            accuracy = max(0, 100 * (1 - c["errors"] / max(1, c["chars"])))
            print(f"taps {number}   {c['exact']}/{c['saved']} exact, {accuracy:.1f}% accuracy, "
                  f"{c['actions']} actions, {c['corrections']} autocorrections")
            continue
        n = c["scored"]
        score = f"{c['first']}/{n} first, {c['strip']}/{n} in top three" if n else "no live scores"
        print(f"{game} {number}   {c['saved']} saved, {c['skip']} skipped, {c['retry']} undone   {score}")
    return counts


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    src = parser.add_mutually_exclusive_group(required=True)
    src.add_argument("--usb", action="store_true", help="Take a private snapshot from one USB phone")
    src.add_argument("--file", type=Path, help="A snapshot (.db) or an exported JSON Lines file")
    parser.add_argument("--all", action="store_true", help="List active swipe results and tapped sentence key sequences")
    args = parser.parse_args()
    os.umask(0o077)
    path = snapshot() if args.usb else args.file
    if args.usb:
        print("Private snapshot", path)
    report(database_rows(path) if path.suffix == ".db" else exported(path), args.all)


if __name__ == "__main__":
    main()
