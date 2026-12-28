/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// A snow globe with a small house in it. Its windows are the real lights, lit when they are and
// switched by a tap, and the sky over it is the one outside: its sun, moon, rain and snow.

internal enum class Falling {
  Nothing,
  Rain,
  Snow,
}

internal fun falling(code: Int?): Falling =
    when (code?.let { weatherIcon(it, true) }) {
      HubIcon.Rain -> Falling.Rain
      HubIcon.Snow -> Falling.Snow
      else -> Falling.Nothing
    }

/** How light it is: 0 at night, 1 by day, turning over the hour around sunrise and sunset. */
internal fun daylight(minute: Int, sunrise: Int, sunset: Int): Float =
    (min(minute - (sunrise - 30), sunset + 30 - minute) / 60f).coerceIn(0f, 1f)

/** How far the sun has come from rising to setting or, once it has set, the moon after it. */
internal fun acrossTheSky(minute: Int, sunrise: Int, sunset: Int): Float =
    if (isLight(minute, sunrise, sunset)) (minute - sunrise) / (sunset - sunrise).toFloat()
    else ((minute - sunset + 1440) % 1440) / (1440 - sunset + sunrise).coerceAtLeast(1).toFloat()

/** Home's own lights, three to a floor from the ground up, with any odd ones in the attic. */
internal fun floors(devices: List<HubDevice>): List<List<HubDevice>> {
  val shown = onHome(devices).take(9)
  val attic = shown.size % 3
  return listOf(shown.take(attic)).filter { it.isNotEmpty() } + shown.drop(attic).chunked(3)
}

/** Flakes in a globe of radius 1 about 0, 0, with y downwards. */
internal class Snow(val count: Int, seed: Int) {
  private val random = Random(seed)
  val x = FloatArray(count)
  val y = FloatArray(count)
  val size = FloatArray(count) { 0.5f + random.nextFloat() }
  val resting = BooleanArray(count)
  private val vx = FloatArray(count)
  private val vy = FloatArray(count)
  private var time = 0f

  init {
    for (i in 0 until count) scatter(i, -0.9f, 0.5f)
  }

  val moving: Boolean
    get() = resting.any { !it }

  private fun scatter(i: Int, top: Float, bottom: Float) {
    y[i] = top + random.nextFloat() * (bottom - top)
    x[i] = (random.nextFloat() * 2 - 1) * 0.95f * sqrt(1 - y[i] * y[i])
    vx[i] = 0f
    vy[i] = 0f
    resting[i] = false
  }

  /** [falling] keeps it snowing: what lands starts again from the top. */
  fun step(seconds: Float, falling: Boolean) {
    val dt = seconds.coerceIn(0f, 0.05f) // after a pause, carry on rather than leap
    time += dt
    for (i in 0 until count) {
      if (resting[i]) {
        if (falling && random.nextFloat() < dt / 4) scatter(i, -0.95f, -0.8f)
        continue
      }
      // Each soon falls at its own steady speed, swaying as it goes.
      val sway = sin(time * 1.3f + i) * 0.06f
      val slow = min(1f, 1.6f * dt)
      vx[i] += (sway - vx[i]) * slow
      vy[i] += (0.09f + 0.1f * size[i] - vy[i]) * slow
      x[i] += vx[i] * dt
      y[i] += vy[i] * dt
      val out = sqrt(x[i] * x[i] + y[i] * y[i])
      if (out > GLASS) {
        val nx = x[i] / out
        val ny = y[i] / out
        x[i] = nx * GLASS
        y[i] = ny * GLASS
        // It slides round the glass rather than sticking to it.
        val into = vx[i] * nx + vy[i] * ny
        if (into > 0) {
          vx[i] -= into * nx * 1.3f
          vy[i] -= into * ny * 1.3f
        }
      }
      if (y[i] >= ground(x[i])) resting[i] = true
    }
  }

  fun shake() {
    for (i in 0 until count) kick(i, (random.nextFloat() - 0.5f) * 3f, -random.nextFloat() * 3f)
  }

  /** A finger moving by [dx], [dy] through [atX], [atY]. */
  fun stir(atX: Float, atY: Float, dx: Float, dy: Float) {
    for (i in 0 until count) {
      val far = sqrt((x[i] - atX) * (x[i] - atX) + (y[i] - atY) * (y[i] - atY))
      if (far > REACH) continue
      val pull = (1 - far / REACH) * 12f
      kick(i, (dx * pull).coerceIn(-2f, 2f), (dy * pull).coerceIn(-2f, 2f) - 0.3f * random.nextFloat())
    }
  }

