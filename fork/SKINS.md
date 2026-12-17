# Skins

A skin is a whole look for the two things people see all day: Home, and the layer over the photo frame.
Settings, photo sources, the remote, the store and the fleet tools are shared, and so is everything stored.

**Built here** (`Skin.kt`, 60 lines):

- `Skin` has an id, a name, a `home(...)` that draws Home, and two switches: its own photo frame controls,
  and coming back after a call.
- `ClassicSkin` is Immortal as it has always been. `HubSkin` is this fork's, and the default here.
- "Look", in Immortal settings and on the phone remote, chooses between those listed in `Skins.all`.
- Settings that only the grid uses show only with Classic.

To add one: write a `Skin`, put it in its own package, and list it in `Skins.all`.

## Offering it upstream

Upstream has turned down a second home screen before (`docs/design/feature-integration.md`, "Why not
ForkHome"): too much code, and a copy of what was already there. So the hub would not be offered whole.
Each step stands alone, and stops being worth taking if the one before is not wanted.

1. **Something small and useful first**: the floating Back and Home control, on the `floating-nav-control`
   branch. Off by default.
2. **Ask**, in Discussions under Ideas, before writing more: would a `Skin` seam be welcome, with Classic
   the default and nothing else changed?
3. **The seam alone**: `Skin.kt`, the setting, and Classic. No visible change with one skin, so the setting
   stays hidden until there are two.
4. **The hub as the first extra skin**, only if asked for, and a part at a time: Home and Apps, then weather,
   then the photo controls.

## What the hub needs before anyone else could use it

- Temperatures, wind and clock that follow Immortal's settings. It is Celsius, mph and 24-hour now.
- Portal TV, which is driven by a remote: focus order, and a size for a screen across the room.
- Other sizes checked: Portal, Portal Go and Portal+.
- Tuya and Meta calls as optional parts, so that a home without them loses only those rows.
- Wording that can be translated, following upstream's move to `strings.xml`.
