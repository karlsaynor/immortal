/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val SCRIM = Color(0x8C000000)

data class HouseState(
    val light: Boolean,
    /** Null until the devices file has been looked for. */
    val devices: List<HubDevice>?,
    val network: Boolean = true,
    /** Null when there is no Tuya account to sync with. */
    val sync: SyncState? = null,
    val firstTime: Boolean = false,
)

data class HouseActions(
    val onBack: () -> Unit = {},
    val onDevice: (HubDevice) -> Unit = {},
    val onLevel: (HubDevice, Int) -> Unit = { _, _ -> },
    val onColour: (HubDevice, HubColour) -> Unit = { _, _ -> },
    val onHome: (HubDevice, Boolean) -> Unit = { _, _ -> },
    val onStaysOn: (HubDevice, Boolean) -> Unit = { _, _ -> },
    val onAllOff: (List<HubDevice>) -> Unit = {},
    val onSync: () -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onGotIt: () -> Unit = {},
)

/** What is open on the House screen. */
class HouseView(room: String? = null, device: String? = null, confirming: Boolean = false) {
  /** The chosen room's name, or null for all of them. */
  var room by mutableStateOf(room)
  /** The device whose sheet is open. */
  var device by mutableStateOf(device)
  var confirming by mutableStateOf(confirming)

  /** Closes a sheet if one is open. */
  fun back(): Boolean = (confirming || device != null).also { confirming = false; device = null }
}

/** Every light and plug by room. Stateless apart from [view]; [HubHome] feeds it. */
@Composable
fun HouseScreen(state: HouseState, actions: HouseActions, view: HouseView = remember { HouseView() }) {
  val colours = if (state.light) HubLight else HubDark
  BoxWithConstraints(Modifier.fillMaxSize().background(colours.surface)) {
    val wide = constraints.maxWidth > constraints.maxHeight
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides colours) {
          House(state, actions, view, wide)
          Sheets(state, actions, view, wide)
        }
  }
}

@Composable
private fun House(state: HouseState, actions: HouseActions, view: HouseView, wide: Boolean) {
  val devices = state.devices.orEmpty()
  val rooms = roomsOf(devices)
  val margin = if (wide) 56.dp else 52.dp
  Column(Modifier.fillMaxSize().padding(start = margin, top = 32.dp, end = margin)) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically) {
          Navigation(actions.onBack)
          Column(Modifier.weight(1f)) {
            Label("House", 48, 1.15f, spacing = -0.02f, modifier = Modifier.semantics { heading() })
            Label(
                when {
                  state.devices == null -> "One moment"
                  devices.isEmpty() -> "Nothing set up"
                  !state.network -> "Not connected"
                  else -> houseSummary(devices)
                },
                24,
                1.35f,
                colour = LocalHubColours.current.inkMuted,
                clip = true)
          }
          if (state.network && turnsOff(devices).isNotEmpty()) {
            Pill("All off", HubIcon.Power, "Turn everything off") { view.confirming = true }
          }
        }
    when {
      state.devices == null ->
          Notice(HubIcon.Bulb, "Looking for your devices…", "This takes a few seconds the first time.")
      devices.isEmpty() ->
          Notice(
              HubIcon.Bulb,
              "No devices yet",
              "Send your lights and plugs over from your computer to control them from here.")
      !state.network ->
          Notice(
              HubIcon.Offline,
              "Home network not found",
              "Lights and plugs will work again once the Portal is back on Wi-Fi.",
              LocalHubColours.current.offline) {
                Pill("Try again", HubIcon.Refresh, onPress = actions.onTryAgain)
              }
      else -> {
        if (rooms.size > 1) {
          val names = rooms.map { it.name }
          Tabs(
              listOf(ALL) + names,
              view.room?.takeIf { it in names } ?: ALL,
              margin) { view.room = it.takeIf { it != ALL } }
        }
        Swap(view.room, { it }) { room ->
          val these = rooms.filter { it.name == room }.ifEmpty { rooms }
          Rooms(these, rooms.size > these.size, state, actions, view, wide, margin)
        }
      }
    }
  }
}

