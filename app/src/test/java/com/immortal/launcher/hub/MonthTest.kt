/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.app.Application
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.immortal.launcher.CalendarFeed
import java.util.Calendar
import java.util.TimeZone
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
class MonthTest : HubPictures() {
  private val london = TimeZone.getTimeZone("Europe/London")
  private val today = Day(2026, 11, 18) // Friday 18 December 2026

  private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
      Calendar.getInstance(london).apply { clear(); set(y, m, d, h, min) }.timeInMillis

  private val events =
      listOf(
          CalendarFeed.Event(at(2026, 11, 18, 14), at(2026, 11, 18, 15), "Dentist", false, "High Street"),
          CalendarFeed.Event(at(2026, 11, 18, 9, 30), at(2026, 11, 18, 10), "Standup", false),
          CalendarFeed.Event(at(2026, 11, 24), at(2026, 11, 27), "Christmas away", true),
          CalendarFeed.Event(at(2026, 11, 31, 23), at(2027, 0, 1, 1), "New Year party", false))

  @Test
  fun aMonth_runsMondayToSunday_inSixWeeks() {
    val grid = monthGrid(2026, 11, today)
    assertEquals(42, grid.size)
    assertEquals(Day(2026, 10, 30), grid.first().day) // Monday 30 November
    assertFalse(grid.first().inMonth)
    assertTrue(grid.single { it.today }.day == today)
    assertEquals(31, grid.count { it.inMonth })
  }

  @Test
  fun aDay_hasItsEvents_inOrder_includingOnesRunningAcrossIt() {
    assertEquals(listOf("Standup", "Dentist"), eventsOn(today, events, london).map { it.title })
    // All-day from the 24th up to (not including) the 27th.
    assertEquals(listOf("Christmas away"), eventsOn(Day(2026, 11, 26), events, london).map { it.title })
    assertTrue(eventsOn(Day(2026, 11, 27), events, london).isEmpty())
    // Past midnight, it is on both days.
    assertEquals(listOf("New Year party"), eventsOn(Day(2027, 0, 1), events, london).map { it.title })
  }

  @Test
  fun times_readAsTheClockDoes() {
    assertEquals("09:30", eventTime(events[1], london))
    assertEquals("All day", eventTime(events[2], london))
    assertEquals("December 2026", monthTitle(2026, 11))
    assertEquals("Friday 18 December", dayTitle(today))
  }

  private fun view(chosen: Day = today, connected: Boolean = true, list: List<CalendarFeed.Event> = events) =
      MonthView(2026, 11, today, chosen, if (connected) list else null, london)

  @Test fun picture() = check("month") { MonthScreen(true, view(), MonthActions()) }

  @Test fun picture_dark() = check("month-dark") { MonthScreen(false, view(Day(2026, 11, 24)), MonthActions()) }

  @Test fun picture_notConnected() = check("month-unconnected") { MonthScreen(true, view(connected = false), MonthActions()) }

  @Test fun picture_aQuietDay() = check("month-quiet") { MonthScreen(true, view(Day(2026, 11, 2)), MonthActions()) }

  private val three =
      listOf(
          CalendarFeed.Event(at(2026, 11, 18, 9, 30), at(2026, 11, 18, 10), "Standup", false, source = 1),
          CalendarFeed.Event(at(2026, 11, 18, 12), at(2026, 11, 18, 13), "Lunch", false),
          CalendarFeed.Event(at(2026, 11, 18, 18), at(2026, 11, 18, 19), "Choir practice", false, source = 2),
          CalendarFeed.Event(at(2026, 11, 22, 10), at(2026, 11, 22, 11), "Client call", false, source = 1),
          CalendarFeed.Event(at(2026, 11, 22, 19), at(2026, 11, 22, 21), "Carols", false, source = 2),
          CalendarFeed.Event(at(2026, 11, 24), at(2026, 11, 27), "Christmas away", true))

  @Test
  fun severalCalendars_eachKeepTheirColour() {
    compose.setContent { MonthScreen(true, view(list = three).copy(calendars = 3), MonthActions()) }
    compose.onNodeWithTag("from-calendar-0", useUnmergedTree = true).assertExists()
    compose.onNodeWithTag("from-calendar-1", useUnmergedTree = true).assertExists()
    compose.onNodeWithTag("from-calendar-2", useUnmergedTree = true).assertExists()
  }

  @Test
  fun oneCalendar_needsNoColourKey() {
    compose.setContent { MonthScreen(true, view(), MonthActions()) }
    compose.onNodeWithTag("from-calendar-0", useUnmergedTree = true).assertDoesNotExist()
  }

  @Test fun picture_threeCalendars() = check("month-three") { MonthScreen(true, view(list = three).copy(calendars = 3), MonthActions()) }

  @Test fun picture_threeCalendars_dark() =
      check("month-three-dark") { MonthScreen(false, view(Day(2026, 11, 22), list = three).copy(calendars = 3), MonthActions()) }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun picture_upright() = check("month-upright") { MonthScreen(true, view(), MonthActions()) }

  @Test
  fun swipingTheDates_turnsTheMonth() {
    val shown = androidx.compose.runtime.mutableStateOf(view())
    compose.setContent {
      MonthScreen(
          true,
          shown.value,
          MonthActions(
              onMonth = { by ->
                val v = shown.value
                val at = v.year * 12 + v.month + by
                shown.value = v.copy(year = at / 12, month = at % 12)
              }))
    }
    compose.onNodeWithTag("month-days").performTouchInput { swipeLeft() }
    compose.waitForIdle()
    assertEquals(2027 to 0, shown.value.year to shown.value.month)
    compose.onNodeWithTag("month-days").performTouchInput { swipeRight() }
    compose.waitForIdle()
    compose.onNodeWithTag("month-days").performTouchInput { swipeRight() }
    compose.waitForIdle()
    assertEquals(2026 to 10, shown.value.year to shown.value.month)
  }

  /** The dates move with the finger as it goes, not only once it lifts. */
  @Test
  fun theDates_followTheFinger() {
    compose.setContent { MonthScreen(true, view(), MonthActions()) }
    val day = { compose.onNodeWithContentDescription("Monday 14 December", substring = true).fetchSemanticsNode().positionInRoot.x }
    val before = day()
    compose.onNodeWithTag("month-days").performTouchInput {
      down(center)
      moveBy(androidx.compose.ui.geometry.Offset(-60f, 0f))
      moveBy(androidx.compose.ui.geometry.Offset(-140f, 0f))
    }
    compose.waitForIdle()
    val after = day(); assertTrue("the dates stayed put while dragged: $before -> $after", after < before - 100f)
    compose.onNodeWithTag("month-days").performTouchInput { up() }
  }

  @Test
  fun choosingADay_andTurningTheMonth() {
    var chosen: Day? = null
    var turned = 0
    compose.setContent {
      MonthScreen(true, view(), MonthActions(onDay = { chosen = it }, onMonth = { turned += it }))
    }
    compose.onNodeWithText("Dentist").assertExists()
    compose.onNodeWithContentDescription("Thursday 24 December, 1 event").performClick()
    assertEquals(Day(2026, 11, 24), chosen)
    compose.onNodeWithContentDescription("Next month").performClick()
    compose.onNodeWithContentDescription("Previous month").performClick()
    compose.onNodeWithContentDescription("Previous month").performClick()
    assertEquals(-1, turned)
  }
}
