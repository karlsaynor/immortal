/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w1280dp-h800dp-land-mdpi")
class SnowGlobeTest : HubPictures() {
  private fun Snow.run(seconds: Int, falling: Boolean = false) = repeat(seconds * 30) { step(1 / 30f, falling) }

  private fun Snow.inside() = (0 until count).all { x[it] * x[it] + y[it] * y[it] <= 1f }

  @Test
  fun shaken_itFliesAbout_thenSettles_neverLeavingTheGlass() {
    val snow = Snow(200, 1)
    snow.shake()
    assertTrue(snow.moving)
    repeat(40) {
      snow.run(1)
      assertTrue("a flake went through the glass", snow.inside())
    }
    assertFalse("still falling after 40 seconds", snow.moving)
    assertTrue((0 until snow.count).all { snow.y[it] >= Snow.ground(snow.x[it]) - 0.001f })
  }

  @Test
  fun aFinger_stirsOnlyWhatIsNearIt() {
    val snow = Snow(200, 1)
    snow.shake()
    snow.run(40)
    snow.stir(-0.5f, 0.6f, 0.1f, -0.1f)
    val lifted = (0 until snow.count).filter { !snow.resting[it] }
    assertTrue(lifted.isNotEmpty())
    assertTrue(lifted.all { snow.x[it] < 0f })
  }

  @Test
  fun whenItSnowsOutside_itNeverStops() {
    val snow = Snow(200, 1)
    snow.run(60, falling = true)
    assertTrue(snow.moving && snow.inside())
  }

  @Test
  fun aLongPause_doesNoHarm() {
    val snow = Snow(200, 1)
    snow.shake()
    snow.step(30f, false)
    assertTrue(snow.inside())
  }

  @Test
  fun daylight_comesAndGoesWithTheSun() {
    assertEquals(0f, daylight(0, 480, 960), 0f)
    assertEquals(0.5f, daylight(480, 480, 960), 0.01f)
    assertEquals(1f, daylight(720, 480, 960), 0f)
    assertEquals(0.5f, daylight(960, 480, 960), 0.01f)
    assertEquals(0f, daylight(1300, 480, 960), 0f)
  }

  @Test
  fun theSunAndMoon_eachCrossTheSkyOnce() {
    assertEquals(0f, acrossTheSky(480, 480, 960), 0.01f)
    assertEquals(0.5f, acrossTheSky(720, 480, 960), 0.01f)
    assertEquals(0.5f, acrossTheSky(0, 480, 960), 0.01f)
    assertEquals(0.97f, acrossTheSky(450, 480, 960), 0.02f)
  }

  @Test
  fun weather_isOnlyWhatFalls() {
    assertEquals(Falling.Snow, falling(73))
    assertEquals(Falling.Rain, falling(61))
    assertEquals(Falling.Rain, falling(95))
    assertEquals(Falling.Nothing, falling(0))
    assertEquals(Falling.Nothing, falling(null))
  }

  private fun lights(n: Int) =
      List(n) {
        HubDevice("$it", "Lamp $it", HubIcon.Lamp, DeviceState.entries[(it + 1) % 4], home = it + 1)
      }

  @Test
  fun windows_areHomesOwnLights_threeToAFloor_theOddOnesInTheAttic() {
    assertEquals(listOf(1, 3), floors(lights(4)).map { it.size })
    assertEquals(listOf(3, 3), floors(lights(6)).map { it.size })
    assertEquals(listOf(3, 3, 3), floors(lights(14)).map { it.size })
    assertEquals(0, floors(emptyList()).size)
    assertEquals(1, floors(lights(2).mapIndexed { i, d -> d.copy(hidden = i == 0) }).flatten().size)
  }

  @Test
  fun aWindow_isTheRealLight_andThePlaqueSaysSo() {
    val pressed = mutableListOf<String>()
    var left = false
    compose.setContent { SnowGlobe(GlobeState(lights(4), 1200), { pressed += it.id }) { left = true } }
    compose.onNodeWithText("Shake me, or tap a window").assertIsDisplayed()
    compose.onNodeWithContentDescription("Lamp 1, Off").performClick()
    assertEquals(listOf("1"), pressed)
    compose.onNodeWithText("Lamp 1, Off").assertIsDisplayed()
    compose.onNodeWithText("Shake").performClick()
    compose.onNodeWithContentDescription("Back").performClick()
    assertTrue(left)
  }

  @Test fun night() = check("globe-night") { SnowGlobe(GlobeState(lights(9), 1320, playing = true), {}, {}) }

  @Test fun day() = check("globe-day") { SnowGlobe(GlobeState(lights(4), 700), {}, {}) }

  @Test fun dusk_inTheRain() = check("globe-dusk-rain") { SnowGlobe(GlobeState(lights(8), 960, falling = Falling.Rain), {}, {}) }

  @Test fun nobodysLights() = check("globe-none") { SnowGlobe(GlobeState(emptyList(), 1320), {}, {}) }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait() = check("globe-portrait") { SnowGlobe(GlobeState(lights(9), 1320), {}, {}) }

  @Test
  fun itIsAmongTheApps_andBackLeadsHome() {
    compose.setContent { HubHome(mutableStateOf(AppsView()), onCall = {}) }
    compose.onNodeWithText("Snow globe").performClick()
    compose.onNodeWithText("Shake me").assertIsDisplayed() // no lights here, so no windows to tap
    compose.onNodeWithContentDescription("Back").performClick()
    compose.onNodeWithText("Apps").assertIsDisplayed()
  }
}
