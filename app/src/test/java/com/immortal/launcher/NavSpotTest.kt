/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Placement and visibility rules for the floating Back/Home control. Portal Mini is 1280x800. */
class NavSpotTest {

  @Test
  fun snap_picksTheNearestEdge() {
    assertEquals(NavEdge.LEFT, NavSpot.snap(100, 400, 1280, 800).edge)
    assertEquals(NavEdge.RIGHT, NavSpot.snap(1200, 400, 1280, 800).edge)
    assertEquals(NavEdge.TOP, NavSpot.snap(640, 60, 1280, 800).edge)
    assertEquals(NavEdge.BOTTOM, NavSpot.snap(640, 760, 1280, 800).edge)
  }

  @Test
  fun snap_remembersHowFarAlongTheEdge() {
    assertEquals(0.25f, NavSpot.snap(10, 200, 1280, 800).along, 0.001f)
    assertEquals(0.5f, NavSpot.snap(640, 790, 1280, 800).along, 0.001f)
  }

  @Test
  fun snap_survivesADragOffTheScreen() {
    val spot = NavSpot.snap(-50, 2000, 1280, 800)
    assertTrue(spot.along in 0f..1f)
  }

  @Test
  fun origin_sitsAgainstItsEdgeInsideTheMargin() {
    assertEquals(8 to 320, NavSpot(NavEdge.LEFT, 0.5f).origin(1280, 800, 84, 160, 8))
    assertEquals(1188 to 320, NavSpot(NavEdge.RIGHT, 0.5f).origin(1280, 800, 84, 160, 8))
    assertEquals(560 to 8, NavSpot(NavEdge.TOP, 0.5f).origin(1280, 800, 160, 84, 8))
    assertEquals(560 to 708, NavSpot(NavEdge.BOTTOM, 0.5f).origin(1280, 800, 160, 84, 8))
  }

  @Test
  fun origin_neverLeavesTheScreen_inEitherOrientation() {
    for (edge in NavEdge.values()) for (along in listOf(0f, 1f)) {
      for ((w, h) in listOf(1280 to 800, 800 to 1280)) {
        val (x, y) = NavSpot(edge, along).origin(w, h, 84, 236, 8)
        assertTrue("$edge $along x=$x", x >= 8 && x + 84 <= w - 8)
        assertTrue("$edge $along y=$y", y >= 8 && y + 236 <= h - 8)
      }
    }
  }

  @Test
  fun encode_roundTrips_andBadValuesFallBack() {
    val spot = NavSpot(NavEdge.TOP, 0.25f)
    assertEquals(spot, NavSpot.decode(spot.encode()))
    listOf(null, "", "left", "middle:0.5", "left:abc", "left:NaN").forEach {
      assertEquals("for '$it'", NavSpot.DEFAULT, NavSpot.decode(it))
    }
  }

  @Test
  fun hidden_whenOff_onHome_orDuringTheScreensaver() {
    assertTrue(NavSpot.shouldShow(enabled = true, onHome = false, dreaming = false))
    assertFalse(NavSpot.shouldShow(enabled = false, onHome = false, dreaming = false))
    assertFalse(NavSpot.shouldShow(enabled = true, onHome = true, dreaming = false))
    assertFalse(NavSpot.shouldShow(enabled = true, onHome = false, dreaming = true))
  }
}
