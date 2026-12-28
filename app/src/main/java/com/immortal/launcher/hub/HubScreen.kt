/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** What the music player on Home shows. */
data class PlayerView(
    val title: String,
    val artist: String,
    val source: String,
    val playing: Boolean,
    val progress: Float,
    val art: ImageBitmap?,
)

data class HubState(
    val clock: ClockText,
    val light: Boolean,
    val weather: HubWeather? = null,
    val player: PlayerView? = null,
    /** Null until the devices file has been looked for. */
    val devices: List<HubDevice>? = emptyList(),
    /** How the whole house stands, on the button that opens it. Null with nothing to open. */
    val house: String? = null,
    /** Favourites to call in one tap. Null where calls cannot be made this way. */
    val people: List<HubPerson>? = null,
    /** Whose meeting can be joined, Teams or Meet, from a link sent today. */
    val meeting: String? = null,
    /** Who is about to be called, while asking whether by video. */
    val calling: HubPerson? = null,
)

data class HubActions(
    val onCall: () -> Unit = {},
    val onPerson: (HubPerson) -> Unit = {},
    val onRing: (HubPerson, CallWay) -> Unit = { _, _ -> },
    val onNotRinging: () -> Unit = {},
    /** Asks Meta's Home who the favourites are. */
    val onFindPeople: () -> Unit = {},
    val onMeeting: () -> Unit = {},
    val onWeather: () -> Unit = {},
    /** The month, from the time or the date. */
    val onCalendar: () -> Unit = {},
    /** What holding the time does, which nothing on the screen gives away. */
    val onSecret: () -> Unit = {},
    val onApps: () -> Unit = {},
    /** Straight to the dim red night clock, for a dark bedroom. */
    val onNight: () -> Unit = {},
    val onDevice: (HubDevice) -> Unit = {},
    val onDeviceHeld: (HubDevice) -> Unit = {},
    val onHouse: () -> Unit = {},
    val onPlayPause: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
)

/**
 * The hub's home screen: clock, weather, music, devices, calls and the way to every app. Stateless;
 * [HubHome] feeds it. Sizes are the design's own pixels, scaled to the panel, and deliberately
 * ignore the system font size so the composition holds.
 */
@Composable
fun HubScreen(state: HubState, actions: HubActions) {
  val colours = if (state.light) HubLight else HubDark
  BoxWithConstraints(Modifier.fillMaxSize().background(colours.surface)) {
    val wide = constraints.maxWidth > constraints.maxHeight
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides colours) {
          if (wide) Landscape(state, actions) else Portrait(state, actions)
          Calling(state.calling, actions)
        }
  }
}

@Composable
private fun Landscape(state: HubState, actions: HubActions) {
  Column(
      Modifier.fillMaxSize().padding(start = 56.dp, top = 44.dp, end = 56.dp, bottom = 38.dp),
      verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          val c = state.clock
          // The time and the date open the month; the moon beside the date keeps its own press.
          Column(
              Modifier.press(onHold = actions.onSecret, onPress = actions.onCalendar).semantics {
                contentDescription = "${c.hour}:${c.minute}, ${c.day} ${c.date}. Open the calendar"
              },
              verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Label("${c.hour}:${c.minute}", 250, 0.8f, FontWeight.Light, spacing = -0.05f, modifier = Modifier.offset(x = (-12).dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
              Label("${c.day} ${c.date}", 40, 1.2f)
              Moon(actions.onNight)
            }
          }
          Swap(state.player, { it != null }, Alignment.TopEnd) { player ->
            if (player != null) {
              Column(Modifier.width(540.dp)) {
                state.weather?.let {
                  WeatherRow(it, actions.onWeather)
                  Spacer(Modifier.height(42.dp))
                }
                Player(player, actions, artSize = 160.dp, row = false)
              }
            } else {
              state.weather?.let {
                WeatherColumn(
                    it, icon = 104.dp, temp = 148, condition = 32, range = 26, gap = 14.dp, actions.onWeather)
              }
            }
          }
        }
        // The controls sit down with the calls, leaving open space under the time and the music.
        // Small enough to leave those room; still a full 96 to press.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(22.dp)) {
          Devices(
              state.devices, actions, rows = 1, columns = 7, margin = 56.dp, face = 96.dp, glyph = 44.dp,
              name = 22, state = 19)
          Line()
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.people.isNullOrEmpty()) Pill("Call", HubIcon.Phone, onPress = actions.onCall)
            else CallAnyone(actions.onCall)
            state.meeting?.let {
              Pill(it, HubIcon.Video, "Join the $it meeting", onPress = actions.onMeeting)
            }
            People(state.people, actions, 26.dp, Modifier.weight(1f)) { p, onPress ->
              if (p != null) PersonName(p, onPress) else MorePeople(state.people.isNullOrEmpty(), onPress)
            }
            state.house?.let { Pill(it, HubIcon.Home, "All devices, $it", onPress = actions.onHouse) }
            Pill("Apps", HubIcon.Apps, onPress = actions.onApps)
          }
        }
      }
}