/** Back and Home, here at the top in place of the floating control. From most screens both lead Home. */
@Composable
internal fun Navigation(onBack: () -> Unit, onHome: () -> Unit = onBack) {
  val c = LocalHubColours.current
  Row(
      Modifier.clip(CircleShape)
          .background(c.surfaceRaised)
          .border(2.dp, c.outline, CircleShape)
          .padding(4.dp)) {
        IconButton("Back", HubIcon.Back, 76.dp, onBack)
        IconButton("Home", HubIcon.Home, 76.dp, onHome)
      }
}

@Composable
internal fun IconButton(label: String, icon: HubIcon, size: Dp, onPress: () -> Unit) {
  Box(
      Modifier.size(size).press(CircleShape, onPress = onPress).semantics {
        contentDescription = label
      },
      contentAlignment = Alignment.Center) {
        HubGlyph(icon, 38.dp, 1.6f, LocalHubColours.current.ink)
      }
}

private const val ALL = "All"

@Composable
internal fun Tabs(names: List<String>, now: String, margin: Dp, onChoose: (String) -> Unit) {
  val c = LocalHubColours.current
  Box(Modifier.padding(top = 8.dp)) {
    Row(
        Modifier.bleed(margin)
            .springy(Orientation.Horizontal)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(32.dp)) {
          names.forEach { name ->
            val chosen = name == now
            Box(
                Modifier.height(72.dp)
                    .widthIn(min = 72.dp)
                    .width(IntrinsicSize.Max)
                    .press(RoundedCornerShape(12.dp), Role.Tab) { onChoose(name) }
                    .semantics { selected = chosen },
                contentAlignment = Alignment.Center) {
                  Label(
                      name,
                      26,
                      1.2f,
                      if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                      if (chosen) c.ink else c.inkMuted)
                  if (chosen)
                      Box(
                          Modifier.align(Alignment.BottomCenter)
                              .fillMaxWidth()
                              .height(5.dp)
                              .background(c.ink, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
                }
          }
        }
    Box(Modifier.align(Alignment.BottomCenter)) { Line() }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Rooms(
    rooms: List<HubRoom>,
    one: Boolean,
    state: HouseState,
    actions: HouseActions,
    view: HouseView,
    wide: Boolean,
    margin: Dp,
) {
  val scroll = rememberScrollState()
  Column(
      Modifier.bleed(margin)
          .fillMaxSize()
          .fadingTop(scroll, 40.dp)
          .springy(Orientation.Vertical)
          .verticalScroll(scroll)
          .padding(
              start = margin, top = if (wide) 16.dp else 12.dp, end = margin, bottom = 40.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(48.dp),
            verticalArrangement = Arrangement.spacedBy(if (wide) 28.dp else 22.dp)) {
          rooms.forEach { Room(it, large = one && it.devices.size <= 6, actions, view, wide) }
        }
        state.sync?.let { Sync(it, wide, actions.onSync) }
      }
}

@Composable
private fun Room(
    room: HubRoom,
    large: Boolean,
    actions: HouseActions,
    view: HouseView,
    wide: Boolean,
) {
  val column = if (wide) 194.dp else 174.dp
  val columns = if (wide) 6 else 4
  Column(Modifier.width(IntrinsicSize.Max)) {
    Row(
        Modifier.height(72.dp).padding(end = 24.dp),
        verticalAlignment = Alignment.CenterVertically) {
          Label(
              room.name,
              30,
              1.2f,
              FontWeight.SemiBold,
              modifier = Modifier.semantics { heading() })
          // One device on its own is as easily tapped itself.
          val off = turnsOff(room.devices)
          if (off.isNotEmpty() && room.devices.size > 1) {
            Pill(
                "All off",
                HubIcon.Power,
                "Turn off everything in ${room.name}",
                PillStyle.Plain) {
                  actions.onAllOff(off)
                }
          }
        }
    Column(
        // Lines the first dial's face up with the room's name.
        Modifier.offset(x = if (large) (-24).dp else if (wide) (-33).dp else (-30).dp)
            .width(column * minOf(room.devices.size, columns)),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
          room.devices.chunked(columns).forEach { row ->
            Row {
              row.forEach { d ->
                Box(Modifier.width(column)) {
                  Dial(
                      d,
                      face = if (large) 132.dp else 114.dp,
                      glyph = if (large) 63.dp else 55.dp,
                      modifier = Modifier.width(if (wide) 181.dp else 174.dp),
                      gap = if (large) 10.dp else 8.dp,
                      text = d.fullName,
                      lines = 3,
                      onHold = { view.device = d.id }) {
                        actions.onDevice(d)
                      }
                }
              }
            }
          }
        }
  }
}

@Composable
private fun Sync(sync: SyncState, wide: Boolean, onSync: () -> Unit) {
  val busy = sync == SyncState.Busy
  val news =
      when (sync) {
        SyncState.Ready -> "Brings over new devices, names and rooms from the Smart Life app"
        SyncState.Busy -> "Asking Tuya…"
        is SyncState.Done ->
            when (sync.changes) {
              0 -> "Everything is up to date"
              1 -> "Updated 1 device"
              else -> "Updated ${sync.changes} devices"
            }
        SyncState.Failed -> "Tuya could not be reached. Your lights still work."
      }
  Row(
      Modifier.fillMaxWidth().padding(top = 40.dp),
      horizontalArrangement = Arrangement.spacedBy(24.dp),
      verticalAlignment = Alignment.CenterVertically) {
        Pill(if (busy) "Syncing…" else "Sync with Tuya", HubIcon.Refresh) { if (!busy) onSync() }
        Words(
            news,
            if (wide) 24 else 22,
            if (sync == SyncState.Failed) LocalHubColours.current.offline
            else LocalHubColours.current.inkMuted,
            Modifier.weight(1f))
      }
}

/** Text that may take several lines. */
@Composable
internal fun Words(
    text: String,
    size: Int,
    colour: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Start,
    lines: Int = Int.MAX_VALUE,
    lineHeight: Float = 1.35f,
) {
  Text(
      text,
      modifier,
      color = colour,
      textAlign = align,
      maxLines = lines,
      overflow = TextOverflow.Ellipsis,
      style =
          TextStyle(
              fontFamily = Figtree,
              fontSize = size.sp,
              lineHeight = (size * lineHeight).sp,
              fontWeight = weight,
              platformStyle = PlatformTextStyle(includeFontPadding = false)))
}

@Composable
private fun Notice(
    icon: HubIcon,
    title: String,
    detail: String,
    colour: Color = LocalHubColours.current.ink,
    button: (@Composable () -> Unit)? = null,
) {
  val c = LocalHubColours.current
  Box(Modifier.fillMaxSize().padding(bottom = 88.dp), contentAlignment = Alignment.Center) {
    Column(
        Modifier.width(520.dp)
            .background(c.surfaceRaised, RoundedCornerShape(28.dp))
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
          HubGlyph(icon, 63.dp, 1.4f, colour)
          Words(title, 30, c.ink, weight = FontWeight.SemiBold, align = TextAlign.Center)
          Words(detail, 24, c.inkMuted, align = TextAlign.Center)
          if (button != null) Box(Modifier.padding(top = 12.dp)) { button() }
        }
  }
}

// --- sheets --------------------------------------------------------------------

@Composable
private fun Sheets(state: HouseState, actions: HouseActions, view: HouseView, wide: Boolean) {
  val devices = state.devices.orEmpty()
  val device = devices.firstOrNull { it.id == view.device }
  val open =
      when {
        device != null -> Open.Device(device)
        view.confirming && turnsOff(devices).isNotEmpty() -> Open.AllOff(devices)
        state.firstTime && devices.isNotEmpty() -> Open.FirstTime
        else -> null
      }
  // Holds on to what a closing sheet was showing until it has gone.
  AnimatedContent(
      open,
      Modifier.fillMaxSize(),
      transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) using null },
      label = "sheet",
      contentKey = { if (it is Open.Device) it.device.id else it?.javaClass }) { sheet ->
        when (sheet) {
          null -> Box(Modifier.fillMaxSize())
          is Open.Device ->
              Sheet(side = wide, onClose = { view.back() }) {
                Detail(sheet.device, actions) { view.back() }
              }
          is Open.AllOff ->
              Sheet(onClose = { view.back() }) {
                AllOff(sheet.devices, onClose = { view.back() }) {
                  view.back()
                  actions.onAllOff(turnsOff(sheet.devices))
                }
              }
          Open.FirstTime -> Sheet(onClose = actions.onGotIt) { FirstTime(actions.onGotIt) }
        }
      }
}

private sealed interface Open {
  class Device(val device: HubDevice) : Open

  class AllOff(val devices: List<HubDevice>) : Open

  object FirstTime : Open
}

/** A panel over the screen, from the right when [side] and otherwise from the bottom. */
@Composable
internal fun AnimatedVisibilityScope.Sheet(
    side: Boolean = false,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
  val c = LocalHubColours.current
  Box(
      Modifier.fillMaxSize()
          .background(SCRIM)
          .pointerInput(onClose) {
            awaitEachGesture {
              awaitFirstDown()
              if (awaitPointerEvent().changes.all { !it.pressed }) onClose()
            }
          },
      contentAlignment = if (side) Alignment.CenterEnd else Alignment.BottomCenter) {
        val shape =
            if (side) RoundedCornerShape(topStart = 40.dp, bottomStart = 40.dp)
            else RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp)
        Box(
            (if (side)
                    Modifier.animateEnterExit(
                            slideInHorizontally(spring(0.9f, 500f)) { it },
                            slideOutHorizontally(tween(220)) { it })
                        .width(560.dp)
                        .fillMaxHeight()
                else
                    Modifier.animateEnterExit(
                            slideInVertically(spring(0.9f, 500f)) { it },
                            slideOutVertically(tween(220)) { it })
                        .widthIn(max = 800.dp)
                        .fillMaxWidth())
                // Touches here are not for the scrim behind.
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
                .background(c.surfaceRaised, shape)
                .padding(start = 40.dp, top = 32.dp, end = 40.dp, bottom = 40.dp)) {
              content()
            }
      }
}

@Composable
private fun Detail(d: HubDevice, actions: HouseActions, onClose: () -> Unit) {
  val c = LocalHubColours.current
  val offline = d.state == DeviceState.OFFLINE
  val known = d.state == DeviceState.ON || d.state == DeviceState.OFF
  Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Words(d.fullName, 30, c.ink, Modifier.semantics { heading() }, FontWeight.SemiBold)
            val way = if (d.away && known) ", through the internet" else ""
            Label(d.label + way, 24, 1.35f, colour = if (offline) c.offline else c.inkMuted)
          }
          if (known) Toggle(d.state == DeviceState.ON, d.fullName) { actions.onDevice(d) }
          IconButton("Close", HubIcon.Close, 72.dp, onClose)
        }
    if (offline) {
      Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Words(
            "The Portal can’t reach it. If it has power, unplug it for ten seconds and plug it back in.",
            24,
            c.inkMuted)
        Pill("Try again", HubIcon.Refresh) { actions.onDevice(d) }
      }
    }
    if (known && d.canDim) Slider("Brightness", HubIcon.Brightness, d.level ?: 100) { actions.onLevel(d, it) }
    if (known && d.canColour) Colours(d.colour) { actions.onColour(d, it) }
    Column {
      Choice("Show on Home", HubIcon.Home, !d.hidden) { actions.onHome(d, d.hidden) }
      Choice("Turn off with All off", HubIcon.Power, !d.staysOn) {
        actions.onStaysOn(d, !d.staysOn)
      }
    }
  }
}

