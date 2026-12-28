/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.graphics.Paint
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// Not in Apps, nor anywhere else: hold the time on Home and the sky opens. A tap sends a firework up,
// now and then the sparks write the time, and at midnight on New Year's Eve they know what to do.

/** The time to write, and how many seconds are left of [year]. */
internal data class WallClock(val time: String, val year: Int, val toNewYear: Long)

internal fun wallClock(now: Long, zone: TimeZone = TimeZone.getDefault()): WallClock {
  val c = Calendar.getInstance(zone).apply { timeInMillis = now }
  val year = c.get(Calendar.YEAR)
  val time = "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
  c.clear()
  c.set(year + 1, Calendar.JANUARY, 1)
  return WallClock(time, year, (c.timeInMillis - now + 999) / 1000)
}

/** Midnight on New Year's Eve, which neither the photo frame nor the night clock may cover. */
internal object NewYear {
  @Volatile var showing = false
  internal var clock: () -> Long = System::currentTimeMillis

  /** The last hour of the year and the first two minutes of the next, with the fireworks open. */
  fun holds(now: Long = clock(), zone: TimeZone = TimeZone.getDefault()) =
      showing && (wallClock(now, zone).toNewYear <= 3600 || wallClock(now - 120_000, zone).toNewYear <= 120)
}

private const val GOLD = 0xFFFFC75F
private val PALETTES =
    listOf(
        0xFFFF6B6B to 0xFFFFD93D,
        0xFF5EC8FF to 0xFFF4F9FF,
        0xFFB388FF to 0xFFFF8AC4,
        0xFF6EE7A8 to 0xFFFFF1A8,
        0xFFFF9F55 to 0xFFFF5D8F,
        GOLD to 0xFFFFE9BD)

private enum class Kind {
  Ball,
  Ring,
  Willow,
  Heart,
  Writing,
}

/**
 * One firework, bursting at [x], [y], both in heights of the screen. Where every spark is follows
 * from its age alone, so nothing has to be kept up to date.
 */