@Composable
private fun Portrait(state: HubState, actions: HubActions) {
  Column(
      Modifier.fillMaxSize().padding(start = 52.dp, top = 52.dp, end = 52.dp, bottom = 40.dp),
      verticalArrangement = Arrangement.SpaceBetween) {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.SpaceBetween) {
              Column(
                  Modifier.offset(x = (-10).dp).press(onHold = actions.onSecret, onPress = actions.onCalendar).semantics {
                    contentDescription =
                        "${state.clock.hour}:${state.clock.minute}, ${state.clock.day} ${state.clock.date}. Open the calendar"
                  },
                  verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Label(state.clock.hour, 248, 0.8f, FontWeight.Light, spacing = -0.05f)
                    Label(state.clock.minute, 248, 0.8f, FontWeight.Light, spacing = -0.05f)
                  }
              Column(
                  Modifier.fillMaxHeight(),
                  verticalArrangement = Arrangement.SpaceBetween,
                  horizontalAlignment = Alignment.End) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                      Moon(actions.onNight)
                      Column(
                          Modifier.press(onPress = actions.onCalendar).semantics { contentDescription = "Calendar" },
                          horizontalAlignment = Alignment.End) {
                        Label(state.clock.day, 38, 1.2f)
                        Label(state.clock.date, 38, 1.2f)
                      }
                    }
                    state.weather?.let {
                      WeatherColumn(
                          it, icon = 100.dp, temp = 140, condition = 31, range = 25, gap = 6.dp, actions.onWeather)
                    }
                  }
            }
        state.player?.let { Player(it, actions, artSize = 132.dp, row = true) }
        Devices(state.devices, actions, rows = 2, columns = 3, margin = 52.dp, face = 114.dp, glyph = 54.dp)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(26.dp)) {
          Line()
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (state.people.isNullOrEmpty()) Shortcut("Call", HubIcon.Phone, actions.onCall)
            state.meeting?.let {
              Shortcut(it, HubIcon.Video, actions.onMeeting, "Join the $it meeting")
            }
            People(state.people, actions, 12.dp, Modifier.weight(1f)) { p, onPress ->
              if (p != null) PersonShortcut(p, onPress)
              else if (!state.people.isNullOrEmpty())
                  Shortcut("Others", HubIcon.Phone, actions.onCall, "Call someone else")
              if (p == null)
                  Shortcut(
                      if (state.people.isNullOrEmpty()) "Add favourites" else "Update",
                      HubIcon.AddPerson,
                      onPress,
                      "Update favourites".takeUnless { state.people.isNullOrEmpty() })
            }
            state.house?.let { Shortcut(it, HubIcon.Home, actions.onHouse, "All devices, $it") }
            Shortcut("Apps", HubIcon.Apps, actions.onApps)
          }
        }
      }
}

// --- pieces ------------------------------------------------------------------

@Composable
internal fun Label(
    text: String,
    size: Int,
    lineHeight: Float,
    weight: FontWeight = FontWeight.Normal,
    colour: Color = LocalHubColours.current.ink,
    spacing: Float = 0f,
    clip: Boolean = false,
    modifier: Modifier = Modifier,
) {
  Text(
      text,
      modifier = modifier.lineBox(size * lineHeight),
      color = colour,
      maxLines = 1,
      softWrap = false,
      overflow = if (clip) TextOverflow.Ellipsis else TextOverflow.Visible,
      style =
          TextStyle(
              fontFamily = Figtree,
              fontSize = size.sp,
              fontWeight = weight,
              letterSpacing = spacing.em,
              platformStyle = PlatformTextStyle(includeFontPadding = false)))
}