@Composable
private fun Toggle(on: Boolean, label: String, onPress: () -> Unit) {
  Box(
      Modifier.size(104.dp, 72.dp).press(CircleShape, Role.Switch, onPress = onPress).semantics {
        contentDescription = label
        stateDescription = if (on) "On" else "Off"
      },
      contentAlignment = Alignment.Center) {
        Switch(on)
      }
}

@Composable
internal fun Switch(on: Boolean) {
  val c = LocalHubColours.current
  val along by animateDpAsState(if (on) 48.dp else 0.dp, spring(0.7f, 700f), label = "switch")
  val fill by animateColorAsState(if (on) c.accent else c.control, tween(200), label = "switch")
  Box(
      Modifier.size(104.dp, 56.dp)
          .background(fill, CircleShape)
          .border(3.dp, if (on) c.accent else c.outline, CircleShape)
          .padding(10.dp)) {
        Box(
            Modifier.offset(x = along)
                .size(36.dp)
                .background(if (on) c.onAccent else c.ink, CircleShape),
            contentAlignment = Alignment.Center) {
              if (on) HubGlyph(HubIcon.Check, 24.dp, 2.4f, c.accent)
            }
      }
}

@Composable
internal fun Choice(
    text: String,
    icon: HubIcon?,
    on: Boolean,
    detail: String? = null,
    onPress: () -> Unit,
) {
  Column(
      Modifier.press(RoundedCornerShape(12.dp), Role.Switch, onPress = onPress).semantics(
          mergeDescendants = true) {
            stateDescription = if (on) "On" else "Off"
          }) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 104.dp).padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically) {
              icon?.let { HubGlyph(it, 40.dp, 1.5f, LocalHubColours.current.ink) }
              Column(Modifier.weight(1f)) {
                Words(text, 26, LocalHubColours.current.ink, weight = FontWeight.Medium)
                detail?.let { Words(it, 22, LocalHubColours.current.inkMuted) }
              }
              Switch(on)
            }
        Line()
      }
}

