#!/usr/bin/env python3
"""Send your Tuya lights and plugs to the Portal's home screen, over USB.

  ./push_devices.py ~/path/to/devices.json --home "Desk lamps" "Corner lamp" "Fairy tree & Shelf lamp=Fairy tree"

devices.json is the file `python -m tinytuya wizard` writes (devices.example.json shows the parts
used). --home says which devices come first on Home, in order; the rest follow, and Home scrolls. Add
=Short name where the full one is too long. What was chosen on the Portal itself is kept. The file holds each device's local key, so it goes straight to the Portal, which moves it into
Immortal's private storage. Nothing is written on this computer, and keys are never printed.

If tinytuya.json, the wizard's Tuya sign-in, is in the same folder it is sent too. With it the Portal
keeps names, rooms and keys up to date by itself, and adds devices set up in the phone app since.
Leave it out with --no-account.
"""
import argparse
import json
import shutil
import subprocess
import sys
from pathlib import Path

PKG = "com.immortal.launcher"
FOLDER = f"/sdcard/Android/data/{PKG}/files"
ACCOUNT = ("apiRegion", "apiKey", "apiSecret", "apiDeviceID")
KEEP = ("id", "name", "key", "ip", "version", "room", "category", "icon")
CODES = ("switch", "switch_1", "switch_led", "work_mode", "bright_value", "bright_value_v2",
         "temp_value", "temp_value_v2", "colour_data", "colour_data_v2")


def prepare(devices, home):
    """Only what the Portal needs, with the chosen devices numbered for Home."""
    chosen = {}
    for place, choice in enumerate(home, 1):
        name, _, short = choice.partition("=")
        hits = [d for d in devices if d["name"].casefold() == name.strip().casefold()]
        if len(hits) != 1:
            sys.exit(f"'{name}' should match exactly one device. Yours are: " + ", ".join(d["name"] for d in devices))
        chosen[hits[0]["id"]] = (place, short.strip())
    out = []
    for d in devices:
        slim = {k: d[k] for k in KEEP if d.get(k)}
        slim["mapping"] = {dp: m for dp, m in (d.get("mapping") or {}).items() if m.get("code") in CODES}
        place, short = chosen.get(d["id"], (0, ""))
        if place:
            slim["home"] = place
        if short:
            slim["short_name"] = short
        out.append(slim)
    return out


def send(adb, name, data):
    subprocess.run([adb, "shell", f"mkdir -p {FOLDER} && cat > {FOLDER}/{name}"],
                   input=json.dumps(data, ensure_ascii=False).encode(), check=True)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("devices", type=Path)
    p.add_argument("--home", nargs="+", default=[], metavar="NAME[=SHORT]")
    p.add_argument("--no-account", action="store_true")
    a = p.parse_args()
    adb = shutil.which("adb") or sys.exit("adb is not installed")
    slim = prepare(json.loads(a.devices.read_text()), a.home)
    account = a.devices.with_name("tinytuya.json")
    with_account = account.exists() and not a.no_account
    if with_account:
        saved = json.loads(account.read_text())
        send(adb, "hub-cloud.json", {k: saved[k] for k in ACCOUNT if k in saved})
    send(adb, "hub-devices.json", slim)
    subprocess.run([adb, "shell", "am", "start", "-n", f"{PKG}/.HomeActivity"], check=True, capture_output=True)
    print(f"Sent {len(slim)} devices, {len(a.home)} of them first on Home" + (", and the Tuya sign-in" if with_account else ""))


if __name__ == "__main__":
    main()
