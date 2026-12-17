# This fork

Changes on top of [starbrightlab/immortal](https://github.com/starbrightlab/immortal) for one Portal Mini.

- **Self-update** reads `fork/version.json`, never upstream's `version.json` in the repo root. Upstream
  merges change the root file freely and have no effect here. To offer the Portal an update, publish a
  release containing `immortal.apk`, then raise `versionCode` in `fork/version.json` to match it.
  Do not use `scripts/cut-release.sh`: it edits the root `version.json`.
- **Home** is `launcher/hub/`, shown by `HomeActivity` in front of upstream's grid, which is untouched
  and opens from "Apps". `HubScreenTest` draws each state to `app/build/hub-screens/`.
- **Lights and plugs** on Home are Tuya devices, controlled over Wi-Fi with no cloud and no other computer.
  `hub/TuyaProtocol.kt` is ported from TinyTuya; `tuya-vectors.json` holds messages recorded from it
  with a made-up key. Send the device list with `provisioning/push_devices.py`; it holds the local
  keys, so the app moves it into private storage and it must never be committed. The same script sends the
  Tuya sign-in if there is one, and the app then brings names, rooms and keys up to date every six
  hours, and at once when a device stops accepting its key (`hub/TuyaCloud.kt`). Switching devices
  never goes through the account.
- **House** (`hub/HouseScreen.kt`) lists every device by room, with brightness and colour on press and hold,
  All off, and a button to sync with Tuya at once. Home shows every device not hidden there, those sent
  with `--home` first, and scrolls. Choices made on the Portal are kept when the list is sent again.
- **Floating Back and Home** is on by default here; on the `floating-nav-control` branch, meant for
  upstream, it is off.
- **Signing**: every build uses the key in `~/.immortal-signing/`, which is not in this repo. Without
  that key the Portal cannot be updated, only wiped and reinstalled.
- **Merging upstream**: `git fetch upstream && git merge upstream/main`.