@Composable
internal fun Slider(name: String, icon: HubIcon, level: Int, onLevel: (Int) -> Unit) {
  val c = LocalHubColours.current
  val latest by rememberUpdatedState(onLevel)
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Label(name, 26, 1.2f, FontWeight.Medium)
      Label("$level%", 26, 1.2f, colour = c.inkMuted)
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .height(84.dp)
            .clip(CircleShape)
            .background(c.control)
            .border(2.dp, c.outline, CircleShape)
            .semantics {
              contentDescription = name
              progressBarRangeInfo = ProgressBarRangeInfo(level.toFloat(), 1f..100f)
              setProgress { latest(it.roundToInt().coerceIn(1, 100)); true }
            }
            .pointerInput(Unit) {
              val least = 80.dp.toPx()
              var sent = 0
              fun at(x: Float) {
                // The finger holds the thumb, which sits a little in from the end of the fill.
                val along = (x + 25.dp.toPx() - least) / (size.width - least)
                val now = (along * 100).roundToInt().coerceIn(1, 100)
                if (now != sent) latest(now)
                sent = now
              }
              awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                sent = 0
                at(down.position.x)
                horizontalDrag(down.id) {
                  it.consume()
                  at(it.position.x)
                }
              }
            }) {
          Box(
              Modifier.fillMaxHeight()
                  .width(80.dp + (maxWidth - 80.dp) * (level / 100f))
                  .background(c.accent, CircleShape)) {
                Box(Modifier.align(Alignment.CenterStart).padding(start = 22.dp)) {
                  HubGlyph(icon, 34.dp, 1.6f, c.onAccent)
                }
                Box(
                    Modifier.align(Alignment.CenterEnd)
                        .padding(end = 22.dp)
                        .size(6.dp, 36.dp)
                        .background(c.onAccent, CircleShape))
              }
        }
  }
}

