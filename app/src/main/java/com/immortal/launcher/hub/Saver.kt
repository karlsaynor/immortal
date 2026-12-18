/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Text
import com.immortal.launcher.AntiBurnIn
import com.immortal.launcher.ScreensaverConfig
import com.immortal.launcher.TimerAlarm
import com.immortal.launcher.TimerStore
import kotlinx.coroutines.delay

// What the photo frame shows over the photos while it is left alone: the time, the weather and the
// music, laid out four ways; and at night, or in a dark room, only a dim clock.

enum class SaverFace(val id: String, val title: String) {
  Corner("corner", "Corner"),
  Large("large", "Large"),
  Stacked("stacked", "Stacked"),
  Hands("hands", "Hands");

  companion object {
    fun byId(id: String) = entries.firstOrNull { it.id == id } ?: Corner
  }
}

data class SaverLook(
    val clock: ClockText,
    val light: Boolean = false,
    val weather: HubWeather? = null,
    val player: PlayerView? = null,
    val face: SaverFace = SaverFace.Corner,
    /** Whether there is a photo behind. Without one this fills the screen itself. */
    val photo: Boolean = true,
    /** The photo is light where the words go, so they need more shade. */
    val bright: Boolean = false,
    val night: Boolean = false,
    /** How long a timer has left. */
    val timer: String? = null,
)

private val Saving = OnPhoto.copy(inkMuted = Color.White, warning = Color.White)

/** Whether [photo] is light across the lower half, where most of the words go. */
fun isBright(photo: Bitmap): Boolean {
  val small = Bitmap.createScaledBitmap(photo, SAMPLE, SAMPLE, true)
  val rows = SAMPLE / 2 until SAMPLE
  val light =
      rows.sumOf { y ->
        (0 until SAMPLE).sumOf { x ->
          val p = small.getPixel(x, y)
          (3 * (p shr 16 and 255) + 6 * (p shr 8 and 255) + (p and 255)) / 10
        }
      }
  return light / (rows.count() * SAMPLE) > 140
}

private const val SAMPLE = 16

/** Stateless. Sizes are the design's own, scaled to the panel as on Home. */
@Composable
fun SaverScreen(look: SaverLook, drift: Offset = Offset.Zero) {
  // Each comes and goes with a fade; the minute changing does not.
  Swap(look, { if (it.night) 2 else if (it.photo) 1 else 0 }, modifier = Modifier.fillMaxSize()) { l ->
    val colours = if (l.night) HubNight else if (l.photo) Saving else if (l.light) HubLight else HubDark
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .then(if (l.photo && !l.night) Modifier else Modifier.background(colours.surface))) {
          val wide = constraints.maxWidth > constraints.maxHeight
          val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
          CompositionLocalProvider(
              LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides colours) {
                if (l.photo && !l.night) Shade(l, wide)
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                      translationX = drift.x * density
                      translationY = drift.y * density
                    }) {
                      when {
                        l.night -> Box(Modifier.align(Alignment.Center)) { Time(l.clock, 290) }
                        !l.photo -> Plain(l, wide)
                        wide -> Across(l)
                        else -> Upright(l)
                      }
                      l.timer?.let { Countdown(it, l, if (wide) 56.dp else 52.dp) }
                    }
              }
        }
  }
}

private fun shade(strong: Boolean, side: Boolean): Brush {
  val (a, b, c) =
      if (side) if (strong) listOf(0.54f, 0.5f, 0.32f) else listOf(0.46f, 0.4f, 0.2f)
      else if (strong) listOf(0.54f, 0.5f, 0.36f) else listOf(0.4f, 0.34f, 0.2f)
  val at = if (side) if (strong) 0.55f to 0.78f else 0.5f to 0.76f else if (strong) 0.45f to 0.72f else 0.35f to 0.68f
  val stops =
      listOf(0f to a, at.first to b, at.second to c, 1f to 0f).map { (x, dark) ->
        x to Color.Black.copy(alpha = dark)
      }
  return if (side) Brush.horizontalGradient(*stops.toTypedArray())
  else Brush.verticalGradient(*stops.map { (y, dark) -> 1 - y to dark }.reversed().toTypedArray())
}

