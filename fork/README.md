# This fork

Changes on top of [starbrightlab/immortal](https://github.com/starbrightlab/immortal) for one Portal Mini.

- **Self-update** reads `fork/version.json`, never upstream's `version.json` in the repo root. Upstream
  merges change the root file freely and have no effect here. To offer the Portal an update, publish a
  release containing `immortal.apk`, then raise `versionCode` in `fork/version.json` to match it.
  Do not use `scripts/cut-release.sh`: it edits the root `version.json`.
- **Look** (`Skin.kt`, see [SKINS.md](SKINS.md)): Immortal settings offers Hub, this fork's, or Classic, which is
  upstream's home screen and photo frame, untouched. Everything upstream does is still here under either.
- **Home** is `launcher/hub/`. `HubScreenTest` draws each state to `app/build/hub-screens/`.
- **Apps** (`hub/AppsScreen.kt`) lists every app but those `Curation` hides or files under Settings. Press and hold to
  hide or remove one. Its Settings page is the one way on to Immortal's, Meta's and Android's own screens. A
  finished timer also rings in the hub's look.
- **Lights and plugs** on Home are Tuya devices, controlled over Wi-Fi with no other computer.
  `hub/TuyaProtocol.kt` is ported from TinyTuya; `tuya-vectors.json` holds messages recorded from it
  with a made-up key. Send the device list with `provisioning/push_devices.py`; it holds the local
  keys, so the app moves it into private storage and it must never be committed. The same script sends the
  Tuya sign-in if there is one, and the app then brings names, rooms and keys up to date every six
  hours, and at once when a device stops accepting its key (`hub/TuyaCloud.kt`). A device the Portal
  cannot reach over Wi-Fi is controlled through the account instead (`BackupLink`) until it is back in
  reach. Tuya limits requests, so such a device is read every ten minutes, and after each tap.
- **Calls**: Meta's apps refuse to be started by anyone else, so a favourite on Home asks "Video or Audio",
  then opens Meta's Home and presses the same person and the same choice there, through the accessibility
  service (`hub/Calls.kt`). A cover (`hub/CallCover.kt`) hides this until the call starts connecting. If
  Meta's card is not as expected, nothing is pressed and the cover lifts. Those screens are read only for
  the few seconds after a call button is tapped. "Add favourites" reads who they are; the names stay in
  the app's private storage.
- **After a call**, however it began, Home comes straight back, under the same cover. `AfterCall` goes by which app is
  in front and whether a call has the sound, and never reads the call screen.
- **Teams and Google Meet**, joined as a guest in the Portal's own web engine (`hub/MeetingActivity.kt`), which
  passes for desktop Chrome, as Meet offers Android only its app. `provisioning/send_meeting.py` sends a
  link, or a whole invitation, from a computer over Wi-Fi to `/remote/meeting`; run it once with `--pair` and the Portal
  plugged in. Its key opens meetings and nothing else, and only Teams and Meet links are taken. The last
  meeting stays on Home for 12 hours. Leaving the window ends the meeting, so the camera is never on unseen.
- **Photo frame controls** (`hub/PhotoControls.kt`): a tap shows the album and date, previous, pause, next, hide
  with undo, Back and Home, instead of leaving. The photo waits while they are up. Photos are hidden by their looks
  (`hub/Photos.kt`), as shared albums change their addresses. "Fit" without the blurred background puts whole photos on
  a mount, two together where there is room. `PhotoFrameController` is upstream's and still finds the photos.
- **Weather** (`hub/WeatherScreen.kt`) opens by tapping the weather on Home. Open-Meteo, Celsius, mph.
- **Screensaver** (`hub/Saver.kt`): four clocks over the photos, and a dim red one on black for the night hours or
  a dark room. They are drawn in the same layer as the controls, in place of upstream's faces, which Classic keeps. The
  Portal Mini's light sensor counts in whole lux and reads 0 or 1 in the dark.
  The small moon beside the date on Home opens the red clock within the night hours set in Screensaver (switched on
  or not) and the screensaver outside them; a tap hands back.
- **Settings** (`hub/SettingsRows.kt`, `hub/SaverSettings.kt`): `SpecRows` draws any `SettingsDomain` in the hub's
  design, so a setting added upstream turns up by itself. Upstream's own settings screens take their colours from
  `SettingsColours.kt`: the hub's under Hub, and what they always were under Classic.
- **Photo frame**: Meta's Home makes itself the screensaver when it opens; `SettingsGuard.watchScreensaver`
  takes it back at once.
- **Movement** is in `hub/HubMotion.kt` and follows Android's animation setting.
- **House** (`hub/HouseScreen.kt`) lists every device by room, with brightness and colour on press and hold,
  All off, and a button to sync with Tuya at once. Home shows every device not hidden there, those sent
  with `--home` first, and scrolls. Choices made on the Portal are kept when the list is sent again.
- **Floating Back and Home** is on by default here; on the `floating-nav-control` branch, meant for
  upstream, it is off.
- **Signing**: every build uses the key in `~/.immortal-signing/`, which is not in this repo. Without
  that key the Portal cannot be updated, only wiped and reinstalled.
- **Merging upstream**: `git fetch upstream && git merge upstream/main`.
- **Going back to upstream's own build** means uninstalling first, as it is signed with a different key, and so
  setting the Portal up again. Choosing Classic needs neither.