@Composable
private fun Colours(now: HubColour?, onColour: (HubColour) -> Unit) {
  val c = LocalHubColours.current
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Label("Colour", 26, 1.2f, FontWeight.Medium)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      HubColour.entries.forEach { colour ->
        val chosen = colour == now
        Column(
            Modifier.width(84.dp)
                .press(RoundedCornerShape(20.dp), Role.RadioButton) { onColour(colour) }
                .semantics(mergeDescendants = true) { selected = chosen },
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
              Box(
                  Modifier.size(76.dp)
                      .border(3.dp, if (chosen) c.ink else Color.Transparent, CircleShape)
                      .padding(8.dp)
                      .background(Color(0xFF000000 or colour.rgb.toLong()), CircleShape)
                      .border(2.dp, c.outline, CircleShape),
                  contentAlignment = Alignment.Center) {
                    if (chosen)
                        Box(
                            Modifier.size(36.dp).background(c.surfaceRaised, CircleShape),
                            contentAlignment = Alignment.Center) {
                              HubGlyph(HubIcon.Check, 24.dp, 2.4f, c.ink)
                            }
                  }
              Label(
                  colour.label,
                  21,
                  1.25f,
                  if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                  if (chosen) c.ink else c.inkMuted)
            }
      }
    }
  }
}

