/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import com.immortal.launcher.CalendarFeed
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarsTest {
  @Test
  fun theAddresses_areTheFirstThenTheRest_withoutBlanksOrRepeats() {
    assertEquals(
        listOf("https://a/1.ics", "https://b/2.ics", "https://c/3.ics"),
        Calendars.urls(" https://a/1.ics ", "https://b/2.ics\n\n https://c/3.ics \nhttps://a/1.ics"))
    assertEquals(listOf("https://b/2.ics"), Calendars.urls(null, "https://b/2.ics"))
    assertEquals(listOf("https://a/1.ics"), Calendars.urls("https://a/1.ics", null))
    assertEquals(emptyList<String>(), Calendars.urls("  ", ""))
  }

  @Test
  fun everyCalendar_isMergedInOrder_andKnowsWhereItCameFrom() {
    val merged =
        Calendars.merge(
            listOf(
                listOf(CalendarFeed.Event(300, 400, "Lunch", false)),
                listOf(CalendarFeed.Event(100, 200, "Standup", false)),
                listOf(CalendarFeed.Event(200, 300, "Choir", false))))
    assertEquals(listOf("Standup", "Choir", "Lunch"), merged.map { it.title })
    assertEquals(listOf(1, 2, 0), merged.map { it.source })
  }

  @Test
  fun aMeetingInTwoCalendars_showsOnce_fromTheFirst() {
    val merged =
        Calendars.merge(
            listOf(
                listOf(CalendarFeed.Event(100, 200, "Board meeting", false)),
                listOf(CalendarFeed.Event(100, 200, " board meeting", false), CalendarFeed.Event(100, 200, "Other", false))))
    assertEquals(listOf("Board meeting" to 0, "Other" to 1), merged.map { it.title to it.source })
  }

  @Test
  fun aDay_namesEachCalendarOnItOnce() {
    val on =
        listOf(
            CalendarFeed.Event(1, 2, "a", false, source = 2),
            CalendarFeed.Event(1, 2, "b", false, source = 0),
            CalendarFeed.Event(1, 2, "c", false, source = 2))
    assertEquals(listOf(0, 2), Calendars.sourcesOf(on))
  }

  @Test
  fun whatWasLastSeen_isSplitBackIntoItsCalendars_soEachCanBeRefreshedAlone() {
    val seen =
        listOf(
            CalendarFeed.Event(1, 2, "a", false, source = 0),
            CalendarFeed.Event(3, 4, "b", false, source = 2),
            CalendarFeed.Event(5, 6, "c", false, source = 0))
    assertEquals(listOf(listOf("a", "c"), emptyList(), listOf("b")), Calendars.split(seen, 3).map { l -> l.map { it.title } })
  }

  @Test
  fun theMonth_opensWithWhatWasLastLoaded_forTheSameCalendars() {
    val seen = listOf(CalendarFeed.Event(1, 2, "a", false))
    Calendars.keep(listOf("https://a/1.ics"), seen)
    assertEquals(seen, Calendars.kept(listOf("https://a/1.ics")))
    assertEquals(null, Calendars.kept(listOf("https://a/1.ics", "https://b/2.ics")))
  }
}