/** Darker towards where the words are, so that they can be read on any photo. */
@Composable
private fun BoxScope.Shade(l: SaverLook, wide: Boolean) {
  if (wide && l.face == SaverFace.Stacked) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(0.62f).background(shade(l.bright, true)))
  } else {
    val tall = l.face == SaverFace.Large || l.face == SaverFace.Stacked || !wide && l.player != null
    Box(
        Modifier.align(Alignment.BottomCenter)
            .fillMaxWidth()
            .fillMaxHeight(if (tall) 0.78f else 0.56f)
            .background(shade(l.bright, false)))
  }
}

// --- the four, each way up -------------------------------------------------------

@Composable
private fun BoxScope.Across(l: SaverLook) {
  val music = @Composable { l.player?.let { Playing(it, 480.dp) } }
  val sky = @Composable { l.weather?.let { Sky(it) } }
  if (l.face == SaverFace.Stacked) {
    Box(Modifier.padding(start = 56.dp, top = 48.dp)) { l.player?.let { Playing(it, 760.dp) } }
    Column(
        Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)) {
          Tower(l.clock)
          Day(l.clock)
          sky()
        }
    return
  }
  Row(
      Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 56.dp, end = 56.dp, bottom = 48.dp),
      Arrangement.SpaceBetween,
      Alignment.Bottom) {
        when (l.face) {
          SaverFace.Large -> {
            Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
              Time(l.clock, 290)
              Label("${l.clock.day} ${l.clock.date}", 40, 1.2f)
            }
            Column(Modifier.weight(1f).padding(start = 48.dp), Arrangement.spacedBy(32.dp), Alignment.End) {
              l.player?.let { Playing(it, 560.dp) }
              sky()
            }
          }
          SaverFace.Hands -> {
            Hands(l.clock)
            Column(Modifier.weight(1f).padding(start = 48.dp), Arrangement.spacedBy(24.dp)) {
              Day(l.clock)
              sky()
            }
            music()
          }
          else -> {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
              Time(l.clock, 168)
              Day(l.clock)
            }
            // The song above the weather, with all the room beside the clock for its whole name.
            Column(
                Modifier.weight(1f).padding(start = 56.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(28.dp)) {
                  l.player?.let { Playing(it, 720.dp) }
                  sky()
                }
          }
        }
      }
}

@Composable
private fun BoxScope.Upright(l: SaverLook) {
  val music = @Composable { most: Dp -> l.player?.let { Playing(it, most) } }
  Column(
      Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(52.dp),
      verticalArrangement = Arrangement.spacedBy(36.dp)) {
        if (l.face == SaverFace.Large) {
          Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Time(l.clock, 280)
            Label("${l.clock.day} ${l.clock.date}", 40, 1.2f)
          }
          if (l.weather != null || l.player != null) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
              l.weather?.let { Sky(it) }
              music(330.dp)
            }
          }
          return@Column
        }
        music(696.dp)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(28.dp), Alignment.Bottom) {
          when (l.face) {
            SaverFace.Stacked -> {
              Tower(l.clock)
              Column(Modifier.weight(1f), Arrangement.spacedBy(28.dp)) {
                Column {
                  Label(l.clock.day, 32, 1.2f)
                  Label(l.clock.date, 32, 1.2f)
                }
                l.weather?.let { Sky(it) }
              }
            }
            SaverFace.Hands -> {
              Hands(l.clock)
              Column(Modifier.weight(1f), Arrangement.spacedBy(24.dp)) {
                Day(l.clock)
                l.weather?.let { Sky(it) }
              }
            }
            else -> {
              Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Time(l.clock, 168)
                Day(l.clock)
              }
              Box(Modifier.weight(1f), Alignment.BottomEnd) { l.weather?.let { Sky(it) } }
            }
          }
        }
      }
}

/** Until there is a photo: the clock on Home's own background. */
@Composable
private fun BoxScope.Plain(l: SaverLook, wide: Boolean) {
  val c = LocalHubColours.current
  val time = @Composable {
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
      Time(l.clock, if (wide) 290 else 280)
      Label("${l.clock.day} ${l.clock.date}", 40, 1.2f)
    }
  }
  if (wide) {
    Row(
        Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 56.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically) {
          time()
          l.weather?.let { w ->
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(14.dp)) {
              Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                HubGlyph(weatherIcon(w.code, w.day), 100.dp, 1.1f, c.ink)
                Label("${w.temp}°", 140, 0.85f, FontWeight.Light, spacing = -0.04f)
              }
              Label(w.condition, 30, 1.25f)
              Label(w.range, 24, 1.25f, colour = c.inkMuted)
            }
          }
        }
    return
  }
  Column(
      Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 52.dp),
      verticalArrangement = Arrangement.spacedBy(72.dp)) {
        time()
        l.weather?.let { w ->
          Row(
              Modifier.fitWidth(),
              horizontalArrangement = Arrangement.spacedBy(24.dp),
              verticalAlignment = Alignment.CenterVertically) {
                HubGlyph(weatherIcon(w.code, w.day), 88.dp, 1.2f, c.ink)
                Label("${w.temp}°", 112, 0.85f, FontWeight.Light, spacing = -0.04f)
                Column {
                  Label(w.condition, 30, 1.25f)
                  Label(w.range, 24, 1.25f, colour = c.inkMuted)
                }
              }
        }
      }
}