/**
 * Gives one line of text exactly the height the design does. Android never makes a line shorter than
 * the font's own box, which would push the rest of the screen down around the large numerals.
 */
private fun Modifier.lineBox(height: Float): Modifier = layout { measurable, constraints ->
  val text = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
  val h = height.dp.roundToPx()
  layout(text.width, h) { text.place(0, (h - text.height) / 2) }
}

/** Shrinks content that would be wider than its space, so "-10°, Heavy showers" still fits. */
internal fun Modifier.fitWidth(): Modifier = layout { measurable, constraints ->
  val content = measurable.measure(Constraints())
  val fit = (constraints.maxWidth / content.width.toFloat()).coerceAtMost(1f)
  layout((content.width * fit).toInt(), (content.height * fit).toInt()) {
    content.placeWithLayer(0, 0) {
      transformOrigin = TransformOrigin(0f, 0f)
      scaleX = fit
      scaleY = fit
    }
  }
}

/** Tappable, dimming while pressed, with a ring when reached by remote or keyboard. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.press(
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(20.dp),
    role: Role = Role.Button,
    onHold: (() -> Unit)? = null,
    onPress: () -> Unit,
): Modifier = composed {
  val source = remember { MutableInteractionSource() }
  val pressed by source.collectIsPressedAsState()
  val focused by source.collectIsFocusedAsState()
  val give by animateFloatAsState(if (pressed) 1f else 0f, spring(0.6f, 900f), label = "press")
  val ring = if (focused) LocalHubColours.current.accentText else Color.Transparent
  graphicsLayer {
        alpha = 1 - 0.25f * give.coerceIn(0f, 1f)
        scaleX = 1 - 0.05f * give
        scaleY = scaleX
      }
      .border(4.dp, ring, shape)
      .combinedClickable(
          source,
          indication = null,
          role = role,
          onLongClickLabel = onHold?.let { "More" },
          onLongClick = onHold,
          onClick = onPress)
}

private fun HubWeather.spoken() =
    "Weather. $temp degrees, ${condition.lowercase()}, high $high, low $low"

private fun Modifier.opens(w: HubWeather, onPress: () -> Unit) =
    press(onPress = onPress).clearAndSetSemantics {
      contentDescription = w.spoken()
      role = Role.Button
      onClick("Open the forecast") { onPress(); true }
    }

@Composable
private fun WeatherRow(w: HubWeather, onPress: () -> Unit) {
  Row(
      Modifier.fitWidth().opens(w, onPress),
      horizontalArrangement = Arrangement.spacedBy(20.dp),
      verticalAlignment = Alignment.CenterVertically) {
        HubGlyph(weatherIcon(w.code, w.day), 88.dp, 1.2f, LocalHubColours.current.ink)
        Label("${w.temp}°", 112, 0.85f, FontWeight.Light, spacing = -0.04f)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Label(w.condition, 29, 1.2f)
          Label(w.range, 24, 1.25f, colour = LocalHubColours.current.inkMuted)
        }
      }
}

@Composable
private fun WeatherColumn(
    w: HubWeather,
    icon: Dp,
    temp: Int,
    condition: Int,
    range: Int,
    gap: Dp,
    onPress: () -> Unit,
) {
  Column(
      Modifier.opens(w, onPress),
      verticalArrangement = Arrangement.spacedBy(gap),
      horizontalAlignment = Alignment.End) {
        Row(
            Modifier.padding(bottom = if (gap < 10.dp) 12.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically) {
              HubGlyph(weatherIcon(w.code, w.day), icon, 1.1f, LocalHubColours.current.ink)
              Label("${w.temp}°", temp, 0.85f, FontWeight.Light, spacing = -0.04f)
            }
        Label(w.condition, condition, 1.25f)
        Label(w.range, range, 1.25f, colour = LocalHubColours.current.inkMuted)
      }
}

/** Swaps one thing for another with a fade, when what [of] makes of it changes. */
@Composable
internal fun <T> Swap(
    now: T,
    of: (T) -> Any?,
    align: Alignment = Alignment.TopStart,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
  AnimatedContent(
      now,
      modifier,
      transitionSpec = { fadeIn(tween(260, 90)) togetherWith fadeOut(tween(160)) using null },
      contentAlignment = align,
      label = "swap",
      contentKey = of) {
        content(it)
      }
}

