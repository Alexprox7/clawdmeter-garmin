"""ClawdWatch bridge: Claude Code usage + "Claude needs you" -> ntfy.sh -> Garmin watch face.

  python clawd_bridge.py install    copy to ~/.clawdwatch and add the Claude Code hooks
  python clawd_bridge.py uninstall  remove the hooks
  python clawd_bridge.py hook       what the hooks run (reads the hook JSON on stdin)
  python clawd_bridge.py test-alert send a test alert to phone + watch
  python clawd_bridge.py pair       show the QR code / code that pairs the Android app
  python clawd_bridge.py topic      print this PC's private ntfy channel (used by the watch face build)

No daemon: every Claude Code hook updates busy/alert, and refreshes usage if the last
reading is older than 5 minutes (usage only moves while Claude Code works anyway).
The watch face and the Android app poll https://ntfy.sh/<TOPIC>/raw?poll=1&since=latest every 5 minutes.
Data line: v1,<session%>,<session reset unix>,<week%>,<week reset unix>,<busy>,<alert>,<published unix>
(-1 / 0 = unknown). The alert topic gets Claude's notification text for the ntfy app on the
phone, which mirrors it to the watch with a vibration.
"""
import json, os, secrets, shutil, subprocess, sys, time, urllib.error, urllib.request
from datetime import datetime
from pathlib import Path

NTFY = "https://ntfy.sh/"
USAGE_EVERY_S = 300
THROTTLE_MIN_S = 600  # after a 429: Claude Code itself remembers one for ~10 min per token (as Clawdmeter notes)
# Not under AppData: the Claude desktop app virtualizes AppData writes for its child processes.
HOME = Path.home() / ".clawdwatch"
STATE = HOME / "state.json"
CONFIG = HOME / "config.json"  # {"topic": ...}: created once, shared by the bridge, the watch face build and the app
CLAUDE_DIR = Path(os.environ.get("CLAUDE_CONFIG_DIR", Path.home() / ".claude"))
HOOK_EVENTS = [("UserPromptSubmit", None), ("Stop", None), ("Notification", None),
               ("PreToolUse", "AskUserQuestion"), ("PostToolUse", None)]


def topic():
    """This PC's private ntfy channel. Anyone who knows it can read the percentages, so it is random."""
    try:
        return json.loads(CONFIG.read_text())["topic"]
    except Exception:
        HOME.mkdir(parents=True, exist_ok=True)
        t = "clawd-" + secrets.token_hex(8)
        CONFIG.write_text(json.dumps({"topic": t}))
        return t


def load_state():
    try:
        return json.loads(STATE.read_text())
    except Exception:
        return {"s": -1, "sr": 0, "w": -1, "wr": 0, "busy": 0, "alert": 0, "sent": "", "usage_at": 0}


def save_state(st):
    HOME.mkdir(parents=True, exist_ok=True)
    tmp = STATE.with_suffix(".tmp")
    tmp.write_text(json.dumps(st))
    os.replace(tmp, STATE)


def payload(st, now=None):
    """A window whose reset time has passed is shown as unknown (-1/0): its old percentage is no longer true."""
    now = time.time() if now is None else now
    def win(pct, reset):
        return (-1, 0) if 0 < reset <= now else (pct, reset)
    return ",".join(map(str, win(st["s"], st["sr"]) + win(st["w"], st["wr"]) + (st["busy"], st["alert"])))


def post(topic, body, headers=None):
    req = urllib.request.Request(NTFY + topic, data=body.encode(), headers=headers or {}, method="POST")
    urllib.request.urlopen(req, timeout=8).read()


def publish(st, force=False):
    """Send the data line if it changed (ntfy.sh allows ~250 messages a day per IP)."""
    p = payload(st)
    if force or p != st.get("sent"):
        post(topic(), f"v1,{p},{int(time.time())}")
        st["sent"] = p


def iso_to_unix(s):
    return int(datetime.fromisoformat(s.replace("Z", "+00:00")).timestamp()) if s else 0


def parse_usage(d):
    """Usage endpoint JSON -> (s, sr, w, wr); a missing window is -1/0."""
    def win(k):
        v = d.get(k)
        if not isinstance(v, dict) or v.get("utilization") is None:
            return -1, 0
        return round(v["utilization"]), iso_to_unix(v.get("resets_at"))
    return win("five_hour") + win("seven_day")


def read_credentials():
    """Claude Code keeps its login in the macOS Keychain, elsewhere in .credentials.json."""
    if sys.platform == "darwin":
        r = subprocess.run(["security", "find-generic-password", "-s", "Claude Code-credentials", "-w"],
                           capture_output=True, text=True, timeout=10)
        if r.returncode == 0:
            return r.stdout
    return (CLAUDE_DIR / ".credentials.json").read_text()


