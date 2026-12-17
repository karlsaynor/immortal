#!/usr/bin/env python3
"""Open a Teams or Google Meet meeting on the Portal, over Wi-Fi.

  ./send_meeting.py                 the link, or the invitation holding it, that you last copied
  ./send_meeting.py "https://…"     a link
  ./send_meeting.py --later         put it on the Portal's Home without opening it
  ./send_meeting.py --pair          once, with the Portal plugged in: give it this computer's key

The key can open meetings on the Portal and do nothing else. It is kept in ~/.immortal-portal.json,
readable only by you, and is never printed. Pair again if the Portal's address changes.
"""
import argparse
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

SAVED = Path.home() / ".immortal-portal.json"
PORT = 8723
FOLDER = "/sdcard/Android/data/com.immortal.launcher/files"
REASONS = {
    "not_a_meeting_link": "There’s no Teams or Google Meet link in what you copied.",
    "unauthorized": "The Portal didn’t recognise this computer. Plug it in and pair again.",
}


def address(routes):
    """The Portal's own address on the home network, from `ip -4 addr show wlan0`."""
    found = re.search(r"inet (\d+\.\d+\.\d+\.\d+)/", routes)
    return found and found[1]


def pair():
    adb = shutil.which("adb", path=os.environ.get("PATH", "") + ":/opt/homebrew/bin:/usr/local/bin")
    if not adb:
        sys.exit("adb is not installed")

    def ask(*words, **more):
        return subprocess.run([adb, "shell", *words], capture_output=True, text=True, timeout=20, **more)

    host = address(ask("ip", "-4", "addr", "show", "wlan0").stdout)
    if not host:
        sys.exit("Couldn’t pair. Check that the Portal is plugged in and on Wi-Fi.")
    key = secrets.token_hex(32)
    if ask(f"cat > {FOLDER}/hub-meeting-key", input=key).returncode:
        sys.exit("Couldn’t pair. Is Immortal installed on the Portal?")
    handle = os.open(SAVED, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(handle, "w") as f:
        json.dump({"host": host, "port": PORT, "token": key}, f)
    os.chmod(SAVED, 0o600)
    print("Paired with the Portal")


def send(portal, text, later=False):
    """What to tell the person, and whether it worked."""
    ask = urllib.request.Request(
        f"http://{portal['host']}:{portal['port']}/remote/meeting",
        json.dumps({"text": text, "later": later}).encode(),
        {"Authorization": f"Bearer {portal['token']}", "Content-Type": "application/json"})
    direct = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        with direct.open(ask, timeout=8) as got:
            service = json.load(got)["service"]
    except urllib.error.HTTPError as e:
        try:
            reason = json.load(e).get("error", "")
        except ValueError:
            reason = ""
        return REASONS.get(reason, "The Portal couldn’t open that meeting."), False
    except OSError:
        return "Couldn’t reach the Portal. Check that it’s on and on the same Wi-Fi.", False
    return f"{service} meeting " + ("is on the Portal’s Home" if later else "is opening on the Portal"), True


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("link", nargs="?")
    p.add_argument("--later", action="store_true")
    p.add_argument("--pair", action="store_true")
    a = p.parse_args()
    if a.pair:
        return pair()
    if not SAVED.exists():
        sys.exit("This computer isn’t paired with the Portal yet. Plug it in and run this with --pair.")
    text = a.link or subprocess.run(["pbpaste"], capture_output=True).stdout.decode("utf-8", "replace")
    words, worked = send(json.loads(SAVED.read_text()), text[:20000], a.later)
    print(words)
    sys.exit(0 if worked else 1)


if __name__ == "__main__":
    main()