/** The favourites, in a strip that scrolls when there are many, then the way to bring them up to date. */
@Composable
private fun People(
    people: List<HubPerson>?,
    actions: HubActions,
    gap: Dp,
    modifier: Modifier,
    button: @Composable (HubPerson?, () -> Unit) -> Unit,
) {
  if (people == null) {
    Spacer(modifier)
    return
  }
  val scroll = rememberScrollState()
  Row(
      modifier.fadingEnds(scroll, 48.dp).springy(Orientation.Horizontal).horizontalScroll(scroll),
      horizontalArrangement = Arrangement.spacedBy(gap)) {
        people.forEach { p -> key(p.name) { button(p) { actions.onPerson(p) } } }
        button(null, actions.onFindPeople)
      }
}

@Composable
private fun Initial(p: HubPerson, size: Dp, text: Int) {
  val c = LocalHubColours.current
  Box(Modifier.size(size).background(c.face, CircleShape), contentAlignment = Alignment.Center) {
    Label(p.initial, text, 1.2f, FontWeight.Medium)
  }
}

/** The word at the head of the row, which also leads to everyone who is not a favourite. */
@Composable
private fun CallAnyone(onPress: () -> Unit) {
  Box(
      Modifier.height(84.dp)
          .widthIn(min = 72.dp)
          .press(onPress = onPress)
          .clearAndSetSemantics {
            contentDescription = "Call someone else"
            role = Role.Button
            onClick { onPress(); true }
          },
      contentAlignment = Alignment.CenterStart) {
        Label("Call", 26, 1.2f, colour = LocalHubColours.current.inkMuted)
      }
}

@Composable
private fun PersonName(p: HubPerson, onPress: () -> Unit) {
  Row(
      Modifier.height(84.dp).press(CircleShape, onPress = onPress).clearAndSetSemantics {
        contentDescription = "Call ${p.name}"
        role = Role.Button
        onClick { onPress(); true }
      },
      horizontalArrangement = Arrangement.spacedBy(14.dp),
      verticalAlignment = Alignment.CenterVertically) {
        Initial(p, 84.dp, 32)
        Label(p.short, 26, 1.2f, FontWeight.Medium)
      }
}

/** Asks how to call [person]. Both answers look alike: neither is on, and neither is the usual one. */
@Composable
private fun Calling(person: HubPerson?, actions: HubActions) {
  AnimatedContent(
      person,
      Modifier.fillMaxSize(),
      transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) using null },
      label = "calling") { p ->
        if (p == null) return@AnimatedContent
        Sheet(onClose = actions.onNotRinging) {
          Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically) {
                  Initial(p, 84.dp, 32)
                  Box(Modifier.weight(1f)) { Label("Call ${p.name}", 30, 1.2f, FontWeight.SemiBold, clip = true) }
                  Box(
                      Modifier.size(72.dp).press(CircleShape, onPress = actions.onNotRinging).semantics {
                        contentDescription = "Close"
                      },
                      contentAlignment = Alignment.Center) {
                        HubGlyph(HubIcon.Close, 34.dp, 1.6f, LocalHubColours.current.ink)
                      }
                }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
              Way("Video", HubIcon.Video, Modifier.weight(1f)) { actions.onRing(p, CallWay.Video) }
              Way("Audio", HubIcon.Phone, Modifier.weight(1f)) { actions.onRing(p, CallWay.Audio) }
            }
          }
        }
      }
}

@Composable
private fun Way(text: String, icon: HubIcon, modifier: Modifier, onPress: () -> Unit) {
  val c = LocalHubColours.current
  val shape = RoundedCornerShape(28.dp)
  Column(
      modifier.height(168.dp).press(shape, onPress = onPress).background(c.control, shape),
      verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
      horizontalAlignment = Alignment.CenterHorizontally) {
        HubGlyph(icon, 54.dp, 1.4f, c.ink)
        Label(text, 26, 1.2f, FontWeight.Medium)
      }
}

