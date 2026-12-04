"""Download the Clawd animations and generate the watch face frames.

    python tools/fetch_clawd.py

Clawd is Anthropic's mascot and its animations are not ours to redistribute, so this repository
does not contain them: they are downloaded from the Clawdmeter repository (HermannBjorgvin/Clawdmeter)
at a pinned commit and checked against known hashes. They land in assets/clawd/ (git-ignored),
used by the watch face (via extract_clawd.py) and by the Android app.
"""
import hashlib, subprocess, sys, urllib.request
from pathlib import Path

COMMIT = "c18bcc3f3cfeb5081c2759d6261d79e5bbc34ffa"
URL = "https://raw.githubusercontent.com/HermannBjorgvin/Clawdmeter/" + COMMIT + "/research/clawd-official/"
FILES = {
    "Clawd-Waving.gif": "16b6d33c9bb06248206c61671c010bb73bf9880981b74d0ca2cfec16f56a7f22",
    "Clawd-Jumping.gif": "06378e8f4a53bbce7fced82599d91e3cafdbc15ca999c886a2aacc50b1621b1b",
    "Clawd-Laptop.lottie.json": "c3ff42ac936dd60a37b187745bbc8fe66370c81fe9053b22c3fcd9cd7e0684a2",
    "Clawd-Magnifier.gif": "8470d42d30001a1a214579d270c458b9952592b2583bce473143a2aef20f2c44",
    "Clawd-CrabWalking.gif": "a30f029d3df75d72bb11c13e84b6ae51ecbbdeb4ab70a0274eb169fa5909a95f",
}
ROOT = Path(__file__).resolve().parent.parent
DEST = ROOT / "assets" / "clawd"


def main():
    DEST.mkdir(parents=True, exist_ok=True)
    for name, sha in FILES.items():
        f = DEST / name
        if f.exists() and hashlib.sha256(f.read_bytes()).hexdigest() == sha:
            continue
        data = urllib.request.urlopen(URL + name, timeout=30).read()
        if hashlib.sha256(data).hexdigest() != sha:
            sys.exit(f"{name}: unexpected content, not saved")
        f.write_bytes(data)
        print("downloaded", name)
    subprocess.run([sys.executable, str(ROOT / "tools" / "extract_clawd.py"), str(DEST),
                    str(ROOT / "watchface" / "source" / "ClawdFrames.mc")], check=True)


if __name__ == "__main__":
    main()