  private fun kick(i: Int, dx: Float, dy: Float) {
    if (resting[i]) y[i] = ground(x[i]) - 0.01f
    resting[i] = false
    vx[i] += dx
    vy[i] += dy
  }

  companion object {
    private const val GLASS = 0.97f
    private const val REACH = 0.35f

    /** The top of the snow that lies there: a low mound. */
    fun ground(x: Float): Float = 0.55f + 0.07f * x * x
  }
}

internal data class GlobeState(
    val devices: List<HubDevice>,
    /** The time of day, and the sun's, in minutes since midnight. */
    val minute: Int,
    val sunrise: Int = 8 * 60,
    val sunset: Int = 16 * 60,
    val falling: Falling = Falling.Nothing,
    val playing: Boolean = false,
)

private val WINDOW = 76.dp
private val GAP = 10.dp
private val ROOF = 96.dp
/** How much of the house is down in the snow. */
private val FOOT = 8.dp
private val WALL = Color(0xFF7A4A3A)

@Composable
internal fun SnowGlobe(state: GlobeState, onDevice: (HubDevice) -> Unit, onBack: () -> Unit) {
  val light = daylight(state.minute, state.sunrise, state.sunset)
  val colours = if (light > 0.5f) HubLight else HubDark
  val snow = remember { Snow(260, 7) }
  // Everything that moves is drawn from this, so a frame redraws the globe without laying it out again.
  var frame by remember { mutableLongStateOf(0L) }
  var stirred by remember { mutableStateOf(true) }
  val shake = {
    snow.shake()
    stirred = true
  }
  val busy = stirred || state.playing || state.falling != Falling.Nothing
  val snowing by rememberUpdatedState(state.falling == Falling.Snow)
  LaunchedEffect(busy) {
    var last = 0L
    while (busy) {
      withInfiniteAnimationFrameNanos { now ->
        if (last != 0L) snow.step((now - last) / 1e9f, snowing)
        last = now
        frame = now
      }
      if (stirred && !snow.moving) stirred = false
    }
  }
  OnShaken(shake)
  var touched by remember { mutableStateOf<String?>(null) }

  BoxWithConstraints(Modifier.fillMaxSize().background(colours.surface)) {
    val wide = constraints.maxWidth > constraints.maxHeight
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides colours) {
          val radius = if (wide) 310.dp else 350.dp
          val middle = if (wide) 344.dp else 590.dp
          Box(Modifier.align(Alignment.TopCenter).offset(y = middle - radius).size(radius * 2, radius * 2 + 110.dp)) {
            Canvas(Modifier.size(radius * 2, radius * 2 + 110.dp)) { stand(radius.toPx()) }
            Box(
                Modifier.size(radius * 2).pointerInput(Unit) {
                  detectDragGestures { change, by ->
                    val r = size.width / 2f
                    snow.stir(change.position.x / r - 1, change.position.y / r - 1, by.x / r, by.y / r)
                    stirred = true
                  }
                }) {
                  val lit = state.devices.any { it.state == DeviceState.ON }
                  val floors = floors(state.devices)
                  Canvas(Modifier.fillMaxSize()) { inGlass { sky(state, light) } }
                  House(floors, radius, onDevice) { touched = it.id }
                  // Over the house, and letting touches through to it.
                  val points = remember { FloatArray(snow.count * 2) }
                  val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
                  Canvas(Modifier.fillMaxSize()) {
                    val seconds = frame / 1_000_000 % 3_600_000 / 1000f
                    inGlass {
                      if (state.playing) notes(seconds, floors.size.coerceAtLeast(2))
                      if (state.falling == Falling.Rain) rain(seconds)
                      drift(light, lit)
                      flakes(snow, points, paint)
                    }
                    glass()
                  }
                }
            val said = state.devices.firstOrNull { it.id == touched }?.let { "${it.fullName}, ${it.label}" }
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).width(330.dp),
                contentAlignment = Alignment.Center) {
                  Words(
                      said ?: if (state.devices.isEmpty()) "Shake me" else "Shake me, or tap a window",
                      24,
                      Color(0xFFF3E3C3),
                      weight = FontWeight.Medium,
                      align = TextAlign.Center,
                      lines = 1)
                }
          }
          Box(Modifier.padding(start = if (wide) 56.dp else 52.dp, top = 32.dp)) { Navigation(onBack) }
          Box(Modifier.align(Alignment.TopEnd).padding(end = if (wide) 56.dp else 52.dp, top = 32.dp)) {
            Pill("Shake", HubIcon.Snow, onPress = shake)
          }
        }
  }
}