def read_token():
    """Claude Code CLI's own login, or None if missing/expired."""
    try:
        oauth = json.loads(read_credentials())["claudeAiOauth"]
        return oauth["accessToken"] if oauth.get("expiresAt", 0) / 1000 > time.time() + 60 else None
    except Exception:
        return None


def claude_cli():
    return shutil.which("claude") or str(Path.home() / ".local/bin" / ("claude.exe" if os.name == "nt" else "claude"))


# One tiny Haiku message with no hooks (they would call this bridge again), tools, MCP or saved session.
PROBE = ["-p", "--model", "haiku", "--output-format", "stream-json", "--verbose", "--no-session-persistence",
         "--strict-mcp-config", "--tools", "", "--settings", '{"disableAllHooks":true,"autoMemoryEnabled":false}',
         "Reply with just: ok"]


def parse_probe(out):
    """claude -p stream-json output -> (s, sr, w, wr) from its last rate_limit_event, or None."""
    for line in reversed(out.splitlines()):
        try:
            ev = json.loads(line)
        except ValueError:
            continue
        w = ev.get("rate_limit_info", {}).get("unifiedWindows") if ev.get("type") == "rate_limit_event" else None
        if isinstance(w, dict):
            def win(k):
                v = w.get(k) or {}
                return (-1, 0) if v.get("utilization") is None else (round(v["utilization"] * 100), int(v.get("resetsAt") or 0))
            return win("five_hour") + win("seven_day")
    return None


