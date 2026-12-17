/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import org.junit.Assert.assertEquals
import org.junit.Test

class HubMotionTest {
  @Test
  fun flicks_comeToRestLinedUp_inTheDirectionOfTheFlick() {
    assertEquals(200f, restingPlace(120f, 50f, 100f, 950f), 0f)
    assertEquals(100f, restingPlace(120f, -50f, 100f, 950f), 0f)
    assertEquals(100f, restingPlace(120f, 0f, 100f, 950f), 0f)
    assertEquals(200f, restingPlace(160f, 0f, 100f, 950f), 0f)
  }

  @Test
  fun theLastOne_canAlwaysBeReached() {
    assertEquals(950f, restingPlace(950f, 0f, 100f, 950f), 0f)
    assertEquals(950f, restingPlace(930f, 10f, 100f, 950f), 0f)
    assertEquals(900f, restingPlace(940f, -10f, 100f, 950f), 0f)
    assertEquals(0f, restingPlace(0f, 0f, 100f, 0f), 0f)
  }

  @Test
  fun onlyWhatIsOffTheEdge_shrinks() {
    assertEquals(0f, pastEdge(0f, 100f, 500f), 0f)
    assertEquals(0f, pastEdge(400f, 100f, 500f), 0f)
    assertEquals(0.5f, pastEdge(450f, 100f, 500f), 0f)
    assertEquals(0.25f, pastEdge(-25f, 100f, 500f), 0f)
    assertEquals(1f, pastEdge(900f, 100f, 500f), 0f)
  }
}