// --- pieces ----------------------------------------------------------------------

@Composable
private fun Time(c: ClockText, size: Int) =
    Label(
        "${c.hour}:${c.minute}",
        size,
        0.8f,
        FontWeight.Light,
        spacing = -0.05f,
        modifier = Modifier.offset(x = (-size / 20).dp))

@Composable
private fun Tower(c: ClockText) =
    Column(Modifier.offset(x = (-10).dp), Arrangement.spacedBy(20.dp)) {
      Label(c.hour, 248, 0.8f, FontWeight.Light, spacing = -0.05f)
      Label(c.minute, 248, 0.8f, FontWeight.Light, spacing = -0.05f)
    }

@Composable private fun Day(c: ClockText) = Label("${c.day} ${c.date}", 32, 1.2f)

@Composable
private fun Hands(c: ClockText) {
  val ink = LocalHubColours.current.ink
  val minute = c.minute.toIntOrNull() ?: 0
  val hour = (c.hour.toIntOrNull() ?: 0) % 12
  Canvas(Modifier.size(248.dp).semantics { contentDescription = "${c.hour}:${c.minute}" }) {
    val u = size.width / 200f
    drawCircle(Color.Black.copy(alpha = 0.55f))
    fun hand(turn: Float, from: Float, to: Float, width: Float) =
        rotate(turn) {
          drawLine(ink, Offset(100 * u, from * u), Offset(100 * u, to * u), width * u, StrokeCap.Round)
        }
    for (i in 0 until 12) {
      if (i % 3 == 0) hand(i * 30f, 14f, 30f, 4f) else hand(i * 30f, 14f, 21f, 2.5f)
    }
    hand(hour * 30f + minute / 2f, 100f, 54f, 8f)
    hand(minute * 6f, 100f, 30f, 5f)
    drawCircle(ink, 5 * u)
  }
}

@Composable
private fun Sky(w: HubWeather) =
    Row(
        Modifier.fitWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
          HubGlyph(weatherIcon(w.code, w.day), 72.dp, 1.3f, LocalHubColours.current.ink)
          Label("${w.temp}°", 80, 0.85f, FontWeight.Light, spacing = -0.04f)
          Column {
            Label("High ${w.high}°", 24, 1.3f)
            Label("Low ${w.low}°", 24, 1.3f)
          }
        }

@Composable
private fun Playing(p: PlayerView, most: Dp) {
  val c = LocalHubColours.current
  Row(
      Modifier.widthIn(max = most),
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.4f)),
            Alignment.Center) {
              if (p.art != null)
                  Image(p.art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
              else HubGlyph(HubIcon.Speaker, 40.dp, 1.4f, c.ink)
            }
        Column(Modifier.weight(1f, fill = false)) {
          Words(p.title, 26, FontWeight.Medium)
          if (p.artist.isNotBlank()) Words(p.artist, 24)
        }
      }
}

/** Up to two lines, so a song's whole name fits beside its cover. */
@Composable
private fun Words(text: String, size: Int, weight: FontWeight = FontWeight.Normal) =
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
                lineHeight = (size * 1.3f).sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false)))

@Composable
private fun BoxScope.Countdown(left: String, l: SaverLook, margin: Dp) {
  val c = LocalHubColours.current
  Row(
      Modifier.align(Alignment.TopEnd)
          .padding(top = 40.dp, end = margin)
          .background(
              if (l.night) Color.Transparent
              else if (l.photo) Color.Black.copy(alpha = 0.55f)
              else c.control,
              CircleShape)
          .padding(horizontal = 28.dp, vertical = 14.dp),
      horizontalArrangement = Arrangement.spacedBy(14.dp),
      verticalAlignment = Alignment.CenterVertically) {
        HubGlyph(HubIcon.Timer, 40.dp, 1.5f, c.ink)
        Label(left, 40, 1.2f, FontWeight.Medium)
      }
}

