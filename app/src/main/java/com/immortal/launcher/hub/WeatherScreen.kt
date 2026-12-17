/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** The forecast in full, opened by tapping the weather on Home. Stateless; [HubHome] feeds it. */
@Composable
fun WeatherScreen(light: Boolean, weather: HubWeather?, place: String, onBack: () -> Unit) {
  val colours = if (light) HubLight else HubDark
  BoxWithConstraints(Modifier.fillMaxSize().background(colours.surface)) {
    val wide = constraints.maxWidth > constraints.maxHeight
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides colours) {
          val detail = weather?.detail
          if (wide) {
            Row(Modifier.fillMaxSize()) {
              Today(
                  light, weather, place, 2, onBack,
                  if (detail == null) Modifier.fillMaxSize() else Modifier.width(470.dp).fillMaxHeight())
              if (detail != null) {
                Column(Modifier.weight(1f).padding(start = 44.dp, top = 36.dp, bottom = 28.dp)) {
                  Hours(detail.hours, 44.dp, 56.dp, Modifier.arriving(1))
                  Days(detail.days, Modifier.weight(1f).padding(top = 14.dp, end = 56.dp))
                }
              }
            }
          } else {
            Column(Modifier.fillMaxSize()) {
              Today(
                  light, weather, place, 3, onBack,
                  if (detail == null) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(640.dp))
              if (detail != null) {
                Column(Modifier.weight(1f).padding(start = 52.dp, top = 26.dp, bottom = 24.dp)) {
                  Hours(detail.hours, 52.dp, 52.dp, Modifier.arriving(1))
                  Days(detail.days, Modifier.weight(1f).padding(top = 10.dp, end = 52.dp))
                }
              }
            }
          }
        }
  }
}

/** The weather now, over a sky to match. */
@Composable
private fun Today(
    light: Boolean,
    w: HubWeather?,
    place: String,
    columns: Int,
    onBack: () -> Unit,
    modifier: Modifier,
) {
  val sky = w?.let { weatherIcon(it.code, it.day) } ?: HubIcon.Cloud
  Box(modifier.clipToBounds().background(skyColours(sky, w?.day ?: light))) {
    Sky(sky)
    // The sky is always dark enough for the dark colours, day or night.
    Column(
        Modifier.fillMaxSize().padding(start = 52.dp, top = 32.dp, end = 36.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
          Navigation(onBack)
          CompositionLocalProvider(LocalHubColours provides HubDark) {
            if (w == null) {
              Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Label("No forecast yet", 40, 1.3f, FontWeight.Medium)
                Label("It will appear once the Portal is online", 26, 1.35f)
              }
              return@CompositionLocalProvider
            }
            Column(Modifier.arriving(0)) {
              if (place.isNotBlank())
                  Label(
                      place,
                      32,
                      1.25f,
                      FontWeight.Medium,
                      clip = true,
                      modifier = Modifier.semantics { heading() })
              Row(
                  Modifier.padding(top = 12.dp, bottom = 14.dp),
                  horizontalArrangement = Arrangement.spacedBy(24.dp),
                  verticalAlignment = Alignment.CenterVertically) {
                    Label("${w.temp}°", 176, 0.85f, FontWeight.Light, spacing = -0.04f)
                    HubGlyph(sky, 124.dp, 1.1f, HubDark.ink)
                  }
              Label(w.condition, 38, 1.25f, FontWeight.Medium)
              Label(w.range, 28, 1.3f)
            }
            Facts(w, columns, Modifier.arriving(2))
          }
        }
  }
}

private class Fact(val icon: HubIcon, val name: String, val value: String)

@Composable
private fun Facts(w: HubWeather, columns: Int, modifier: Modifier) {
  val d = w.detail
  val facts =
      listOfNotNull(
          d?.let { Fact(HubIcon.Thermometer, "Feels like", "${it.feels}°") },
          d?.days?.firstOrNull()?.let { Fact(HubIcon.Drop, "Chance of rain", "${it.rain}%") },
          d?.let { Fact(HubIcon.Wind, "Wind", "${it.wind} mph ${it.windFrom}") },
          d?.let { Fact(HubIcon.Drop, "Humidity", "${it.humidity}%") },
          Fact(HubIcon.Sunrise, "Sunrise", clockTime(w.sunrise)),
          Fact(HubIcon.Sunset, "Sunset", clockTime(w.sunset)))
  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
    facts.chunked(columns).forEach { row ->
      Row(Modifier.fillMaxWidth()) {
        row.forEach {
          Row(
              Modifier.weight(1f).semantics(mergeDescendants = true) {},
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically) {
                HubGlyph(it.icon, 36.dp, 1.5f, HubDark.ink)
                Column {
                  Label(it.name, 21, 1.3f)
                  Label(it.value, 26, 1.25f, FontWeight.SemiBold)
                }
              }
        }
      }
    }
  }
}

private val HOUR = 86.dp

