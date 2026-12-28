/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import com.immortal.launcher.R

/** The hub design system's colours. */
data class HubColours(
    val surface: Color,
    val surfaceRaised: Color,
    val ink: Color,
    val inkMuted: Color,
    val line: Color,
    val control: Color,
    /** Behind a person's initial. */
    val face: Color,
    val outline: Color,
    val accent: Color,
    val onAccent: Color,
    val accentText: Color,
    val track: Color,
    val offline: Color,
    val offlineLine: Color,
    val warning: Color,
)

val HubLight =
    HubColours(
        surface = Color(0xFFF5F1E8),
        surfaceRaised = Color(0xFFFFFEFA),
        ink = Color(0xFF25221D),
        inkMuted = Color(0xFF5D574C),
        line = Color(0xFFDDD5C5),
        control = Color(0xFFE8E0D0),
        face = Color(0xFFE3DAC8),
        outline = Color(0xFF857D6D),
        accent = Color(0xFF1C655B),
        onAccent = Color.White,
        accentText = Color(0xFF1C655B),
        track = Color(0xFFD6CCB9),
        offline = Color(0xFF8A3A22),
        offlineLine = Color(0xFFB3705A),
        warning = Color(0xFF7A5200))

val HubDark =
    HubColours(
        surface = Color(0xFF070808),
        surfaceRaised = Color(0xFF1A1D1F),
        ink = Color(0xFFF0F2F1),
        inkMuted = Color(0xFFA7ADAF),
        line = Color(0xFF2A2F31),
        control = Color(0xFF212527),
        face = Color(0xFF272B2E),
        outline = Color(0xFF7C8486),
        accent = Color(0xFF1B7A67),
        onAccent = Color.White,
        accentText = Color(0xFF66CFB8),
        track = Color(0xFF33393B),
        offline = Color(0xFFF0A58F),
        offlineLine = Color(0xFFC97F68),
        warning = Color(0xFFE3B65C))

private val NightRed = Color(0xFFC8300F)

/** For a dark bedroom: only the time, and in red, which disturbs sleep and eyes used to the dark least. */
val HubNight =
    HubColours(
        surface = Color.Black,
        surfaceRaised = Color(0xFF0E0503),
        ink = NightRed,
        inkMuted = NightRed,
        line = Color(0xFF2A0C05),
        control = Color(0xFF1A0804),
        face = Color(0xFF1A0804),
        outline = Color(0xFF8A220B),
        accent = Color(0xFF5A1608),
        onAccent = Color(0xFFF0603C),
        accentText = NightRed,
        track = Color(0xFF2A0C05),
        offline = NightRed,
        offlineLine = Color(0xFF8A220B),
        warning = NightRed)

internal val LocalHubColours = compositionLocalOf { HubLight }