@Composable
private fun MorePeople(first: Boolean, onPress: () -> Unit) {
  if (first) {
    Pill("Add favourites", HubIcon.AddPerson, onPress = onPress)
    return
  }
  Box(
      Modifier.size(84.dp).press(CircleShape, onPress = onPress).semantics {
        contentDescription = "Update favourites"
      },
      contentAlignment = Alignment.Center) {
        HubGlyph(HubIcon.AddPerson, 36.dp, 1.5f, LocalHubColours.current.inkMuted)
      }
}

@Composable
private fun PersonShortcut(p: HubPerson, onPress: () -> Unit) {
  Column(
      Modifier.widthIn(min = 88.dp, max = 160.dp).press(onPress = onPress).clearAndSetSemantics {
        contentDescription = "Call ${p.name}"
        role = Role.Button
        onClick { onPress(); true }
      },
      verticalArrangement = Arrangement.spacedBy(8.dp),
      horizontalAlignment = Alignment.CenterHorizontally) {
        Initial(p, 88.dp, 34)
        Label("Call ${p.short}", 22, 1.2f, FontWeight.Medium, clip = true)
      }
}

@Composable
private fun Player(p: PlayerView, actions: HubActions, artSize: Dp, row: Boolean) {
  val colours = LocalHubColours.current
  Row(
      Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(24.dp),
      verticalAlignment = Alignment.CenterVertically) {
        Swap(
            p.art,
            { it },
            Alignment.Center,
            Modifier.size(artSize).clip(RoundedCornerShape(20.dp)).background(colours.control)) { art ->
            Box(Modifier.size(artSize), contentAlignment = Alignment.Center) {
              if (art != null)
                  Image(
                      art,
                      contentDescription = "Album cover",
                      contentScale = ContentScale.Crop,
                      modifier = Modifier.fillMaxSize())
              else HubGlyph(HubIcon.Speaker, artSize * 0.45f, 1.2f, colours.inkMuted)
            }
        }
        Column(Modifier.weight(1f)) {
          Swap(p, { it.title to it.artist }) {
            Column {
              Lines(it.title, 29, 1.2f)
              if (it.artist.isNotBlank()) Lines(it.artist, 23, 1.25f)
            }
          }
          // Beside the clock the play button says enough; the source line is room for the song.
          if (row) Label(p.source, 21, 1.3f, colour = colours.inkMuted, clip = true)
          if (!row) {
            Transport(
                p, actions, Modifier.offset(x = (-16).dp).padding(top = 4.dp).width(256.dp),
                Arrangement.SpaceBetween)
          }
        }
        if (row) Transport(p, actions, Modifier.offset(x = 16.dp), Arrangement.spacedBy(8.dp))
      }
}

@Composable
private fun Transport(
    p: PlayerView,
    actions: HubActions,
    modifier: Modifier,
    arrangement: Arrangement.Horizontal,
) {
  val colours = LocalHubColours.current
  val progress by animateFloatAsState(p.progress, tween(700), label = "progress")
  Row(modifier, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
    Skip("Previous track", HubIcon.Previous, actions.onPrevious)
    Box(
        Modifier.size(92.dp).press(CircleShape, onPress = actions.onPlayPause).semantics {
          contentDescription = if (p.playing) "Pause" else "Play"
        },
        contentAlignment = Alignment.Center) {
          Canvas(Modifier.fillMaxSize()) {
            val ring = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(colours.track, 43.dp.toPx(), style = Stroke(5.dp.toPx()))
            if (progress > 0f) {
              val inset = 3.dp.toPx()
              drawArc(
                  colours.accentText,
                  startAngle = -90f,
                  sweepAngle = 360f * progress,
                  useCenter = false,
                  topLeft = Offset(inset, inset),
                  size =
                      androidx.compose.ui.geometry.Size(
                          size.width - 2 * inset, size.height - 2 * inset),
                  style = ring)
            }
            drawCircle(colours.accent, 36.dp.toPx())
          }
          Swap(p.playing, { it }) {
            HubGlyph(if (it) HubIcon.Pause else HubIcon.Play, 36.dp, 2f, colours.onAccent)
          }
        }
    Skip("Next track", HubIcon.Next, actions.onNext)
  }
}