// --- the Portal's side -----------------------------------------------------------

/** Feeds [SaverScreen] on the photo frame, and makes way for the controls. */
@Composable
internal fun Saver(s: PhotoState, onNight: (Boolean) -> Unit) {
  val context = LocalContext.current
  val settings = remember { ScreensaverConfig.load(context) }
  val now by rememberMinute(context)
  val weather = if (settings.showWeather && !s.nightOnly) rememberWeather(context).value else null
  val player = if (settings.showNowPlaying && !s.nightOnly) rememberPlayer(context) else null
  val timer by rememberTimer(context)
  val dark = if (settings.nightWhenDark && !s.nightOnly) rememberDark(rememberLux(context)) else false
  val night = (s.nightOnly || dark && !s.open) && !timer.ringing
  LaunchedEffect(night) { onNight(night) }
  val light = HubCache.light(now)

  if (timer.ringing) {
    TimeUp(light) {
      TimerStore.stopRinging(context)
      TimerAlarm.stop(context)
    }
    return
  }
  if (!s.photo && !night) {
    Box(Modifier.fillMaxSize().background(if (light) HubLight.surface else HubDark.surface))
  }
  AnimatedVisibility(!s.open, enter = fadeIn(tween(220)), exit = fadeOut(tween(220))) {
    SaverScreen(
        SaverLook(
            clockText(now),
            light,
            weather?.takeIf { it.isFresh(now) },
            player,
            SaverFace.byId(settings.hubFace),
            photo = s.photo,
            bright = s.bright,
            night = night,
            timer = timer.left),
        // The clock never sits in quite the same place for long, to spare the screen.
        if (settings.antiBurnIn) AntiBurnIn.shift(now, 3f).let { Offset(it.x, it.y) } else Offset.Zero)
  }
}

private class Timing(val ringing: Boolean = false, val left: String? = null)

@Composable
private fun rememberTimer(context: Context) =
    produceState(Timing(TimerStore.load(context).ringing)) {
      while (true) {
        val t = TimerStore.load(context)
        val seconds = (t.remaining(System.currentTimeMillis()) + 999) / 1000
        value =
            Timing(
                t.ringing,
                if (seconds <= 0) null
                else if (seconds < 3600) "%d:%02d".format(seconds / 60, seconds % 60)
                else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60))
        delay(1000)
      }
    }

/** How light the room is, or null where the Portal cannot tell. */
@Composable
private fun rememberLux(context: Context): Float? =
    produceState<Float?>(null) {
          val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
          val listener =
              object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                  value = e.values.firstOrNull()
                }

                override fun onAccuracyChanged(s: Sensor, accuracy: Int) {}
              }
          sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)?.let {
            sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL)
          }
          awaitDispose { sensors?.unregisterListener(listener) }
        }
        .value

/** The sensor counts in whole lux, and a bright photo alone has it flicker between none and one. */
private const val DARK_BELOW = 2f
/** Well above the glow of the dim clock itself, so the two never take turns. */
private const val LIGHT_FROM = 5f
private const val DARK_FOR_MS = 30_000L
private const val LIGHT_FOR_MS = 3_000L

/** Whether the room is dark, and has been for long enough not to be a hand over the sensor. */
@Composable
internal fun rememberDark(lux: Float?): Boolean {
  var dark by remember { mutableStateOf(false) }
  val turning = lux != null && if (dark) lux >= LIGHT_FROM else lux < DARK_BELOW
  LaunchedEffect(turning, dark) {
    if (!turning) return@LaunchedEffect
    delay(if (dark) LIGHT_FOR_MS else DARK_FOR_MS)
    dark = !dark
  }
  return dark
}

/** Turns the screen down for the dim clock, and back up after. */
fun dim(window: Window?, night: Boolean, context: Context) {
  val look = window?.attributes ?: return
  look.screenBrightness =
      if (night) ScreensaverConfig.load(context).nightBrightness / 100f
      else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
  window.attributes = look
  // An activity passes that on to the screen, but a screensaver has to be told to.
  val view = window.decorView
  if (view.isAttachedToWindow) runCatching { window.windowManager.updateViewLayout(view, look) }
}