/** The Portal itself being shaken or knocked, where it can tell. */
@Composable
private fun OnShaken(onShaken: () -> Unit) {
  val context = LocalContext.current
  val told by rememberUpdatedState(onShaken)
  DisposableEffect(Unit) {
    val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    val sensor = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val listener =
        object : SensorEventListener {
          private var before: FloatArray? = null

          override fun onSensorChanged(e: SensorEvent) {
            val was = before
            before = e.values.clone()
            if (was != null && (0..2).sumOf { abs(e.values[it] - was[it]).toDouble() } > KNOCK) told()
          }

          override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
    if (sensor != null) sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    onDispose { sensors?.unregisterListener(listener) }
  }
}

private const val KNOCK = 4.0

@Composable
private fun House(
    floors: List<List<HubDevice>>,
    radius: Dp,
    onDevice: (HubDevice) -> Unit,
    onTouched: (HubDevice) -> Unit,
) {
  val rows = floors.size.coerceAtLeast(2)
  val wide = WINDOW * 3 + GAP * 4
  val tall = WINDOW * rows + GAP * (rows + 1)
  // Stands a little into the snow, which is drawn over its foot.
  val top = radius * (1 + Snow.ground(0f)) + FOOT - tall
  Box(Modifier.offset(radius - wide / 2 - 24.dp, top - ROOF).size(wide + 48.dp, tall + ROOF)) {
    Canvas(Modifier.fillMaxSize()) {
      val eaves = ROOF.toPx()
      val side = 24.dp.toPx()
      drawRect(Color(0xFF5C3429), Offset(size.width * 0.70f, eaves * 0.02f), Size(34.dp.toPx(), eaves))
      drawRoundRect(Color(0xFFF4F8FC), Offset(size.width * 0.70f - 4.dp.toPx(), -4.dp.toPx()), Size(42.dp.toPx(), 12.dp.toPx()), CornerRadius(6.dp.toPx()))
      drawRect(Brush.horizontalGradient(listOf(WALL, Color(0xFF633A2D))), Offset(side, eaves), Size(size.width - side * 2, size.height - eaves))
      if (floors.isEmpty()) {
        // No lights to show, so somebody's front door instead.
        val door = Size(64.dp.toPx(), 112.dp.toPx())
        val at = Offset(center.x - door.width / 2, size.height - door.height)
        drawRoundRect(Color(0xFF1C655B), at, door, CornerRadius(6.dp.toPx()))
        drawRoundRect(Color(0xFFEADBC4), at, door, CornerRadius(6.dp.toPx()), Stroke(4.dp.toPx()))
        drawCircle(Color(0xFFFFD98A), 4.dp.toPx(), at + Offset(door.width * 0.8f, door.height * 0.55f))
      }
      val roof =
          Path().apply {
            moveTo(0f, eaves + 6.dp.toPx())
            lineTo(size.width / 2, 0f)
            lineTo(size.width, eaves + 6.dp.toPx())
            close()
          }
      drawPath(roof, Color(0xFF4A2A22))
      // Snow lying on it, thicker towards the eaves.
      drawPath(
          Path().apply {
            moveTo(-4.dp.toPx(), eaves + 8.dp.toPx())
            lineTo(size.width / 2, -8.dp.toPx())
            lineTo(size.width + 4.dp.toPx(), eaves + 8.dp.toPx())
            quadraticTo(size.width * 0.86f, eaves * 0.98f, size.width * 0.78f, eaves * 0.76f)
            quadraticTo(size.width * 0.64f, eaves * 0.60f, size.width / 2, eaves * 0.28f)
            quadraticTo(size.width * 0.36f, eaves * 0.60f, size.width * 0.22f, eaves * 0.76f)
            quadraticTo(size.width * 0.14f, eaves * 0.98f, -4.dp.toPx(), eaves + 8.dp.toPx())
            close()
          },
          Color(0xFFF4F8FC))
    }
    floors.forEachIndexed { row, lights ->
      val spare = (WINDOW + GAP) * (3 - lights.size) / 2
      lights.forEachIndexed { i, d ->
        val x = 24.dp + GAP + spare + (WINDOW + GAP) * i
        val y = ROOF + GAP + (WINDOW + GAP) * (row + rows - floors.size)
        Window(d, Modifier.offset(x, y)) {
          onTouched(d)
          onDevice(d)
        }
      }
    }
  }
}

@Composable
private fun Window(d: HubDevice, modifier: Modifier, onPress: () -> Unit) {
  val on = d.state == DeviceState.ON
  val glow = Color(0xFF000000 or (d.colour ?: HubColour.Warm).rgb.toLong())
  val pane by animateColorAsState(if (on) glow else Color(0xFF1B2436), tween(450), label = "window")
  Box(
      modifier
          .size(WINDOW)
          .press(RoundedCornerShape(8.dp), onPress = onPress)
          .semantics { contentDescription = "${d.fullName}, ${d.label}" }) {
        Canvas(Modifier.fillMaxSize()) {
          if (on)
              drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent)), size.width * 0.72f)
          val inset = 9.dp.toPx()
          val at = Offset(inset, inset)
          val glass = Size(size.width - inset * 2, size.height - inset * 2)
          val round = CornerRadius(4.dp.toPx())
          drawRoundRect(pane, at, glass, round)
          val frame = Color(0xFFEADBC4)
          val bar = 4.dp.toPx()
          drawLine(frame, Offset(center.x, inset), Offset(center.x, size.height - inset), bar)
          drawLine(frame, Offset(inset, center.y), Offset(size.width - inset, center.y), bar)
          drawRoundRect(frame, at, glass, round, Stroke(bar))
          if (d.state == DeviceState.OFFLINE) {
            // Out of reach, so boarded up.
            val board = Color(0xFF9A7250)
            drawLine(board, Offset(inset, inset), Offset(size.width - inset, size.height - inset), 10.dp.toPx(), StrokeCap.Round)
            drawLine(board, Offset(size.width - inset, inset), Offset(inset, size.height - inset), 10.dp.toPx(), StrokeCap.Round)
          }
          drawRoundRect(
              Color(0xFFF4F8FC),
              Offset(inset - 3.dp.toPx(), size.height - inset - 2.dp.toPx()),
              Size(glass.width + 6.dp.toPx(), 6.dp.toPx()),
              CornerRadius(3.dp.toPx()))
        }
      }
}