internal class Shell
private constructor(
    private val launched: Float,
    val x: Float,
    val y: Float,
    private val kind: Kind,
    private val fuse: Float,
    private val life: Float,
    private val dx: FloatArray,
    private val dy: FloatArray,
    val colours: Pair<Long, Long>,
    val text: String?,
) {
  val count: Int
    get() = dx.size

  fun age(at: Float) = at - launched - fuse

  /** 0 on the ground to 1 as it bursts. */
  fun climb(at: Float) = ((at - launched) / fuse).coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) }

  fun waiting(at: Float) = at < launched

  fun over(at: Float) = age(at) > life

  fun strength(age: Float) = (age / life).coerceIn(0f, 1f).let { 1 - it * it * it }

  /** Writes every spark's place at [age] into [into], x then y. */
  fun place(age: Float, into: FloatArray, stride: Int = 2, from: Int = 0) {
    val t = age.coerceAtLeast(0f)
    val out = 1 - exp(-t * if (kind == Kind.Willow) 2f else 3.6f)
    // Writing hangs there to be read before it falls.
    val falling = if (kind == Kind.Writing) (t - life * 0.6f).coerceAtLeast(0f) else t
    val drop = (if (kind == Kind.Willow) 0.035f else 0.022f) * falling * falling
    var n = from
    for (i in 0 until count) {
      into[n] = x + dx[i] * out
      into[n + 1] = y + dy[i] * out + drop
      n += stride
    }
  }

  companion object {
    fun burst(at: Float, x: Float, y: Float, random: Random, fuse: Float = 0.8f): Shell {
      val kind = listOf(Kind.Ball, Kind.Ball, Kind.Ring, Kind.Willow, Kind.Heart).random(random)
      val size = 0.17f + random.nextFloat() * 0.1f
      val n = if (kind == Kind.Ring || kind == Kind.Heart) 110 else 170
      val dx = FloatArray(n)
      val dy = FloatArray(n)
      val lean = 0.35f + random.nextFloat() * 0.5f
      for (i in 0 until n) {
        val turn = (2 * PI * i / n).toFloat()
        when (kind) {
          Kind.Ring -> {
            // One inside the other, in the two colours.
            val round = if (i < n / 2) size else size * 0.55f
            dx[i] = cos(turn * 2) * round
            dy[i] = sin(turn * 2) * round * lean
          }
          Kind.Heart -> {
            val s = sin(turn)
            dx[i] = s * s * s * size * 0.9f
            dy[i] = -(13 * cos(turn) - 5 * cos(2 * turn) - 2 * cos(3 * turn) - cos(4 * turn)) / 16 * size * 0.9f
          }
          else -> {
            // A ball seen from the side, so fuller towards its edge.
            val up = random.nextFloat() * 2 - 1
            val around = random.nextFloat() * 2 * PI.toFloat()
            val reach = size * (0.85f + random.nextFloat() * 0.15f) * if (kind == Kind.Willow) 1.2f else 1f
            dx[i] = sqrt(1 - up * up) * cos(around) * reach
            dy[i] = up * reach
          }
        }
      }
      val colours = if (kind == Kind.Willow) GOLD to GOLD else PALETTES.random(random)
      return Shell(at, x, y, kind, fuse, if (kind == Kind.Willow) 3.4f else 2.3f, dx, dy, colours, null)
    }

    fun writing(at: Float, text: String, aspect: Float, random: Random, quick: Boolean): Shell {
      val columns = text.length * 6 - 1
      val dot = min(if (quick) 0.055f else 0.034f, aspect * 0.8f / columns)
      val dx = ArrayList<Float>()
      val dy = ArrayList<Float>()
      text.forEachIndexed { at5, letter ->
        FONT[letter]?.forEachIndexed { row, bits ->
          for (column in 0 until 5) {
            if (bits shr (4 - column) and 1 == 0) continue
            // Three sparks to a dot, not quite together, so it glitters rather than looking printed.
            repeat(3) {
              dx += (at5 * 6 + column - (columns - 1) / 2f + (random.nextFloat() - 0.5f) * 0.6f) * dot
              dy += (row - 3 + (random.nextFloat() - 0.5f) * 0.6f) * dot
            }
          }
        }
      }
      return Shell(
          at, aspect / 2, 0.36f, Kind.Writing, if (quick) 0.05f else 0.8f, if (quick) 1.3f else 4.5f,
          dx.toFloatArray(), dy.toFloatArray(), GOLD to 0xFFFFF4D6, text)
    }

    /** Figures five dots wide and seven tall, a row to a number. */
    private val FONT =
        mapOf(
            '0' to intArrayOf(14, 17, 17, 17, 17, 17, 14),
            '1' to intArrayOf(4, 12, 4, 4, 4, 4, 14),
            '2' to intArrayOf(14, 17, 1, 2, 4, 8, 31),
            '3' to intArrayOf(31, 2, 4, 2, 1, 17, 14),
            '4' to intArrayOf(2, 6, 10, 18, 31, 2, 2),
            '5' to intArrayOf(31, 16, 30, 1, 1, 17, 14),
            '6' to intArrayOf(6, 8, 16, 30, 17, 17, 14),
            '7' to intArrayOf(31, 1, 2, 4, 8, 8, 8),
            '8' to intArrayOf(14, 17, 17, 14, 17, 17, 14),
            '9' to intArrayOf(14, 17, 17, 15, 1, 2, 12),
            ':' to intArrayOf(0, 4, 4, 0, 4, 4, 0))
  }
}

/** The display: what is up, and what goes up next. [aspect] is the screen's width in heights. */
internal class Show(private val aspect: Float, seed: Int) {
  private val random = Random(seed)
  private val up = ArrayList<Shell>()
  private var next = 0.4f
  private var writeAt = 4f
  private var counted = 0L
  private var year: Int? = null

  val shells: List<Shell>
    get() = up

  fun launch(at: Float, x: Float, y: Float) {
    add(Shell.burst(at, x, y, random, fuse = 0.55f))
    next = maxOf(next, at + 2.5f) // whoever is tapping has the sky to themselves
  }

  fun write(at: Float, text: String, quick: Boolean = false) = add(Shell.writing(at, text, aspect, random, quick))

  private fun add(shell: Shell) {
    if (up.size >= MOST) up.removeAt(0)
    up += shell
  }

