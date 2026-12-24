"""Compare saved Tap Routes text to a fresh replay. Prompts stay outside the decoder."""
import subprocess


def sequence(row):
    # Selection changes, suggestion picks and held keys depend on earlier results.
    # Skip these sentences rather than silently dropping a manual intervention.
    segments = row["segments"]
    if len(segments) != 1 or row["caret"] != len(row["typed"]):
        return None
    segment = segments[0]
    keys = []
    for a in segment["actions"]:
        key = a["key"]
        if a["result"].startswith(("Hold", "Cancelled", "Move cursor")):
            return None
        if key in ("mode", "more", "enter"):
            continue
        if key == "delete":
            keys.append("\b")
        elif len(key) == 1 and key in "abcdefghijklmnopqrstuvwxyz .,;:!?'":
            keys.append(key.upper() if a["upper"] else key)
        else:
            return None
    return str(segment["strength"]) + "\t" + "".join(keys)


def distance(target, output):
    cost = list(range(len(output) + 1))
    for i, a in enumerate(target.lower(), 1):
        diagonal, cost[0] = cost[0], i
        for j, b in enumerate(output.lower(), 1):
            diagonal, cost[j] = cost[j], min(cost[j] + 1, cost[j-1] + 1, diagonal + (a != b))
    return cost[-1]


def record(r, fit):
    level, keys = sequence(r).split("\t")
    actions = [e for e in r["segments"][0]["actions"] if e["key"] not in ("mode", "more", "enter")]
    raw, points = [], []
    for key, event in zip(keys, actions, strict=True):
        if fit and key == "\b":
            if raw:
                raw.pop()
                points.pop()
            continue
        raw.append(key)
        x, y, _ = event["points"][0]
        points.append(f"{x},{y}" if event["layer"] == 0 else "-")
    return "\t".join(["fit" if fit else "test", r["target"] if fit else level, "".join(raw), " ".join(points)])


def compare_taps(rows, show_all, version, folds=False):
    rounds, totals = {}, {}
    for r in rows:
        if r["game"] != "taps" or not r["active"]:
            continue
        totals[r["round"]] = totals.get(r["round"], 0) + 1
        rounds.setdefault(r["round"], []).append(r)
    source, inputs = [], []
    skipped = 0
    for n, group in rounds.items():
        tests = [r for r in group if not version or r["decoderVersion"] == version]
        if not tests:
            continue
        history = [r for number, train in rounds.items() if totals[number] == 6 and
                   (number != n if folds else number < n) for r in train]
        inputs.extend(record(r, True) for r in reversed(history[-96:]) if sequence(r) is not None)
        inputs.append("freeze")
        for r in tests:
            if sequence(r) is None:
                skipped += 1
                continue
            source.append(r)
            inputs.append(record(r, False))
    if not source:
        raise SystemExit(f"No eligible tap sentences ({skipped} unsupported).")
    result = subprocess.run(["java", "-cp", "build/compare-rounds", "dev.steady.keys.core.CompareTaps"],
                            input="\n".join(inputs) + "\n", text=True, stdout=subprocess.PIPE, check=True)
    errors, exact = [0]*3, [0]*3
    total = improved = worse = 0
    for r, line in zip(source, result.stdout.splitlines(), strict=True):
        outputs = [r["typed"], *line.split("\t")]
        edits = [distance(r["target"], s) for s in outputs]
        for i, count in enumerate(edits):
            errors[i] += count
            exact[i] += count == 0
        total += len(r["target"])
        improved += edits[1] > edits[2]
        worse += edits[1] < edits[2]
        if show_all:
            print(r["round"], r["step"] + 1, repr(r["target"]), repr(outputs[1]), "→", repr(outputs[2]), edits)
    print("Leave one round out" if folds else "Training on earlier rounds only")
    print(f"{len(source)} sentences ({skipped} unsupported), {total} target characters, case ignored")
    for i, mode in enumerate(("Recorded", "Keys only", "With points")):
        print(f"{mode:12} {exact[i]} exact, {errors[i]} edits, {100 * (1-errors[i]/total):.2f}% accuracy")
    print(f"With points vs keys only: {improved} improved, {worse} worse, {len(source)-improved-worse} tied")
