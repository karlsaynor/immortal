/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.immortal.launcher.CalendarFeed
import com.immortal.launcher.ScreensaverConfig

/**
 * Several calendars shown as one. The first is the usual calendar address from Settings; any more
 * sit one per line in the `calendar_more` preference, pushed over adb so the private addresses
 * never pass through the repo.
 */
internal object Calendars {
  private const val PREFS = "immortal_screensaver"
  const val MORE = "calendar_more"

  fun urls(first: String?, more: String?): List<String> =
      (listOfNotNull(first) + more.orEmpty().lines()).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

  fun urls(context: Context): List<String> =
      urls(
          ScreensaverConfig.load(context).calendarUrl,
          context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(MORE, null))

  /** Every calendar's events in time order, each tagged with its calendar. A meeting in two is kept once, from the first. */
  fun merge(lists: List<List<CalendarFeed.Event>>): List<CalendarFeed.Event> {
    val seen = HashSet<String>()
    return lists
        .flatMapIndexed { i, list -> list.map { it.copy(source = i) } }
        .filter { seen.add("${it.title.trim().lowercase()}|${it.startMillis}|${it.endMillis}|${it.allDay}") }
        .sortedWith(compareBy({ it.startMillis }, { it.source }))
  }

  /** [events] back into one list per calendar, so one can be refreshed without losing the rest. */
  fun split(events: List<CalendarFeed.Event>, calendars: Int): List<List<CalendarFeed.Event>> =
      List(calendars) { i -> events.filter { it.source == i } }

  @Volatile private var last: Pair<List<String>, List<CalendarFeed.Event>>? = null

  /** What the month last loaded, kept while the launcher runs so it opens straight away next time. */
  fun keep(urls: List<String>, events: List<CalendarFeed.Event>) {
    last = urls to events
  }

  fun kept(urls: List<String>): List<CalendarFeed.Event>? = last?.takeIf { it.first == urls }?.second

  fun sourcesOf(events: List<CalendarFeed.Event>): List<Int> = events.map { it.source }.distinct().sorted()

  /** The first keeps the hub's green; the others take colours already in the palette. */
  fun colour(source: Int, c: HubColours): Color =
      when (source % 4) {
        0 -> c.accentText
        1 -> c.warning
        2 -> c.offlineLine
        else -> c.outline
      }
}