/** "a", "a and b" or "a, b and c". */
private fun List<String>.spoken() =
    if (size < 2) joinToString("") else dropLast(1).joinToString(", ") + " and " + last()

internal fun allOffWords(devices: List<HubDevice>): String {
  val off = turnsOff(devices).size
  val stay = devices.filter { it.state == DeviceState.ON && it.staysOn }.map { it.name }
  return "$off ${if (off == 1) "device" else "devices"} will turn off." +
      if (stay.isEmpty()) "" else " ${stay.spoken()} ${if (stay.size == 1) "stays" else "stay"} on."
}

@Composable
private fun AllOff(devices: List<HubDevice>, onClose: () -> Unit, onConfirm: () -> Unit) {
  val c = LocalHubColours.current
  Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Words(
          "Turn everything off?", 30, c.ink, Modifier.semantics { heading() }, FontWeight.SemiBold)
      Words(allOffWords(devices), 24, c.inkMuted)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Pill("All off", HubIcon.Power, style = PillStyle.Primary, onPress = onConfirm)
      Pill("Not now", null, style = PillStyle.Plain, onPress = onClose)
    }
  }
}

@Composable
private fun FirstTime(onClose: () -> Unit) {
  val c = LocalHubColours.current
  Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
    Words("Your lights and plugs", 30, c.ink, Modifier.semantics { heading() }, FontWeight.SemiBold)
    listOf("Tap" to "Turns it on or off", "Press and hold" to "Brightness, colour and more")
        .forEachIndexed { i, (how, what) ->
          Row(
              horizontalArrangement = Arrangement.spacedBy(24.dp),
              verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(88.dp)
                        .background(if (i == 0) c.accent else c.control, CircleShape),
                    contentAlignment = Alignment.Center) {
                      HubGlyph(
                          if (i == 0) HubIcon.Bulb else HubIcon.Brightness,
                          44.dp,
                          1.5f,
                          if (i == 0) c.onAccent else c.ink)
                    }
                Column {
                  Label(how, 26, 1.35f, FontWeight.Medium)
                  Label(what, 24, 1.35f, colour = c.inkMuted)
                }
              }
        }
    Pill("Got it", HubIcon.Check, style = PillStyle.Primary, onPress = onClose)
  }
}