/** The next day, hour by hour, with the temperature as a line running through it. */
@Composable
private fun Hours(hours: List<WeatherHour>, start: Dp, end: Dp, modifier: Modifier) {
  val c = LocalHubColours.current
  val most = hours.maxOf { it.temp }
  val spread = (most - hours.minOf { it.temp }).coerceAtLeast(1)
  fun height(h: WeatherHour) = 154.dp + 34.dp * ((most - h.temp) / spread.toFloat())
  val drawn = remember { Animatable(0f) }
  LaunchedEffect(Unit) { drawn.animateTo(1f, tween(1100, 250, FastOutSlowInEasing)) }
  val scroll = rememberScrollState()
  val pitch = with(LocalDensity.current) { HOUR.toPx() }
  Box(
      modifier
          .bleedStart(start)
          .springy(Orientation.Horizontal)
          .horizontalScroll(scroll, flingBehavior = gliding(scroll, pitch))
          .padding(start = start, end = end)) {
        Row(
            Modifier.offset(x = (-12).dp).height(236.dp).drawBehind {
              val line = Path()
              hours.forEachIndexed { i, h ->
                val x = (i + 0.5f) * pitch
                val y = height(h).toPx()
                if (i == 0) line.moveTo(x, y)
                else {
                  val before = height(hours[i - 1]).toPx()
                  line.cubicTo(x - pitch / 2, before, x - pitch / 2, y, x, y)
                }
              }
              clipRect(right = size.width * drawn.value) {
                drawPath(line, c.accentText, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(c.accentText, 8.dp.toPx(), Offset(pitch / 2, height(hours[0]).toPx()))
              }
            }) {
              hours.forEach { h ->
                Box(
                    Modifier.width(HOUR).fillMaxHeight().clearAndSetSemantics {
                      contentDescription =
                          "${h.label}, ${h.temp} degrees, ${condition(h.code, h.day).lowercase()}, " +
                              "${h.rain}% chance of rain"
                    },
                    contentAlignment = Alignment.TopCenter) {
                      val now = h.label == "Now"
                      Label(
                          h.label,
                          22,
                          1.3f,
                          if (now) FontWeight.SemiBold else FontWeight.Normal,
                          if (now) c.ink else c.inkMuted)
                      Box(Modifier.offset(y = 38.dp)) {
                        HubGlyph(weatherIcon(h.code, h.day), 48.dp, 1.4f, c.ink)
                      }
                      Label(
                          "${h.temp}°",
                          26,
                          1.2f,
                          FontWeight.SemiBold,
                          modifier = Modifier.offset(y = height(h) - 46.dp))
                      if (h.rain >= 10)
                          Label(
                              "${h.rain}%",
                              21,
                              1.3f,
                              FontWeight.Medium,
                              c.accentText,
                              modifier = Modifier.offset(y = 206.dp))
                    }
              }
            }
      }
}

/** The week, each day's bar showing where its temperatures sit within the week's. */
@Composable
private fun Days(days: List<WeatherDay>, modifier: Modifier) {
  val c = LocalHubColours.current
  val low = days.minOf { it.low }
  val spread = (days.maxOf { it.high } - low).coerceAtLeast(1).toFloat()
  Column(modifier) {
    days.forEachIndexed { i, d ->
      Column(
          Modifier.weight(1f).arriving(i + 2).clearAndSetSemantics {
            contentDescription =
                "${d.label}, ${condition(d.code, true).lowercase()}, high ${d.high}, low ${d.low}, " +
                    "${d.rain}% chance of rain"
          }) {
            Line()
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                  Label(
                      d.label,
                      26,
                      1.2f,
                      if (i == 0) FontWeight.SemiBold else FontWeight.Medium,
                      modifier = Modifier.width(92.dp))
                  HubGlyph(weatherIcon(d.code, true), 44.dp, 1.4f, c.ink)
                  Box(Modifier.width(68.dp)) {
                    if (d.rain >= 10) Label("${d.rain}%", 21, 1.2f, FontWeight.Medium, c.accentText)
                  }
                  Box(Modifier.width(54.dp), contentAlignment = Alignment.CenterEnd) {
                    Label("${d.low}°", 26, 1.2f, colour = c.inkMuted)
                  }
                  val grown = remember { Animatable(0f) }
                  LaunchedEffect(Unit) { grown.animateTo(1f, tween(700, 200 + 50 * i, FastOutSlowInEasing)) }
                  Canvas(Modifier.weight(1f).height(10.dp)) {
                    val round = CornerRadius(size.height / 2)
                    drawRoundRect(c.track, cornerRadius = round)
                    val from = (d.low - low) / spread * size.width
                    val long = ((d.high - d.low) / spread * size.width).coerceAtLeast(size.height)
                    drawRoundRect(
                        c.accentText,
                        Offset(from.coerceAtMost(size.width - long), 0f),
                        Size((long * grown.value).coerceAtLeast(size.height), size.height),
                        round)
                  }
                  Box(Modifier.width(54.dp), contentAlignment = Alignment.CenterEnd) {
                    Label("${d.high}°", 26, 1.2f, FontWeight.SemiBold)
                  }
                }
          }
    }
  }
}