  fun tick(at: Float, now: WallClock) {
    up.removeAll { it.over(at) }
    val before = year
    year = now.year
    if (before != null && now.year > before) {
      up.clear()
      write(at, "${now.year}")
      repeat(MOST - 2) { add(Shell.burst(at + it * 0.22f, anywhere(), 0.12f + random.nextFloat() * 0.45f, random)) }
      next = at + 4.5f
      writeAt = at + 30f
      return
    }
    if (now.toNewYear in 1..10) {
      if (now.toNewYear != counted) write(at, "${now.toNewYear}", quick = true)
      counted = now.toNewYear
      return
    }
    if (at >= writeAt) {
      writeAt = at + 25f
      next = maxOf(next, at + 4.5f)
      // Not just before the count, which needs the sky clear.
      if (now.toNewYear > 16) write(at, now.time)
    }
    if (at >= next) {
      next = at + 0.7f + random.nextFloat() * 1.3f
      add(Shell.burst(at, anywhere(), 0.15f + random.nextFloat() * 0.35f, random))
    }
  }

  private fun anywhere() = aspect * (0.12f + random.nextFloat() * 0.76f)

  companion object {
    const val MOST = 16
  }
}

/** [at] and [wall] hold it at one moment, for its pictures. */
@Composable
internal fun Fireworks(onBack: () -> Unit, at: Float? = null, wall: WallClock? = null) {
  BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF05070F))) {
    val aspect = constraints.maxWidth / constraints.maxHeight.toFloat()
    val show =
        remember(aspect) {
          Show(aspect, if (at == null) System.nanoTime().toInt() else 4).also { s ->
            if (at != null) for (i in 0..(at * 20).toInt()) s.tick(i / 20f, wall!!)
          }
        }
    var seconds by remember { mutableFloatStateOf(at ?: 0f) }
    var clock by remember { mutableStateOf(wall ?: wallClock(System.currentTimeMillis())) }
    var tapped by remember { mutableStateOf(false) }
    if (at == null) {
      LaunchedEffect(show) {
        var first = 0L
        while (true) {
          withInfiniteAnimationFrameNanos { now ->
            if (first == 0L) first = now - (seconds * 1e9f).toLong()
            seconds = (now - first) / 1e9f
            clock = wallClock(System.currentTimeMillis())
            show.tick(seconds, clock)
          }
        }
      }
    }
    val eve = clock.toNewYear < 24 * 3600
    val view = LocalView.current
    DisposableEffect(Unit) {
      NewYear.showing = at == null
      onDispose { NewYear.showing = false }
    }
    // Asked again each minute, and the moment the year turns.
    val awake = remember(clock.time, clock.year) { NewYear.holds() }
    DisposableEffect(awake) {
      view.keepScreenOn = awake
      onDispose { view.keepScreenOn = false }
    }
    val city = remember(aspect) { City(aspect) }
    val sparks = remember { Sparks() }
    Canvas(
        Modifier.fillMaxSize()
            .semantics { contentDescription = "Fireworks" }
            .pointerInput(show) {
              awaitEachGesture {
                val down = awaitFirstDown()
                var last = down.uptimeMillis
                show.launch(seconds, down.position.x / size.height, min(down.position.y / size.height, 0.8f))
                tapped = true
                // Drawing a finger across the sky sends up one after another.
                while (true) {
                  val finger = awaitPointerEvent().changes.firstOrNull { it.pressed } ?: break
                  if (finger.uptimeMillis - last < 160 || (finger.position - down.position).getDistance() < 40) continue
                  last = finger.uptimeMillis
                  show.launch(seconds, finger.position.x / size.height, min(finger.position.y / size.height, 0.8f))
                }
              }
            }) {
          drawRect(Brush.verticalGradient(listOf(Color(0xFF05070F), Color(0xFF141B36))))
          city.stars.forEach { (x, y, a) -> drawCircle(Color.White.copy(alpha = a), size.height * 0.0014f, Offset(x, y) * size.height) }
          val t = seconds
          val busy = show.shells.count { !it.waiting(t) && !it.over(t) } > 5
          show.shells.forEach { if (!it.waiting(t)) with(sparks) { draw(it, t, busy) } }
          city.draw(this)
        }
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides HubDark) {
      Box(Modifier.padding(start = if (aspect > 1) 56.dp else 52.dp, top = 32.dp)) { Navigation(onBack) }
      Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)) {
        val left = clock.toNewYear
        if (eve) Label("New year in %d:%02d:%02d".format(left / 3600, left / 60 % 60, left % 60), 28, 1.3f)
        else if (!tapped) Label("Tap the sky", 28, 1.3f)
      }
    }
  }
}

