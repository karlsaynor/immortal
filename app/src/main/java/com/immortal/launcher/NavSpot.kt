/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher

import kotlin.math.roundToInt

enum class NavEdge {
  LEFT,
  RIGHT,
  TOP,
  BOTTOM;

  /** Buttons stack down the side edges and run along the top and bottom ones. */
  val vertical: Boolean
    get() = this == LEFT || this == RIGHT
}

/**
 * Where the floating [NavControl] rests: an edge, and how far along it (0..1) the control's centre
 * sits. Stored as a fraction so the place survives a rotation. Pure, so it is unit-tested.
 */
data class NavSpot(val edge: NavEdge, val along: Float) {

  /** Top-left corner for a [w] x [h] control on a [screenW] x [screenH] screen. */
  fun origin(screenW: Int, screenH: Int, w: Int, h: Int, margin: Int): Pair<Int, Int> {
    fun slide(screen: Int, size: Int): Int =
        (along * screen - size / 2f)
            .roundToInt()
            .coerceIn(margin, (screen - size - margin).coerceAtLeast(margin))
    return when (edge) {
      NavEdge.LEFT -> margin to slide(screenH, h)
      NavEdge.RIGHT -> (screenW - w - margin) to slide(screenH, h)
      NavEdge.TOP -> slide(screenW, w) to margin
      NavEdge.BOTTOM -> slide(screenW, w) to (screenH - h - margin)
    }
  }

  fun encode(): String = "${edge.name.lowercase()}:$along"

  companion object {
    val DEFAULT = NavSpot(NavEdge.LEFT, 0.5f)

    /** The resting place for a control let go with its centre at [cx], [cy]. */
    fun snap(cx: Int, cy: Int, screenW: Int, screenH: Int): NavSpot {
      val edge =
          mapOf(
                  NavEdge.LEFT to cx,
                  NavEdge.RIGHT to screenW - cx,
                  NavEdge.TOP to cy,
                  NavEdge.BOTTOM to screenH - cy,
              )
              .minByOrNull { it.value }!!
              .key
      val along = if (edge.vertical) cy / screenH.toFloat() else cx / screenW.toFloat()
      return NavSpot(edge, along.coerceIn(0f, 1f))
    }

    fun decode(s: String?): NavSpot {
      val parts = s?.split(':') ?: return DEFAULT
      val edge = NavEdge.values().firstOrNull { it.name.lowercase() == parts[0] } ?: return DEFAULT
      val along = parts.getOrNull(1)?.toFloatOrNull()?.takeIf { it in 0f..1f } ?: return DEFAULT
      return NavSpot(edge, along)
    }

    /** Home and the screensaver have nothing to go back to. */
    fun shouldShow(enabled: Boolean, onHome: Boolean, dreaming: Boolean): Boolean =
        enabled && !onHome && !dreaming
  }
}