/** Up to two lines, so a song's whole name fits beside its cover. */
@Composable
internal fun Lines(text: String, size: Int, lineHeight: Float, weight: FontWeight = FontWeight.Normal) =
    Text(
        text,
        color = LocalHubColours.current.ink,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style =
            TextStyle(
                fontFamily = Figtree,
                fontSize = size.sp,
                fontWeight = weight,
                lineHeight = (size * lineHeight).sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false)))

/** A small, quiet way to the night clock, beside the date. */
@Composable
private fun Moon(onPress: () -> Unit) {
  val c = LocalHubColours.current
  // Drawn small, but touched across the hub's usual 72.
  Box(
      Modifier.size(72.dp)
          .press(CircleShape, onPress = onPress)
          .semantics {
            contentDescription = "Night clock"
            role = Role.Button
          },
      contentAlignment = Alignment.Center) {
        Box(Modifier.size(56.dp).border(2.dp, c.outline, CircleShape), contentAlignment = Alignment.Center) {
          HubGlyph(HubIcon.Moon, 28.dp, 1.6f, c.inkMuted)
        }
      }
}

@Composable
private fun Skip(label: String, icon: HubIcon, onPress: () -> Unit) {
  Box(
      Modifier.size(72.dp).press(CircleShape, onPress = onPress).semantics {
        contentDescription = label
      },
      contentAlignment = Alignment.Center) {
        HubGlyph(icon, 38.dp, 1.5f, LocalHubColours.current.ink)
      }
}

@Composable
private fun Devices(
    devices: List<HubDevice>?,
    actions: HubActions,
    rows: Int,
    columns: Int,
    margin: Dp,
    face: Dp,
    glyph: Dp,
    name: Int = 26,
    state: Int = 22,
) {
  if (devices == null) {
    Spacer(Modifier.height(face))
    return
  }
  if (devices.isEmpty()) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
      Label("No devices yet", 26, 1.2f, FontWeight.Medium)
      Label(
          "Your lights and plugs will appear here",
          24,
          1.35f,
          colour = LocalHubColours.current.inkMuted)
    }
    return
  }
  if (devices.size <= rows * columns) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
      devices.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
          row.forEach { d ->
            Dial(d, face, glyph, Modifier.weight(1f), name = name, state = state, onHold = { actions.onDeviceHeld(d) }) {
              actions.onDevice(d)
            }
          }
          repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
      }
    }
    return
  }
  // More than fit: a strip that runs off both edges of the screen, with half of the next one showing
  // so that it plainly scrolls.
  BoxWithConstraints(Modifier.bleed(margin)) {
    val each = (maxWidth - margin) / (columns + 0.5f) - 6.dp
    val scroll = rememberScrollState()
    val pitch = with(LocalDensity.current) { (each + 6.dp).toPx() }
    val width = constraints.maxWidth.toFloat()
    Row(
        Modifier.springy(Orientation.Horizontal)
            .horizontalScroll(scroll, flingBehavior = gliding(scroll, pitch))
            .padding(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          devices.chunked(rows).forEachIndexed { i, column ->
            Column(
                // Grows as it comes in from the edge of the screen.
                Modifier.graphicsLayer {
                  val left = margin.toPx() + i * pitch - scroll.value
                  val away = pastEdge(left, size.width, width)
                  alpha = 1 - 0.5f * away
                  scaleX = 1 - 0.2f * away
                  scaleY = scaleX
                },
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
              column.forEach { d ->
                Dial(d, face, glyph, Modifier.width(each), name = name, state = state, onHold = { actions.onDeviceHeld(d) }) {
                  actions.onDevice(d)
                }
              }
            }
          }
        }
  }
}

/** Lets content run into the screen's margins on both sides. */
internal fun Modifier.bleed(margin: Dp): Modifier = layout { measurable, constraints ->
  val extra = margin.roundToPx()
  val width = constraints.maxWidth + 2 * extra
  val content = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
  layout(constraints.maxWidth, content.height) { content.place(-extra, 0) }
}