@OptIn(ExperimentalTextApi::class)
private fun figtree(weight: FontWeight) =
    Font(
        R.font.figtree,
        weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

internal val Figtree =
    FontFamily(
        figtree(FontWeight.Light),
        figtree(FontWeight.Normal),
        figtree(FontWeight.Medium),
        figtree(FontWeight.SemiBold))

/** Line icons on a 24-unit grid. [highlight] is the sun or moon part, drawn in the warning colour. */
enum class HubIcon(val path: String, val highlight: String = "") {
  Globe("M6.800 17.500a8 8 0 1 1 10.400 0M6 17.500h12l1.500 4h-15zM9 14v-3.500l3-2.500 3 2.500V14M8.500 6h.01M15.500 6.500h.01"),
  Pendant("M12 3v5M5 16a7 7 0 0 1 14 0zM10 19a2 2 0 0 0 4 0"),
  Lamp("M8 3h8l3 8H5zM12 11v10M8 21h8"),
  Bulb(
      "M9.5 18h5M10.5 21h3M12 3a6 6 0 0 0-3.6 10.8c.7.6 1.1 1.3 1.1 2.2h5c0-.9.4-1.6 1.1-2.2A6 6 0 0 0 12 3z"),
  TreeLights("M12 3l5 6h-2.5l4 5H15l3 4H6l3-4H5.5l4-5H7zM12 18v3"),
  Coffee("M5 8h12v6a5 5 0 0 1-5 5h-2a5 5 0 0 1-5-5zM17 9.5h1.5a2.5 2.5 0 0 1 0 5H17M9 2.5v2.5M13 2.5v2.5"),
  Plug("M9 3v5M15 3v5M6.5 8h11v3.5a5.5 5.5 0 0 1-11 0zM12 17v4"),
  Offline(
      "M3 3l18 18M8.5 16a5 5 0 0 1 7 0M5 12.5a10 10 0 0 1 4-2.4M19 12.5a10 10 0 0 0-5.5-2.8M12 19.5h.01"),
  Plus("M12 5v14M5 12h14"),
  Minus("M5 12h14"),
  Frame("M3.500 4h17v16h-17zM7.500 8h9v8h-9z"),
  Timer("M12 7a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM12 10.500V14l2.500 1.500M9.500 3h5M12 3v4"),
  Sliders("M4 7h8M18 7h2M12 7a3 3 0 1 0 6 0 3 3 0 0 0-6 0M4 17h2M12 17h8M6 17a3 3 0 1 0 6 0 3 3 0 0 0-6 0"),
  Photo("M4 5h16v14H4zM4 16.500l5-5 4 4 2.500-2.500 4.500 4.500M15.500 9h.01"),
  Pin("M12 21s7-6 7-11.500a7 7 0 0 0-14 0C5 15 12 21 12 21zM12 12a2.500 2.500 0 1 0 0-5 2.500 2.500 0 0 0 0 5z"),
  Calendar("M4 6h16v14H4zM4 10h16M8 3v5M16 3v5M8 14h2M14 14h2M8 17h2"),
  Clock("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7v5l3.500 2"),
  Back("M15 5l-7 7 7 7"),
  Forward("M9 5l7 7-7 7"),
  Hide(
      "M4 4l16 16M10 6.200A9 9 0 0 1 12 6c5 0 8 4.500 9 6a16 16 0 0 1-2.600 3.200M6.500 7.800A15.500 15.500 0 0 0 3 12c1 1.500 4 6 9 6a9.300 9.300 0 0 0 4.200-1M10 10.200a3 3 0 0 0 4 4"),
  Close("M6 6l12 12M18 6L6 18"),
  Check("M5 12.5l4.5 4.5L19 7.5"),
  Power("M12 3v9M6.5 7a8 8 0 1 0 11 0"),
  Refresh("M20 11a8 8 0 1 0-2.3 6.7M20 5v6h-6"),
  Brightness(
      "M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M18.7 5.3l-1.4 1.4M6.7 17.3l-1.4 1.4"),
  Home("M4 11l8-7 8 7v9H4zM10 20v-6h4v6"),
  Apps("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z"),
  Phone(
      "M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72c.127.96.361 1.903.7 2.81a2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45c.907.339 1.85.573 2.81.7A2 2 0 0 1 22 16.92z"),
  Video("M4 6.5h9.500a1.500 1.500 0 0 1 1.500 1.500v8a1.500 1.500 0 0 1-1.500 1.500H4A1.500 1.500 0 0 1 2.500 16V8A1.500 1.500 0 0 1 4 6.500zM15 10.500l6.500-3.500v10L15 13.500"),
  AddPerson("M10 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM3 20a7 7 0 0 1 14 0M19 8v6M16 11h6"),
  Drop("M12 3s6 6.500 6 11a6 6 0 0 1-12 0c0-4.500 6-11 6-11z"),
  Wind("M3 9h11a3 3 0 1 0-3-3M3 14h15a3 3 0 1 1-3 3M3 19h6"),
  Thermometer("M10 4.500a2 2 0 0 1 4 0v9a4 4 0 1 1-4 0z"),
  Sunrise("M3 19h18M7 19a5 5 0 0 1 10 0M12 3v6M9 6l3-3 3 3M4 12.500l1.500 1M20 12.500l-1.500 1"),
  Sunset("M3 19h18M7 19a5 5 0 0 1 10 0M12 3v6M9 6l3 3 3-3M4 12.500l1.500 1M20 12.500l-1.500 1"),
  Speaker("M6 3h12v18H6zM12 17a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM12 7h.01"),
  Play("M8 5l11 7-11 7z"),
  Pause("M8.5 5v14M15.5 5v14"),
  Previous("M19 5L9 12l10 7zM5 5v14"),
  Next("M5 5l10 7-10 7zM19 5v14"),
  Rain(
      "M7 15.5h10a4 4 0 0 0 .3-8A5.5 5.5 0 0 0 6.9 8.7 3.5 3.5 0 0 0 7 15.5zM8.5 18.5l-1 2.5M12.5 18.5l-1 2.5M16.5 18.5l-1 2.5"),
  Cloud("M7 18.5h10a4 4 0 0 0 .3-8A5.5 5.5 0 0 0 6.9 11.7 3.5 3.5 0 0 0 7 18.5z"),
  Snow(
      "M7 15.5h10a4 4 0 0 0 .3-8A5.5 5.5 0 0 0 6.9 8.7 3.5 3.5 0 0 0 7 15.5zM8 19.5h.01M12 19.5h.01M16 19.5h.01M10 22h.01M14 22h.01"),
  Fog("M7 13.5h10a4 4 0 0 0 .3-8A5.5 5.5 0 0 0 6.9 6.7 3.5 3.5 0 0 0 7 13.5zM5 17.5h14M7 21h10"),
  Moon("M20 14.5A8.5 8.5 0 0 1 9.5 4 8.5 8.5 0 1 0 20 14.5z"),
  Sun(
      "",
      "M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M18.7 5.3l-1.4 1.4M6.7 17.3l-1.4 1.4"),
  SunCloud(
      "M8.5 20h8.7a4 4 0 0 0 .3-8 5.5 5.5 0 0 0-10.5 1.2A3.5 3.5 0 0 0 8.5 20z",
      "M8 2.5v1.5M2.5 8H4M4.1 4.1l1.1 1.1M11.9 4.1l-1.1 1.1M5.3 10.3A3.5 3.5 0 0 1 11 6.5"),
  MoonCloud(
      "M8.5 20h8.7a4 4 0 0 0 .3-8 5.5 5.5 0 0 0-10.5 1.2A3.5 3.5 0 0 0 8.5 20z",
      "M4 10.5A5 5 0 0 1 8.5 3a4 4 0 0 0 3.3 3.7"),
}

@Composable
internal fun HubGlyph(icon: HubIcon, size: Dp, stroke: Float, colour: Color) {
  val highlight = LocalHubColours.current.warning
  val paths =
      remember(icon) {
        listOf(icon.path, icon.highlight).map { PathParser().parsePathString(it).toPath() }
      }
  Canvas(Modifier.size(size)) {
    scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
      val line = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
      drawPath(paths[0], colour, style = line)
      drawPath(paths[1], highlight, style = line)
    }
  }
}
