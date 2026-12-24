"""Host-only checks. Synthetic examples never go to a phone."""
import sys
from pathlib import Path
sys.path.insert(0, str(Path("tools").resolve()))
from calibration import CENTERS, hypothesis, metrics, rounding, validate, replay


def path(s):
    return [CENTERS[c] for c in s]


assert hypothesis(path("water"), "water") == ""
assert hypothesis(path("waer"), "water").startswith("omit t")
assert hypothesis(path("wtaer"), "water").startswith("swap")
assert hypothesis(rounding(path("water"), .7), "water") == "rounded turns"
trial = {"target":"we", "context":"", "skipped":False, "points":[[1.5,.5,0], [1.95,.5,120]]}
data = {"version":1, "layout":"steady-en-qwerty-v1", "attempts":[trial], "total":88}
validate(data)
m = metrics(trial)
assert abs(m["short"] - .55) < .0001 and abs(m["dx"] + .55) < .0001
assert list(replay(data))[0]["gate"] == "tap"
trial["points"][-1] = [2.5,.5,140]
result = list(replay(data))[0]
assert result["gate"] == "swipe" and result["trained_on"] == 0
assert result["fit_start"] == result["fit_end"] == 0
assert list(replay(data, generic=True))[0] == result
trial["points"].insert(1, [1.8,.5,160])
try:
    validate(data)
    raise AssertionError("out-of-order times accepted")
except ValueError:
    pass
print("Passed calibration replay, shortfall, timing and shape checks")

# Historical results are reported as recorded, excluding inactive retries and skips.
from rounds import report
from contextlib import redirect_stdout
from io import StringIO


def attempt(route, choices, active=True, game="sky"):
    return dict(version=2, layout="steady-en-qwerty-v1", game=game, round=1, active=active,
                skipped=route == "skip", target="we", route=route, choices=choices)


with redirect_stdout(StringIO()):
    counts = report([attempt("legacy", [], game="night"), attempt("swipe", ["we"], False),
                     attempt("skip", []), attempt("tap", ["w"]), attempt("swipe", ["we"]),
                     attempt("swipe", ["were", "we"])])
assert counts["night", 1]["scored"] == 0
assert counts["sky", 1] == dict(saved=3, scored=3, retry=1, skip=1, first=1, strip=2)
print("Passed round history totals, inactive retries, skips and unscored imports")

tap = dict(attempt("sentence", ["WE"], game="taps"), typed="WE", step=0, distance=0,
           segments=[dict(actions=[dict(key="w", result="Tap  ·  W")]),
                     dict(actions=[dict(key="e", result="Tap  ·  E")])])
with redirect_stdout(StringIO()):
    counts = report([tap, dict(tap, step=1, typed="w", distance=1)], True)
assert counts["taps", 1] == dict(saved=2, exact=1, chars=4, errors=1, actions=4, corrections=0)
print("Passed tap sentence reports, case-insensitive scoring and resumed actions")

from compare_taps import distance, sequence

assert distance("Normal", "nor al") == 1
assert distance("word", "Word ") == 1
assert distance("What would", "whatwoukd") == 2
actions = [dict(key=k, upper=False, result="Space" if k == " " else "Tap") for k in ["a", " ", "delete", "enter"]]
trial = dict(typed="a", caret=1, segments=[dict(strength=3, actions=actions)])
assert [key for key, _ in sequence(trial)] == ["a", " ", "\b"]
assert sequence(dict(trial, segments=trial["segments"]*2)) is None
actions.append(dict(key="pick", result="Pick"))
assert sequence(trial) is None
print("Passed replay input filtering, backspace and character accuracy")

from compare_taps import record
def measured(key, x, y):
    return dict(key=key, upper=False, result="Tap", layer=0, points=[[x,y,0]])
trial=dict(target="a",typed="a",caret=1,segments=[dict(strength=3,actions=[
    measured("q",0.2,0.8), measured("delete",9,2), measured("a",1,1.5)])])
assert record(trial, True) == "fit\ta\ta\t1,1.5"
assert record(trial, False) == "test\t3\tq\ba\t0.2,0.8 9,2 1,1.5"
print("Passed coordinate alignment across a deleted tap")

# Keys that moved with the layout only count in recordings that name the new one.
trial=dict(target="yes",typed="yes",caret=3,segments=[dict(strength=3,actions=[
    measured("y",5.5,.5), measured("e",2.5,.5), measured("s",2,1.5)])])
assert record(trial, True) == "fit\tyes\tyes\t- 2.5,0.5 2,1.5"
for action in trial["segments"][0]["actions"]:
    action["layer"] = 6
assert record(dict(trial, layout="steady-de-qwertz-v1"), True) == "fit\tyes\tyes\t5.5,0.5 2.5,0.5 2,1.5"
print("Passed layout changes")