/** Draws a firework in a few strokes, whatever its size, without making anything new each frame. */
private class Sparks {
  private var lines = FloatArray(0)
  private var trails = FloatArray(0)
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.SQUARE }

  fun DrawScope.draw(shell: Shell, at: Float, busy: Boolean) {
    val h = size.height
    val age = shell.age(at)
    val burst = Offset(shell.x, shell.y) * h
    if (age < 0) {
      val climb = shell.climb(at)
      val y = h + (burst.y - h) * climb
      val tail = h * 0.09f * (1 - climb) + h * 0.01f
      drawLine(
          Brush.verticalGradient(listOf(Color(0xFFFFE2B0), Color.Transparent), y, y + tail),
          Offset(burst.x, y), Offset(burst.x, y + tail), h * 0.005f, StrokeCap.Round)
      return
    }
    if (age < 0.6f) {
      val glow = Color(shell.colours.first).copy(alpha = 0.32f * (1 - age / 0.6f))
      val reach = h * if (busy) 0.18f else 0.4f
      drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent), burst, reach), reach, burst)
    }
    val n = shell.count * 4
    if (lines.size < n) lines = FloatArray(n)
    // Each spark is a bright point, with a faint line behind it to where it was a moment ago.
    if (trails.size < n) trails = FloatArray(n)
    shell.place(age, lines, 4, 0)
    shell.place(age - 0.03f, lines, 4, 2)
    shell.place(age, trails, 4, 0)
    shell.place(age - 0.28f, trails, 4, 2)
    for (i in 0 until n) {
      lines[i] *= h
      trails[i] *= h
    }
    val half = shell.count / 2 * 4
    val strength = shell.strength(age)
    val white = (1 - age * 2.5f).coerceIn(0f, 1f)
    val canvas = drawContext.canvas.nativeCanvas
    for ((colour, from, many) in listOf(Triple(shell.colours.first, 0, half), Triple(shell.colours.second, half, n - half))) {
      val c = lerp(Color(colour), Color.White, white)
      paint.color = c.copy(alpha = 0.3f * strength).toArgb()
      paint.strokeWidth = h * 0.0022f
      canvas.drawLines(trails, from, many, paint)
      // The haze round each spark is what the Portal is slowest at, and is lost in a full sky.
      if (!busy) {
        paint.color = c.copy(alpha = 0.14f * strength).toArgb()
        paint.strokeWidth = h * 0.009f
        canvas.drawLines(lines, from, many, paint)
      }
      paint.color = c.copy(alpha = strength).toArgb()
      paint.strokeWidth = h * 0.0038f
      canvas.drawLines(lines, from, many, paint)
    }
  }
}

/** Rooftops along the bottom, with somebody still up here and there. */
private class City(aspect: Float) {
  private val random = Random(11)
  val stars = List(60) { Triple(random.nextFloat() * aspect, random.nextFloat() * 0.7f, 0.15f + random.nextFloat() * 0.45f) }
  private val roofs = ArrayList<FloatArray>() // left, width, height
  private val lit = ArrayList<Offset>()

  init {
    var x = -0.02f
    while (x < aspect) {
      val w = 0.05f + random.nextFloat() * 0.07f
      val tall = 0.09f + random.nextFloat() * 0.11f
      roofs += floatArrayOf(x, w, tall)
      var wy = 1 - tall + 0.02f
      while (wy < 0.9f) {
        var wx = x + 0.012f
        while (wx < x + w - 0.014f) {
          if (random.nextFloat() < 0.28f) lit += Offset(wx, wy)
          wx += 0.018f
        }
        wy += 0.024f
      }
      x += w + if (random.nextFloat() < 0.3f) 0.008f else 0f
    }
  }

  fun draw(on: DrawScope) =
      with(on) {
        val h = size.height
        roofs.forEach { (x, w, tall) -> drawRect(Color(0xFF090C17), Offset(x * h, h - tall * h), Size(w * h + 1, tall * h)) }
        lit.forEach { drawRect(Color(0xCCFFC98A), it * h, Size(h * 0.007f, h * 0.010f)) }
      }
}
