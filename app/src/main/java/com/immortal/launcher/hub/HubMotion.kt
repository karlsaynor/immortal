/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sign
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// How things move. All of it follows the system's animation setting, so it can be switched off.

/** Where a strip of things [pitch] apart should come to rest, given where it would stop by itself. */
internal fun restingPlace(at: Float, velocity: Float, pitch: Float, end: Float): Float {
  if (pitch <= 0f) return at
  val place =
      when {
        velocity > 0 -> ceil(at / pitch)
        velocity < 0 -> floor(at / pitch)
        else -> round(at / pitch)
      } * pitch
  // The end is a resting place of its own, whether or not it lines up.
  return if (velocity >= 0 && end - at < pitch / 2) end else place.coerceIn(0f, end)
}

/** Flicks that glide to a stop with something lined up at the edge, never halfway. */
@Composable
internal fun gliding(scroll: ScrollState, pitch: Float): FlingBehavior =
    rememberSnapFlingBehavior(
        remember(scroll, pitch) {
          object : SnapLayoutInfoProvider {
            override fun calculateApproachOffset(velocity: Float, decayOffset: Float) =
                (abs(decayOffset) - pitch).coerceAtLeast(0f) * decayOffset.sign

            override fun calculateSnapOffset(velocity: Float) =
                scroll.value.toFloat().let {
                  restingPlace(it, velocity, pitch, scroll.maxValue.toFloat()) - it
                }
          }
        })

/** How far past the edge of a [width] wide view something is, from 0 to 1 for right off it. */
internal fun pastEdge(left: Float, size: Float, width: Float): Float =
    (maxOf(-left, left + size - width) / size).coerceIn(0f, 1f)

/** Gives a little when pulled past the end, then springs back. */
internal fun Modifier.springy(way: Orientation): Modifier = composed {
  val pull = remember { Animatable(0f) }
  val scope = rememberCoroutineScope()
  val across = way == Orientation.Horizontal
  val connection =
      remember(way) {
        object : NestedScrollConnection {
          private fun of(o: Offset) = if (across) o.x else o.y

          private fun used(amount: Float) = if (across) Offset(amount, 0f) else Offset(0f, amount)

          // Going back the other way first takes up the slack.
          override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val move = of(available)
            val now = pull.value
            if (now == 0f || move.sign == now.sign || source != NestedScrollSource.UserInput) return Offset.Zero
            val next = if (abs(move) > abs(now)) 0f else now + move
            scope.launch { pull.snapTo(next) }
            return used(next - now)
          }

          override fun onPostScroll(
              consumed: Offset,
              available: Offset,
              source: NestedScrollSource,
          ): Offset {
            if (source != NestedScrollSource.UserInput || of(available) == 0f) return Offset.Zero
            val move = of(available) * 0.35f / (1 + abs(pull.value) / 60f)
            scope.launch { pull.snapTo(pull.value + move) }
            return used(of(available))
          }

          override suspend fun onPreFling(available: Velocity): Velocity {
            if (pull.value != 0f) pull.animateTo(0f, spring(0.6f, Spring.StiffnessMediumLow))
            return Velocity.Zero
          }
        }
      }
  nestedScroll(connection).graphicsLayer {
    if (across) translationX = pull.value else translationY = pull.value
  }
}

/** Fades a strip out where there is more of it to scroll to. */
internal fun Modifier.fadingEnds(scroll: ScrollState, width: Dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
          drawContent()
          val w = width.toPx()
          fun fade(from: Float, to: Float) =
              drawRect(
                  Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), from, to),
                  blendMode = BlendMode.DstIn)
          if (scroll.canScrollBackward) fade(0f, w)
          if (scroll.canScrollForward) fade(size.width, size.width - w)
        }

/** The same for what scrolls up under a heading. */
internal fun Modifier.fadingTop(scroll: ScrollState, height: Dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
          drawContent()
          // Only as much as has gone, so that it does not come on all at once.
          val h = minOf(scroll.value.toFloat(), height.toPx())
          if (h > 0)
              drawRect(
                  Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, h),
                  blendMode = BlendMode.DstIn)
        }

/** Rises gently into place when first shown, each [order] a moment after the one before. */
internal fun Modifier.arriving(order: Int): Modifier = composed {
  val shown = remember { Animatable(0f) }
  LaunchedEffect(Unit) {
    delay(order * 50L)
    shown.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
  }
  graphicsLayer {
    alpha = shown.value
    translationY = (1 - shown.value) * 28f
  }
}

/** Breathes while something is on its way. */
internal fun Modifier.breathing(on: Boolean): Modifier =
    if (!on) this
    else
        composed {
          val breath by
              rememberInfiniteTransition("breathing")
                  .animateFloat(
                      1f, 0.55f, infiniteRepeatable(tween(650), RepeatMode.Reverse), "breath")
          graphicsLayer { alpha = breath }
        }
