"""Refresh the pinned upstream assets. No downloads are needed to type or to run tests."""
import hashlib
import io
from pathlib import Path
import re
from urllib.request import urlopen
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1] / "app/src/main/assets"
MODEL = ("https://huggingface.co/wasi-master/wmkeyboard-context-models/"
         "resolve/c7e776defa148faa3204accb039f6a6bb9c34f4a/")
WORDS = "https://downloads.sourceforge.net/project/wordlist/speller/2026.02.25/wordlist-en_US-2026.02.25.zip"


def fetch(url, digest):
    with urlopen(url, timeout=90) as response:
        data = response.read()
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError(f"Check the SHA-256 for {url}")
    return data


if __name__ == "__main__":
    ROOT.mkdir(parents=True, exist_ok=True)
    model = fetch(MODEL + "en_context.wmlm", "fef5aae9cbf11bd290ea5dd2817cc65d098072f4585f073f9c557d2ce674f040")
    license_text = fetch(MODEL + "LICENSE", "546660fbf66e930b4eef9528309460d971640825b6af2cae84b8afd105be398b")
    archive = fetch(WORDS, "caeb6ee8a38e98ccbd6e5c717889a1bab68073dcba8a9c0ca6570641926913e9")
    with ZipFile(io.BytesIO(archive)) as bundle:
        # Skip capitalized names, abbreviations and mechanical possessives.
        words = sorted({w for w in bundle.read("en_US.txt").decode().splitlines()
                        if re.fullmatch("[a-z]{2,24}", w)})
        (ROOT / "SCOWL-LICENSE.txt").write_bytes(bundle.read("README_en_US.txt").replace(b"\r\n", b"\n"))
    (ROOT / "english.txt").write_text("\n".join(words) + "\n")
    (ROOT / "en_context.wmlm").write_bytes(model)
    (ROOT / "WM-LICENSE.txt").write_bytes(license_text)
    print(f"{len(words):,} dictionary entries before merging the model vocabulary")
