/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.immortal.launcher.TimerStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Lays Home out at the Portal Mini's size, checks everything stays on screen and big enough to
 * touch, and saves a picture of each state to app/build/hub-screens.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w1280dp-h800dp-land-mdpi")
class HubScreenTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  private val clock = ClockText("10", "24", "Thursday", "17 December")
  private val longClock = ClockText("20", "08", "Wednesday", "30 September")
  private val rain = HubWeather(9, 11, 6, 61, true, 481, 952, 0)
  private val widest = HubWeather(-10, -10, -12, 80, false, 481, 952, 0)
  private val player =
      PlayerView("Slow Morning", "The Harbour Set", "Spotify on this Portal", true, 0.38f, null)
  private val longPlayer =
      player.copy(
          title = "Symphony No. 5 in C-sharp minor: IV. Adagietto",
          artist = "Berliner Philharmoniker and Sir Simon Rattle",
          playing = false)
  private val devices =
      listOf(
          HubDevice("1", "Kitchen", HubIcon.Pendant, DeviceState.ON, 80),
          HubDevice("2", "Lounge lamp", HubIcon.Lamp, DeviceState.ON, 45),
          HubDevice("3", "Hall", HubIcon.Bulb, DeviceState.OFF),
          HubDevice("4", "Tree lights", HubIcon.TreeLights, DeviceState.ON, changing = true),
          HubDevice("5", "Coffee", HubIcon.Coffee, DeviceState.OFF),
          HubDevice("6", "Fan", HubIcon.Bulb, DeviceState.OFFLINE))

  private fun check(name: String, state: HubState) {
    compose.setContent { HubScreen(state, HubActions()) }
    compose.waitForIdle()
    val view = compose.activity.window.decorView.findViewById<View>(android.R.id.content)
    val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(picture))
    File("build/hub-screens").apply { mkdirs() }.resolve("$name.png").outputStream().use {
      picture.compress(Bitmap.CompressFormat.PNG, 100, it)
    }
    val nodes = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true)
    nodes.fetchSemanticsNodes().forEach { n ->
      val at = n.positionInRoot
      // Through any shrinking, which the node's own size does not include.
      val end =
          n.layoutInfo.coordinates.localToRoot(
              Offset(n.size.width.toFloat(), n.size.height.toFloat()))
      assertTrue("$name: ${n.config} runs off the side", at.x >= 0 && end.x <= view.width + 1)
      // A line of text reports the font's own box, a sixth of which is blank above and below.
      val blank = if (SemanticsProperties.Text in n.config) n.size.height / 6f else 0f
      assertTrue(
          "$name: ${n.config} runs off the end",
          at.y + blank >= 0 && end.y - blank <= view.height)
      if (SemanticsActions.OnClick in n.config) {
        assertTrue("$name: ${n.config} is too small", n.size.width >= 72 && n.size.height >= 72)
      }
    }
  }

  @Test fun landscape_today() = check("landscape-today", HubState(clock, true, rain))

  @Test fun landscape_music() = check("landscape-music", HubState(clock, true, rain, player))

  @Test fun landscape_devices() =
      check("landscape-devices", HubState(clock, true, rain, player, devices))

  @Test fun landscape_dark() =
      check("landscape-dark", HubState(longClock, false, widest, longPlayer, devices))

  /** Real names, which are longer than the design's, and every state a dial can be in. */
  private val longNames =
      listOf(
          HubDevice("1", "Office lamps", HubIcon.Lamp, DeviceState.ON),
          HubDevice("2", "A3 printer", HubIcon.Plug, DeviceState.UNKNOWN),
          HubDevice("3", "Table lamp", HubIcon.Lamp, DeviceState.ON, 100),
          HubDevice("4", "Christmas tree & Silver lamp", HubIcon.TreeLights, DeviceState.OFF, changing = true),
          HubDevice("5", "Outside Christmas lights", HubIcon.TreeLights, DeviceState.OFFLINE, changing = true),
          HubDevice("6", "Piano", HubIcon.Plug, DeviceState.OFFLINE))

  @Test fun landscape_longNames() =
      check("landscape-long-names", HubState(clock, true, rain, player, longNames))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_longNames() =
      check("portrait-long-names", HubState(clock, false, rain, player, longNames))

  @Test
  fun pressingADial_saysWhichDevice() {
    val pressed = mutableListOf<String>()
    compose.setContent {
      HubScreen(
          HubState(clock, true, rain, null, longNames), HubActions(onDevice = { pressed += it.id }))
    }
    compose.onNodeWithText("Table lamp", substring = true).performClick()
    assertEquals(listOf("3"), pressed)
  }

  @Test fun landscape_noInternet() = check("landscape-no-internet", HubState(clock, true))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_today() = check("portrait-today", HubState(clock, true, rain))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_dark() =
      check("portrait-dark", HubState(longClock, false, widest, longPlayer, devices))

  @Test
  @Config(qualifiers = "w1280dp-h800dp-land-mdpi", fontScale = 1.3f)
  fun systemFontSize_doesNotBreakHome() = check("landscape-large-font", HubState(clock, true, rain, player))

  @Test
  fun apps_opensTheGrid_andHomeOrBackLeaves() {
    HubCache.weather = rain.copy(fetchedAt = System.currentTimeMillis()) // no network in tests
    val showApps = mutableStateOf(false)
    compose.setContent { HubHome(showApps, onCall = {}) { Text("the grid") } }
    compose.onNodeWithText("the grid").assertDoesNotExist()
    compose.onNodeWithText("Apps").performClick()
    compose.onNodeWithText("the grid").assertIsDisplayed()
    compose.onNodeWithText("Home").performClick()
    compose.onNodeWithText("the grid").assertDoesNotExist()
    compose.onNodeWithText("Apps").performClick()
    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    compose.onNodeWithText("the grid").assertDoesNotExist()
    compose.onNodeWithText("Apps").assertIsDisplayed()
  }

  @Test
  fun aRingingTimer_bringsUpTheGrid_whichCanSilenceIt() {
    HubCache.weather = rain.copy(fetchedAt = System.currentTimeMillis())
    compose.setContent { HubHome(mutableStateOf(false), onCall = {}) { Text("the grid") } }
    compose.runOnUiThread { TimerStore.markRinging(compose.activity) }
    compose.onNodeWithText("the grid").assertIsDisplayed()
    compose.onNodeWithText("Home").assertDoesNotExist()
  }

  @Test
  fun buttons_work() {
    val pressed = mutableListOf<String>()
    compose.setContent {
      HubScreen(
          HubState(clock, true, rain, player),
          HubActions(
              onCall = { pressed += "call" },
              onApps = { pressed += "apps" },
              onPlayPause = { pressed += "pause" },
              onPrevious = { pressed += "previous" },
              onNext = { pressed += "next" }))
    }
    compose.onNodeWithText("Call").assertIsDisplayed().performClick()
    compose.onNodeWithText("Apps").performClick()
    compose.onNodeWithContentDescription("Pause").performClick()
    compose.onNodeWithContentDescription("Previous track").performClick()
    compose.onNodeWithContentDescription("Next track").performClick()
    assertEquals(listOf("call", "apps", "pause", "previous", "next"), pressed)
  }
}
