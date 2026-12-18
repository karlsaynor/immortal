/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppColoursTest {
  private val size = 100

  private fun icon(paint: (x: Int, y: Int) -> Int) = IntArray(size * size) { paint(it % size, it / size) }

  private fun inRoundedSquare(x: Int, y: Int, r: Int = 22): Boolean {
    val cx = x.coerceIn(r, size - 1 - r)
    val cy = y.coerceIn(r, size - 1 - r)
    return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r
  }

  @Test
  fun aBlackSquareIcon_givesBlack() {
    assertEquals(0xFF000000.toInt(), iconBackground(icon { _, _ -> 0xFF000000.toInt() }, size, size))
  }

  @Test
  fun roundedCorners_doNotCount() {
    val netflix = icon { x, y -> if (inRoundedSquare(x, y)) 0xFF141414.toInt() else 0 }
    assertEquals(0xFF141414.toInt(), iconBackground(netflix, size, size))
  }

  @Test
  fun aGentleGradient_givesItsMiddle() {
    val aurora = icon { x, _ -> android_rgb(60 + x / 2, 70, 200) }
    val c = iconBackground(aurora, size, size)!!
    assertTrue((c shr 16 and 0xFF) in 70..115)
    assertEquals(200, c and 0xFF)
  }

  @Test
  fun aLogoWithNoBackground_hasNone() {
    // A round, many-coloured mark on nothing, like a browser's.
    val browser =
        icon { x, y ->
          val dx = x - 50
          val dy = y - 50
          when {
            dx * dx + dy * dy > 48 * 48 -> 0
            dx >= 0 && dy < 0 -> 0xFFDB4437.toInt()
            dx < 0 && dy < 0 -> 0xFF0F9D58.toInt()
            dx < 0 -> 0xFFF4B400.toInt()
            else -> 0xFF4285F4.toInt()
          }
        }
    assertNull(iconBackground(browser, size, size))
    assertNull(iconBackground(icon { _, _ -> 0 }, size, size))
  }

  private fun android_rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