/** Lets content run into the screen's margin on the left only. */
internal fun Modifier.bleedStart(margin: Dp): Modifier = layout { measurable, constraints ->
  val extra = margin.roundToPx()
  val width = constraints.maxWidth + extra
  val content = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
  layout(constraints.maxWidth, content.height) { content.place(-extra, 0) }
}

@Composable
internal fun Dial(
    d: HubDevice,
    face: Dp,
    glyph: Dp,
    modifier: Modifier,
    gap: Dp = 12.dp,
    name: Int = 26,
    state: Int = 22,
    text: String = d.name,
    lines: Int = 2,
    onHold: () -> Unit,
    onPress: () -> Unit,
) {
  val c = LocalHubColours.current
  val on = d.state == DeviceState.ON
  val offline = d.state == DeviceState.OFFLINE
  val fill by
      animateColorAsState(
          if (on) c.accent else if (offline) c.control.copy(alpha = 0f) else c.control, tween(280), label = "face")
  val ink by
      animateColorAsState(
          if (on) c.onAccent else if (offline) c.offline else c.ink, tween(280), label = "ink")
  Column(
      modifier.press(role = Role.Switch, onHold = onHold, onPress = onPress).semantics(mergeDescendants = true) {
        stateDescription = d.label
      },
      horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(face)
                .breathing(d.changing)
                .clip(CircleShape)
                .background(fill)
                .drawBehind {
                  if (offline) {
                    val w = 3.dp.toPx()
                    drawCircle(
                        c.offlineLine,
                        radius = (size.minDimension - w) / 2,
                        style =
                            Stroke(
                                w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * w, 2 * w))))
                  }
                },
            contentAlignment = Alignment.Center) {
              HubGlyph(
                  if (offline) HubIcon.Offline else d.icon,
                  glyph,
                  1.4f,
                  ink)
            }
        Spacer(Modifier.height(if (face < 120.dp) gap - 2.dp else gap))
        Words(
            text, name, c.ink, Modifier.padding(horizontal = 6.dp), FontWeight.Medium, TextAlign.Center, lines, 1.2f)
        Label(
            d.label,
            state,
            1.35f,
            if (on || offline) FontWeight.SemiBold else FontWeight.Normal,
            if (offline) c.offline else if (on) c.accentText else c.inkMuted)
      }
}

@Composable
internal fun Line() {
  Box(Modifier.fillMaxWidth().height(2.dp).background(LocalHubColours.current.line))
}

internal enum class PillStyle {
  Outline,
  Primary,
  Plain,
}

@Composable
internal fun Pill(
    text: String,
    icon: HubIcon?,
    spoken: String = text,
    style: PillStyle = PillStyle.Outline,
    modifier: Modifier = Modifier,
    onPress: () -> Unit,
) {
  val c = LocalHubColours.current
  val shape = RoundedCornerShape(42.dp)
  val ink = if (style == PillStyle.Primary) c.onAccent else c.ink
  Row(
      modifier
          .height(84.dp)
          .border(2.dp, if (style == PillStyle.Outline) c.outline else Color.Transparent, shape)
          .background(if (style == PillStyle.Primary) c.accent else Color.Transparent, shape)
          .press(shape, onPress = onPress)
          .then(if (spoken == text) Modifier else Modifier.semantics { contentDescription = spoken })
          .padding(horizontal = 28.dp),
      horizontalArrangement = Arrangement.spacedBy(14.dp),
      verticalAlignment = Alignment.CenterVertically) {
        icon?.let { HubGlyph(it, 33.dp, 1.6f, ink) }
        Label(text, 26, 1.2f, FontWeight.Medium, ink)
      }
}

@Composable
private fun Shortcut(text: String, icon: HubIcon, onPress: () -> Unit, spoken: String? = null) {
  val c = LocalHubColours.current
  Column(
      Modifier.press(onPress = onPress)
          .then(spoken?.let { Modifier.semantics { contentDescription = it } } ?: Modifier),
      verticalArrangement = Arrangement.spacedBy(8.dp),
      horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(88.dp).border(2.dp, c.outline, RoundedCornerShape(28.dp)),
            contentAlignment = Alignment.Center) {
              HubGlyph(icon, 39.dp, 1.5f, c.ink)
            }
        Label(text, 22, 1.2f, FontWeight.Medium)
      }
}