// --- what is drawn, from the middle of the glass ---------------------------------

private fun DrawScope.inGlass(draw: DrawScope.() -> Unit) =
    clipPath(Path().apply { addOval(Rect(center, size.minDimension / 2)) }) { draw() }

private fun DrawScope.at(x: Float, y: Float) = Offset(center.x + x * size.width / 2, center.y + y * size.width / 2)

private fun DrawScope.sky(state: GlobeState, light: Float) {
  val dull = if (state.falling == Falling.Nothing) 0f else 0.55f
  val grey = lerp(Color(0xFF1C222C), Color(0xFFB4C0CA), light)
  val high = lerp(lerp(Color(0xFF0B1430), Color(0xFF79B4DF), light), grey, dull)
  val low = lerp(lerp(Color(0xFF2B4270), Color(0xFFDCEEF7), light), grey, dull)
  val turning = 1 - abs(light * 2 - 1) // most at sunrise and sunset
  drawRect(Brush.verticalGradient(listOf(high, lerp(low, Color(0xFFF2A06A), turning * (1 - dull))), endY = size.height * 0.8f))
  if (dull == 0f && light < 1f) {
    val stars = Random(3)
    repeat(70) {
      val r = (0.8f + stars.nextFloat() * 1.6f).dp.toPx()
      drawCircle(Color.White.copy(alpha = (0.3f + stars.nextFloat() * 0.6f) * (1 - light)), r, at(stars.nextFloat() * 2 - 1, stars.nextFloat() * 1.4f - 1))
    }
  }
  if (dull > 0f) return
  val p = acrossTheSky(state.minute, state.sunrise, state.sunset)
  val place = at(-0.85f + 1.7f * p, 0.15f - 0.9f * sin(PI * p).toFloat())
  val r = size.width * 0.05f
  if (isLight(state.minute, state.sunrise, state.sunset)) {
    drawCircle(Brush.radialGradient(listOf(Color(0x88FFE9A8), Color.Transparent), place, r * 3), r * 3, place)
    drawCircle(Color(0xFFFFE08A), r, place)
  } else {
    drawCircle(Brush.radialGradient(listOf(Color(0x44DCE6FF), Color.Transparent), place, r * 3), r * 3, place)
    drawCircle(Color(0xFFF1F0E4), r, place)
    drawCircle(Color(0x22808890), r * 0.25f, place + Offset(-r * 0.3f, -r * 0.2f))
    drawCircle(Color(0x22808890), r * 0.16f, place + Offset(r * 0.35f, r * 0.3f))
  }
}