// --- the sky ---------------------------------------------------------------------

/** Every one dark enough for white text to be read on it. */
private fun skyColours(sky: HubIcon, day: Boolean): Brush {
  val (top, bottom) =
      when (sky) {
        HubIcon.Sun -> 0xFF14507F to 0xFF2A6FA3
        HubIcon.SunCloud -> 0xFF2A5577 to 0xFF44708F
        HubIcon.Moon -> 0xFF070F24 to 0xFF1E2F57
        HubIcon.Snow -> if (day) 0xFF3F5A75 to 0xFF56738E else 0xFF141E2E to 0xFF2B3C52
        HubIcon.Rain -> if (day) 0xFF26384A to 0xFF3F586B else 0xFF0D151F to 0xFF22313F
        HubIcon.Fog -> if (day) 0xFF465058 to 0xFF5F6B74 else 0xFF14181C to 0xFF30373D
        else -> if (day) 0xFF3D4F5E to 0xFF556A7A else 0xFF10151F to 0xFF2A3442
      }
  return Brush.verticalGradient(listOf(Color(top), Color(bottom)))
}

private class Speck(random: Random) {
  val x = random.nextFloat()
  val y = random.nextFloat()
  val size = 0.5f + random.nextFloat() / 2
  /** Whole numbers, so that the sky joins up with itself each time round. */
  val speed = random.nextInt(2, 5)
}

@Composable
private fun Sky(sky: HubIcon) {
  val round =
      when (sky) {
        HubIcon.Rain -> 2_400
        HubIcon.Snow -> 22_000
        else -> 40_000
      }
  val time =
      rememberInfiniteTransition("sky")
          .animateFloat(0f, 1f, infiniteRepeatable(tween(round, easing = LinearEasing)), "sky")
  val specks = remember(sky) { Random(7).let { r -> List(if (sky == HubIcon.Rain) 55 else 42) { Speck(r) } } }
  // Read only while drawing, so nothing is laid out again as it moves.
  Canvas(Modifier.fillMaxSize()) {
    val t = time.value
    when (sky) {
      HubIcon.Rain -> {
        clouds(t, 0.07f)
        specks.forEach { s ->
          val y = ((s.y + t * s.speed) % 1f) * (size.height + 80.dp.toPx()) - 40.dp.toPx()
          val x = s.x * size.width * 1.1f - y * 0.08f
          val long = 34.dp.toPx() * s.size
          drawLine(
              Color.White.copy(alpha = 0.20f * s.size),
              Offset(x, y),
              Offset(x - long * 0.1f, y + long),
              2.5.dp.toPx(),
              StrokeCap.Round)
        }
      }
      HubIcon.Snow ->
          specks.forEach { s ->
            val y = ((s.y + t * s.speed) % 1f) * (size.height + 20.dp.toPx()) - 10.dp.toPx()
            val drift = sin((t * s.speed * 3 + s.x) * 2 * PI).toFloat() * 14.dp.toPx()
            drawCircle(
                Color.White.copy(alpha = 0.45f * s.size), 5.dp.toPx() * s.size, Offset(s.x * size.width + drift, y))
          }
      HubIcon.Moon, HubIcon.MoonCloud -> {
        specks.forEach { s ->
          val twinkle = 0.6f + 0.4f * sin((t * s.speed * 4 + s.x) * 2 * PI).toFloat()
          drawCircle(
              Color.White.copy(alpha = 0.6f * s.size * twinkle),
              2.4.dp.toPx() * s.size,
              Offset(s.x * size.width, s.y * size.height))
        }
        if (sky == HubIcon.MoonCloud) clouds(t, 0.06f)
      }
      HubIcon.Sun, HubIcon.SunCloud -> {
        val breath = 1 + 0.06f * sin(t * 8 * PI).toFloat()
        val centre = Offset(size.width * 0.86f, size.height * 0.16f)
        listOf(0.62f, 0.44f, 0.28f).forEach {
          val radius = size.maxDimension * it * breath
          drawCircle(
              Brush.radialGradient(listOf(Color(0x33FFD58A), Color(0x00FFD58A)), centre, radius), radius, centre)
        }
        if (sky == HubIcon.SunCloud) clouds(t, 0.08f)
      }
      else -> clouds(t, if (sky == HubIcon.Fog) 0.10f else 0.08f)
    }
  }
}

/** Soft banks of cloud, going by slowly. */
private fun DrawScope.clouds(t: Float, strength: Float) {
  listOf(0.10f to 0.2f, 0.36f to 0.7f, 0.64f to 0.05f, 0.90f to 0.5f).forEachIndexed { i, (y, x) ->
    val radius = size.maxDimension * 0.36f
    val across = size.width + 2 * radius
    val centre = Offset((x + t * (1 + i % 2)) % 1f * across - radius, y * size.height)
    drawCircle(
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = strength * 1.6f), Color.Transparent), centre, radius),
        radius,
        centre)
  }
}
