/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.immortal.launcher.ScreensaverConfig
import com.immortal.launcher.SleepScheduler
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w1280dp-h800dp-land-mdpi")
class FireworksTest : HubPictures() {
  private val zone = TimeZone.getTimeZone("Europe/London")

  private fun wall(month: Int, day: Int, hour: Int, minute: Int, second: Int, year: Int = 2026) =
      wallClock(Calendar.getInstance(zone).apply { clear(); set(year, month - 1, day, hour, minute, second) }.timeInMillis, zone)

  private val evening = wall(12, 28, 20, 24, 0)

  @Test
  fun theClock_countsToTheNewYear() {
    assertEquals(10L, wall(12, 31, 23, 59, 50).toNewYear)
    assertEquals("20:24", evening.time)
    assertEquals(2027, wall(1, 1, 0, 0, 0, 2027).year)
  }

  @Test
  fun theLastHour_andTheFinale_keepTheScreen_butOnlyWhileShowing() {
    fun at(month: Int, day: Int, hour: Int, minute: Int, year: Int) =
        Calendar.getInstance(zone).apply { clear(); set(year, month - 1, day, hour, minute, 0) }.timeInMillis
    val eve = at(12, 31, 23, 30, 2026)
    assertFalse(NewYear.holds(eve, zone))
    NewYear.showing = true
    try {
      assertTrue(NewYear.holds(eve, zone))
      assertTrue(NewYear.holds(at(1, 1, 0, 1, 2027), zone))
      assertFalse(NewYear.holds(at(12, 31, 22, 30, 2026), zone))
      assertFalse(NewYear.holds(at(1, 1, 0, 5, 2027), zone))
      assertFalse(NewYear.holds(at(12, 28, 23, 30, 2026), zone))
    } finally {
      NewYear.showing = false
    }
  }

  @Test
  fun theNightClock_waitsForMidnight_thenComesAsUsual() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    ScreensaverConfig.setOvernightEnabled(app, true)
    ScreensaverConfig.setOvernightNightClock(app, true)
    NewYear.showing = true
    try {
      NewYear.clock = { Calendar.getInstance().apply { clear(); set(2026, 11, 31, 23, 30, 0) }.timeInMillis }
      SleepScheduler.onWindowStart(app)
      assertNull(shadowOf(app).nextStartedActivity)
      NewYear.clock = { Calendar.getInstance().apply { clear(); set(2027, 0, 1, 0, 10, 0) }.timeInMillis }
      SleepScheduler.onWindowStart(app)
      assertNotNull(shadowOf(app).nextStartedActivity)
    } finally {
      NewYear.showing = false
      NewYear.clock = System::currentTimeMillis
      SleepScheduler.onLeftLauncher()
    }
  }

  @Test
  fun aTap_burstsWhereTheFingerWas_andFadesAway() {
    val show = Show(1.6f, 1)
    show.launch(0f, 0.5f, 0.3f)
    val shell = show.shells.single()
    assertEquals(0.5f, shell.x, 0f)
    assertEquals(0.3f, shell.y, 0f)
    assertTrue(shell.over(20f))
    show.tick(20f, evening)
    assertTrue(shell !in show.shells)
  }

  @Test
  fun leftAlone_itKeepsItselfGoing_andNeverTooMany() {
    val show = Show(1.6f, 1)
    var most = 0
    var fired = 0
    for (i in 0..1200) {
      val before = show.shells.toSet()
      show.tick(i / 10f, evening)
      fired += show.shells.count { it !in before }
      most = maxOf(most, show.shells.size)
    }
    assertTrue("only $fired in two minutes", fired > 40)
    repeat(200) { show.launch(121f, 0.5f, 0.5f) }
    assertTrue(show.shells.size <= Show.MOST && most <= Show.MOST)
  }

  @Test
  fun theTime_isWrittenInSparks_nowAndThen() {
    val show = Show(1.6f, 1)
    val said = mutableListOf<String>()
    for (i in 0..600) {
      show.tick(i / 10f, evening)
      show.shells.mapNotNull { it.text }.forEach { if (said.lastOrNull() != it || i % 250 == 0) said += it }
    }
    assertTrue(said.isNotEmpty() && said.all { it == "20:24" })
  }

  @Test
  fun writing_staysInTheSky_eitherWayUp() {
    for (aspect in listOf(1.6f, 0.625f)) {
      val show = Show(aspect, 1)
      show.write(0f, "20:24")
      val shell = show.shells.single()
      val p = FloatArray(shell.count * 2)
      shell.place(1.5f, p)
      for (i in 0 until shell.count) {
        assertTrue("off the side at $aspect", p[i * 2] in 0f..aspect)
        assertTrue(p[i * 2 + 1] in 0f..0.8f)
      }
    }
  }

  @Test
  fun lastTenSeconds_areCounted_onceEach_thenTheYearAndEverythingAtOnce() {
    val show = Show(1.6f, 1)
    val said = mutableListOf<String>()
    val seen = mutableSetOf<Any>()
    var atMidnight = 0
    for (i in 0..170) {
      val s = i / 10
      val now = if (s < 12) wall(12, 31, 23, 59, 48 + s) else wall(1, 1, 0, 0, s - 12, 2027)
      show.tick(i / 10f, now)
      show.shells.filter { seen.add(it) }.forEach { shell ->
        shell.text?.let { said += it }
        if (s == 12) atMidnight++
      }
    }
    assertEquals((10 downTo 1).map { "$it" } + "2027", said.filter { ':' !in it })
    assertTrue("only $atMidnight at midnight", atMidnight >= 10)
  }

  @Test fun picture() = check("fireworks") { Fireworks({}, at = 9.2f, wall = evening) }

  @Test fun picture_time() = check("fireworks-time") { Fireworks({}, at = 5.6f, wall = evening) }

  @Test fun picture_newYearsEve() = check("fireworks-eve") { Fireworks({}, at = 3f, wall = wall(12, 31, 21, 15, 0)) }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun picture_portrait() = check("fireworks-portrait") { Fireworks({}, at = 5.6f, wall = evening) }

  @Test
  fun holdingTheTime_isTheOnlyWayIn_andBackLeadsHome() {
    compose.setContent { HubHome(mutableStateOf(null), onCall = {}) }
    compose.onNodeWithContentDescription("Open the calendar", substring = true).performTouchInput { longClick(Offset(200f, 100f)) }
    compose.onNodeWithText("Tap the sky").assertIsDisplayed()
    compose.onNodeWithContentDescription("Fireworks").performTouchInput { click(center) }
    compose.onNodeWithText("Tap the sky").assertDoesNotExist()
    compose.onNodeWithContentDescription("Back").performClick()
    compose.onNodeWithText("Apps").performClick()
    compose.onNodeWithText("Snow globe").assertIsDisplayed()
    compose.onNodeWithText("Fireworks").assertDoesNotExist()
  }
}
