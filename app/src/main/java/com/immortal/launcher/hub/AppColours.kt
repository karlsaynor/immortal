/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

/**
 * The colour an app icon is set on, so its circle in Apps can be that colour rather than a square
 * sitting in a circle. Read just inside the middle of each edge, clear of rounded or circular
 * corners. Null when the icon has no background of its own there: a mark on nothing, or one whose
 * edges are many colours.
 */
internal fun iconBackground(pixels: IntArray, width: Int, height: Int): Int? {
  val samples = ArrayList<Int>()
  for (i in 0..8) {
    val along = 0.3f + 0.4f * i / 8
    val x = (along * width).toInt()
    val y = (along * height).toInt()
    val nearX = (0.08f * width).toInt()
    val farX = width - 1 - nearX
    val nearY = (0.08f * height).toInt()
    val farY = height - 1 - nearY
    listOf(x to nearY, x to farY, nearX to y, farX to y).forEach { (px, py) -> samples += pixels[py * width + px] }
  }
  if (samples.any { (it ushr 24) < 200 }) return null
  fun channel(shift: Int) = samples.map { it shr shift and 0xFF }
  var colour = 0xFF shl 24
  for (shift in listOf(16, 8, 0)) {
    val c = channel(shift)
    if (c.max() - c.min() > 96) return null
    colour = colour or (c.average().toInt() shl shift)
  }
  return colour
}