/** The snow on the ground, warmer in front of a house with its lights on. */
private fun DrawScope.drift(light: Float, lit: Boolean) {
  val ground =
      Path().apply {
        moveTo(at(-1f, Snow.ground(-1f)).x, at(-1f, Snow.ground(-1f)).y)
        for (i in -19..20) at(i / 20f, Snow.ground(i / 20f)).let { lineTo(it.x, it.y) }
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
      }
  drawPath(ground, lerp(Color(0xFF9FB2D0), Color(0xFFF7FAFD), light))
  if (lit) {
    val place = at(0f, 0.62f)
    clipPath(ground) {
      drawCircle(Brush.radialGradient(listOf(Color(0xFFFFCB85).copy(alpha = 0.66f - 0.5f * light), Color.Transparent), place, size.width * 0.34f), size.width * 0.34f, place)
    }
  }
}

private fun DrawScope.flakes(snow: Snow, points: FloatArray, paint: Paint) {
  paint.color = android.graphics.Color.WHITE
  // Three sizes, each drawn in one go.
  for (band in 0..2) {
    var n = 0
    for (i in 0 until snow.count) {
      if (((snow.size[i] - 0.5f) * 3).toInt().coerceAtMost(2) != band) continue
      points[n++] = center.x + snow.x[i] * size.width / 2
      points[n++] = center.y + snow.y[i] * size.width / 2
    }
    paint.strokeWidth = (3.5f + band * 2f).dp.toPx()
    drawContext.canvas.nativeCanvas.drawPoints(points, 0, n, paint)
  }
}

private fun DrawScope.rain(seconds: Float) {
  val drops = Random(5)
  repeat(70) {
    val x = drops.nextFloat() * 2 - 1
    val y = (drops.nextFloat() + seconds * (0.7f + drops.nextFloat() * 0.4f)) % 1f * 1.7f - 1f
    drawLine(Color(0x99CFE0F2), at(x, y), at(x - 0.012f, y + 0.07f), 2.dp.toPx(), StrokeCap.Round)
  }
}

/** Whatever is playing, coming out of the chimney. */
private fun DrawScope.notes(seconds: Float, rows: Int) {
  val house = (WINDOW * rows + GAP * (rows + 1) + ROOF).toPx()
  val chimney = Offset(center.x + 78.dp.toPx(), at(0f, Snow.ground(0f)).y + FOOT.toPx() - house)
  repeat(3) {
    val p = (seconds / 4f + it / 3f) % 1f
    val head = chimney + Offset((sin(p * 7f + it) * 14 + p * 40).dp.toPx(), (-14 - p * 90).dp.toPx())
    val ink = Color(0xFFFFE3AE).copy(alpha = min(1f, (1 - p) * 2))
    val r = 6.dp.toPx()
    drawCircle(ink, r, head)
    drawLine(ink, head + Offset(r * 0.8f, 0f), head + Offset(r * 0.8f, -r * 4), r * 0.4f, StrokeCap.Round)
    drawLine(ink, head + Offset(r * 0.8f, -r * 4), head + Offset(r * 2.2f, -r * 3), r * 0.5f, StrokeCap.Round)
  }
}

private fun DrawScope.glass() {
  val r = size.width / 2
  drawCircle(Brush.radialGradient(0.82f to Color.Transparent, 1f to Color(0x55DCEBFF)), r)
  drawCircle(Color(0x99E8F2FF), r - 1.5f.dp.toPx(), style = Stroke(3.dp.toPx()))
  drawArc(
      Color.White.copy(alpha = 0.45f), 198f, 42f, false,
      Offset(r * 0.09f, r * 0.09f), Size(r * 1.82f, r * 1.82f),
      style = Stroke(10.dp.toPx(), cap = StrokeCap.Round))
}

/** The wooden stand the glass sits in, down to the end of the canvas. */
private fun DrawScope.stand(radius: Float) {
  val top = radius * 2 - 44.dp.toPx()
  val shape =
      Path().apply {
        moveTo(center.x - 185.dp.toPx(), top)
        lineTo(center.x + 185.dp.toPx(), top)
        lineTo(center.x + 215.dp.toPx(), size.height)
        lineTo(center.x - 215.dp.toPx(), size.height)
        close()
      }
  drawPath(shape, Brush.verticalGradient(listOf(Color(0xFF6B4027), Color(0xFF3E2416)), top, size.height))
  drawRoundRect(
      Color(0xFF7D4D31),
      Offset(center.x - 228.dp.toPx(), size.height - 14.dp.toPx()),
      Size(456.dp.toPx(), 14.dp.toPx()),
      CornerRadius(7.dp.toPx()))
}