def probe(st):
    """While the usage endpoint is rate limited, read the same numbers from a message's rate-limit
    headers, like Clawdmeter. Only called from a hook: the user is working, so the 5-hour window is
    already running and this message does not start one."""
    try:
        r = subprocess.run([claude_cli(), *PROBE], capture_output=True, text=True, encoding="utf-8", errors="replace",
                           timeout=25, cwd=HOME, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        u = parse_probe(r.stdout)
        if not u:
            res = [l for l in r.stdout.splitlines() if '"type":"result"' in l]
            res = [json.loads(res[-1]).get("result", "")] if res else []
            st["usage_err"] = ("probe: " + (res[-1] if res else r.stderr or "no rate_limit_event"))[:200]
        return u
    except Exception as e:
        st["usage_err"] = f"probe: {type(e).__name__} {e}"[:200]
        return None


def fetch_usage(st):
    """Same call Clawdmeter makes. Returns the parsed usage or None (reason in st["usage_err"])."""
    st["usage_err"] = ""
    try:
        token = read_token()
        if not token:
            # Like Clawdmeter: let the CLI renew its own token (/usage is local, sends no prompt)
            subprocess.run([claude_cli(), "-p", "/usage"], capture_output=True, timeout=90,
                           creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
            token = read_token()
        if not token:
            st["usage_err"] = "no CLI login: run `claude` then /login once"
            return None  # Claude Code renews it itself; never refresh its token from here
        req = urllib.request.Request("https://api.anthropic.com/api/oauth/usage", headers={
            "Authorization": "Bearer " + token, "anthropic-beta": "oauth-2025-04-20",
            "User-Agent": "clawdwatch/1.0", "Accept": "application/json"})
        return parse_usage(json.loads(urllib.request.urlopen(req, timeout=10).read()))
    except urllib.error.HTTPError as e:
        if e.code == 429:  # rate limited: wait what the server asks, never less than Claude Code's own memory
            retry = e.headers.get("retry-after", "")
            st["usage_wait"] = int(time.time()) + max(THROTTLE_MIN_S, int(retry) if retry.isdigit() else 0)
        st["usage_err"] = f"HTTPError {e.code}"
        return None
    except Exception as e:
        st["usage_err"] = f"{type(e).__name__}: {getattr(e, 'code', '')} {e}"[:200]
        return None


def apply_event(st, ev):
    """Update state for one hook event; returns the phone alert text, or None."""
    name = ev.get("hook_event_name", "")
    if name == "UserPromptSubmit":
        st.update(busy=1, alert=0)
    elif name == "Stop":
        st["busy"] = 0
    elif name == "Notification":
        st["alert"] = 1
        return ev.get("message") or "Claude ha bisogno di te"
    elif name == "PreToolUse" and ev.get("tool_name") == "AskUserQuestion":
        st["alert"] = 1
        return "Claude ha una domanda per te"
    elif name == "PostToolUse":
        st["alert"] = 0  # a permission was answered and the tool ran
    return None


def hook():
    try:
        st = load_state()
        msg = apply_event(st, json.loads(sys.stdin.read() or "{}"))
        if time.time() - st.get("usage_at", 0) > USAGE_EVERY_S:
            st["usage_at"] = int(time.time())
            u = fetch_usage(st) if time.time() > st.get("usage_wait", 0) else None
            if u is None and time.time() < st.get("usage_wait", 0):
                u = probe(st)
            if u:  # a failed poll is never a 0 %: keep the last reading
                st["s"], st["sr"], st["w"], st["wr"] = u
        save_state(st)
        if msg:
            post(topic() + "-alert", msg, {"Title": "Claude", "Priority": "high", "Tags": "crab"})
        publish(st)
        save_state(st)
    except Exception:
        pass  # a hook must never disturb Claude Code


def edit_hooks(add):
    path = CLAUDE_DIR / "settings.json"
    cfg = json.loads(path.read_text()) if path.exists() else {}
    if path.exists():
        shutil.copy(path, path.with_suffix(".json.clawdwatch-bak"))
    exe = Path(sys.executable)
    py = exe.with_name("pythonw.exe") if exe.with_name("pythonw.exe").exists() else exe
    cmd = f'"{py.as_posix()}" "{(HOME / "clawd_bridge.py").as_posix()}" hook'
    hooks = cfg.setdefault("hooks", {})
    for event, matcher in HOOK_EVENTS:
        groups = [g for g in hooks.get(event, [])
                  if not any("clawd_bridge.py" in h.get("command", "") for h in g.get("hooks", []))]
        if add:
            g = {"hooks": [{"type": "command", "command": cmd, "timeout": 30, "async": True}]}
            if matcher:
                g["matcher"] = matcher
            groups.append(g)
        if groups:
            hooks[event] = groups
        else:
            hooks.pop(event, None)
    if not hooks:
        cfg.pop("hooks")
    path.write_text(json.dumps(cfg, indent=2))


def install():
    HOME.mkdir(parents=True, exist_ok=True)
    if Path(__file__).resolve() != (HOME / "clawd_bridge.py").resolve():
        shutil.copy(__file__, HOME / "clawd_bridge.py")
    edit_hooks(True)
    print(f"Installed in {HOME}\nHooks added to {CLAUDE_DIR / 'settings.json'} (backup: settings.json.clawdwatch-bak)"
          f"\nNext: `python {Path(__file__).name} pair` pairs the Android app"
          f"\nPhone alerts (optional): in the ntfy app subscribe to topic {topic()}-alert")


def uninstall():
    edit_hooks(False)
    print("Hooks removed.")


def test_alert():
    st = load_state()
    st["alert"] = 1
    post(topic() + "-alert", "Test: Clawd ti chiama!", {"Title": "Claude", "Priority": "high", "Tags": "crab"})
    publish(st, force=True)
    save_state(st)
    print("Sent. The watch face shows it within 5 minutes; your next prompt to Claude clears it.")


def pair():
    """QR code with a clawdmeter:// link: the phone's camera opens the app already paired."""
    t = topic()
    try:
        import qrcode  # optional: pip install qrcode
        sys.stdout.reconfigure(encoding="utf-8")
        q = qrcode.QRCode(border=2)
        q.add_data("clawdmeter://pair?topic=" + t)
        q.print_ascii(invert=True)
    except ImportError:
        print("(For a QR code: pip install qrcode, then run this again.)")
    print(f"\nScan it with the phone's camera, or type this code in the app:\n\n    {t}\n")
    print(f"Alerts with vibration (optional): in the ntfy app subscribe to {t}-alert")


def selftest():
    d = {"five_hour": {"utilization": 35.4, "resets_at": "2026-10-14T02:40:00.123+00:00"}, "seven_day": None}
    assert parse_usage(d) == (35, 1791945600, -1, 0), parse_usage(d)
    st = {"s": 1, "sr": 2, "w": 3, "wr": 4, "busy": 0, "alert": 0}
    assert apply_event(st, {"hook_event_name": "Notification", "message": "x"}) == "x" and st["alert"] == 1
    assert apply_event(st, {"hook_event_name": "UserPromptSubmit"}) is None and (st["alert"], st["busy"]) == (0, 1)
    assert apply_event(st, {"hook_event_name": "PreToolUse", "tool_name": "Bash"}) is None and st["alert"] == 0
    assert payload(st, now=1) == "1,2,3,4,1,0"
    assert payload(st, now=3) == "-1,0,3,4,1,0"  # the 5h window reset at 2: its 1 % is stale
    ev = {"type": "rate_limit_event", "rate_limit_info": {"unifiedWindows": {
        "five_hour": {"utilization": 0.32, "resetsAt": 1791945600}, "seven_day": {"utilization": 0.2, "resetsAt": 1792360800}}}}
    assert parse_probe("\n".join(["junk", json.dumps(ev), "{}"])) == (32, 1791945600, 20, 1792360800)
    assert parse_probe('{"type":"result"}') is None
    print("ok")


if __name__ == "__main__":
    {"hook": hook, "install": install, "uninstall": uninstall, "test-alert": test_alert,
     "selftest": selftest, "pair": pair, "topic": lambda: print(topic())}.get(sys.argv[1] if len(sys.argv) > 1 else "", lambda: print(__doc__))()
