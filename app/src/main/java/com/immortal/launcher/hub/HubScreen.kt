/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
)

data class HubActions(
    val onCall: () -> Unit = {},
    val onApps: () -> Unit = {},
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
        }
  }
}

@Composable
private fun Landscape(state: HubState, actions: HubActions) {
  Column(
      Modifier.fillMaxSize().padding(start = 56.dp, top = 44.dp, end = 56.dp, bottom = 38.dp),
      verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
            val c = state.clock
            Label("${c.hour}:${c.minute}", 290, 0.8f, FontWeight.Light, spacing = -0.05f, modifier = Modifier.offset(x = (-14).dp))
            Label("${c.day} ${c.date}", 40, 1.2f)
          }
          if (state.player != null) {
            Column(Modifier.width(448.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
              state.weather?.let { WeatherRow(it) }
              Player(state.player, actions, artSize = 184.dp, row = false)
            }
          } else {
            state.weather?.let {
              WeatherColumn(it, icon = 104.dp, temp = 148, condition = 32, range = 26, gap = 14.dp)
            }
          }
        }
        Devices(state.devices, actions, rows = 1, columns = 6, margin = 56.dp, face = 132.dp, glyph = 63.dp)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(26.dp)) {
          Line()
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Pill("Call", HubIcon.Phone, onPress = actions.onCall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
              state.house?.let { Pill(it, HubIcon.Home, "All devices, $it", onPress = actions.onHouse) }
              Pill("Apps", HubIcon.Apps, onPress = actions.onApps)
            }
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
                  Modifier.offset(x = (-10).dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Label(state.clock.hour, 248, 0.8f, FontWeight.Light, spacing = -0.05f)
                    Label(state.clock.minute, 248, 0.8f, FontWeight.Light, spacing = -0.05f)
                  }
              Column(
                  Modifier.fillMaxHeight(),
                  verticalArrangement = Arrangement.SpaceBetween,
                  horizontalAlignment = Alignment.End) {
                    Column(horizontalAlignment = Alignment.End) {
                      Label(state.clock.day, 38, 1.2f)
                      Label(state.clock.date, 38, 1.2f)
                    }
                    state.weather?.let {
                      WeatherColumn(
                          it, icon = 100.dp, temp = 140, condition = 31, range = 25, gap = 6.dp)
                    }
                  }
            }
        state.player?.let { Player(it, actions, artSize = 132.dp, row = true) }
        Devices(state.devices, actions, rows = 2, columns = 3, margin = 52.dp, face = 114.dp, glyph = 54.dp)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(26.dp)) {
          Line()
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Shortcut("Call", HubIcon.Phone, actions.onCall)
            state.house?.let { Shortcut("Devices", HubIcon.Home, actions.onHouse) }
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
private fun Modifier.fitWidth(): Modifier = layout { measurable, constraints ->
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
  val ring = if (focused) LocalHubColours.current.accentText else Color.Transparent
  alpha(if (pressed) 0.75f else 1f)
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

@Composable
private fun WeatherRow(w: HubWeather) {
  Row(
      Modifier.fitWidth().clearAndSetSemantics { contentDescription = w.spoken() },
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
) {
  Column(
      Modifier.clearAndSetSemantics { contentDescription = w.spoken() },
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

@Composable
private fun Player(p: PlayerView, actions: HubActions, artSize: Dp, row: Boolean) {
  val colours = LocalHubColours.current
  Row(
      Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(24.dp),
      verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(artSize).clip(RoundedCornerShape(20.dp)).background(colours.control),
            contentAlignment = Alignment.Center) {
              if (p.art != null)
                  Image(
                      p.art,
                      contentDescription = "Album cover",
                      contentScale = ContentScale.Crop,
                      modifier = Modifier.fillMaxSize())
              else HubGlyph(HubIcon.Speaker, artSize * 0.45f, 1.2f, colours.inkMuted)
            }
        Column(Modifier.weight(1f)) {
          Label(p.title, 30, 1.15f, FontWeight.SemiBold, clip = true)
          if (p.artist.isNotBlank()) Label(p.artist, 24, 1.25f, clip = true)
          Label(p.source, 21, 1.3f, colour = colours.inkMuted, clip = true)
          if (!row) {
            Transport(
                p, actions, Modifier.offset(x = (-16).dp).padding(top = 8.dp).width(256.dp),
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
            if (p.progress > 0f) {
              val inset = 3.dp.toPx()
              drawArc(
                  colours.accentText,
                  startAngle = -90f,
                  sweepAngle = 360f * p.progress,
                  useCenter = false,
                  topLeft = Offset(inset, inset),
                  size =
                      androidx.compose.ui.geometry.Size(
                          size.width - 2 * inset, size.height - 2 * inset),
                  style = ring)
            }
            drawCircle(colours.accent, 36.dp.toPx())
          }
          HubGlyph(if (p.playing) HubIcon.Pause else HubIcon.Play, 36.dp, 2f, colours.onAccent)
        }
    Skip("Next track", HubIcon.Next, actions.onNext)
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
            Dial(d, face, glyph, Modifier.weight(1f), onHold = { actions.onDeviceHeld(d) }) {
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
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          devices.chunked(rows).forEach { column ->
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
              column.forEach { d ->
                Dial(d, face, glyph, Modifier.width(each), onHold = { actions.onDeviceHeld(d) }) {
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

@Composable
internal fun Dial(
    d: HubDevice,
    face: Dp,
    glyph: Dp,
    modifier: Modifier,
    gap: Dp = 12.dp,
    onHold: () -> Unit,
    onPress: () -> Unit,
) {
  val c = LocalHubColours.current
  val on = d.state == DeviceState.ON
  val offline = d.state == DeviceState.OFFLINE
  Column(
      modifier.press(role = Role.Switch, onHold = onHold, onPress = onPress).semantics(mergeDescendants = true) {
        stateDescription = d.label
      },
      horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(face)
                .clip(CircleShape)
                .background(if (on) c.accent else if (offline) Color.Transparent else c.control)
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
                  if (on) c.onAccent else if (offline) c.offline else c.ink)
            }
        Spacer(Modifier.height(gap))
        Label(d.name, 26, 1.2f, FontWeight.Medium, clip = true)
        Label(
            d.label,
            22,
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
private fun Shortcut(text: String, icon: HubIcon, onPress: () -> Unit) {
  val c = LocalHubColours.current
  Column(
      Modifier.press(onPress = onPress),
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
