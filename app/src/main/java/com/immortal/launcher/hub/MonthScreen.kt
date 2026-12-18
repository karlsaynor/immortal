/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.background
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.immortal.launcher.CalendarFeed
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

// A month to look at, opened from the time or the date on Home, with the chosen day's events beside it.

/** A day on the calendar. [month] counts from 0, as [Calendar] does. */
data class Day(val year: Int, val month: Int, val day: Int) {
  internal fun calendar(zone: TimeZone = TimeZone.getDefault()): Calendar =
      Calendar.getInstance(zone, Locale.UK).apply {
        clear()
        set(year, month, day)
      }

  internal fun plus(days: Int, zone: TimeZone = TimeZone.getDefault()): Day =
      calendar(zone).apply { add(Calendar.DAY_OF_MONTH, days) }.toDay()

  companion object {
    fun of(millis: Long, zone: TimeZone = TimeZone.getDefault()): Day =
        Calendar.getInstance(zone, Locale.UK).apply { timeInMillis = millis }.toDay()
  }
}

private fun Calendar.toDay() = Day(get(Calendar.YEAR), get(Calendar.MONTH), get(Calendar.DAY_OF_MONTH))

data class MonthCell(val day: Day, val inMonth: Boolean, val today: Boolean)

/** Six weeks from the Monday on or before the 1st, so every month takes the same room. */
internal fun monthGrid(year: Int, month: Int, today: Day): List<MonthCell> {
  val first = Day(year, month, 1)
  val weekday = first.calendar().get(Calendar.DAY_OF_WEEK) // Sunday is 1
  val start = first.plus(-((weekday + 5) % 7))
  return (0 until 42).map { i ->
    val d = start.plus(i)
    MonthCell(d, d.year == year && d.month == month, d == today)
  }
}

/** What is on [day]: anything that starts, ends or runs across it, in order. */
internal fun eventsOn(day: Day, events: List<CalendarFeed.Event>, zone: TimeZone): List<CalendarFeed.Event> {
  val from = day.calendar(zone).timeInMillis
  val to = day.plus(1, zone).calendar(zone).timeInMillis
  return events
      .filter { e -> e.startMillis < to && (if (e.endMillis > e.startMillis) e.endMillis > from else e.startMillis >= from) }
      .sortedWith(compareBy({ !it.allDay }, { it.startMillis }))
}

internal fun eventTime(e: CalendarFeed.Event, zone: TimeZone): String =
    if (e.allDay) "All day"
    else
        Calendar.getInstance(zone).apply { timeInMillis = e.startMillis }.let {
          String.format(Locale.UK, "%02d:%02d", it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE))
        }

internal fun monthTitle(year: Int, month: Int): String =
    Day(year, month, 1).calendar().getDisplayName(Calendar.MONTH, Calendar.LONG, Locale.UK) + " $year"

internal fun dayTitle(d: Day): String {
  val c = d.calendar()
  return "${c.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.UK)} ${d.day} " +
      c.getDisplayName(Calendar.MONTH, Calendar.LONG, Locale.UK)
}

/** [events] is null while no calendar is connected. */
data class MonthView(
    val year: Int,
    val month: Int,
    val today: Day,
    val chosen: Day,
    val events: List<CalendarFeed.Event>?,
    val zone: TimeZone = TimeZone.getDefault(),
    /** How many calendars are shown together; with more than one, each event wears its calendar's colour. */
    val calendars: Int = 1,
)

data class MonthActions(
    val onBack: () -> Unit = {},
    val onHome: () -> Unit = onBack,
    val onDay: (Day) -> Unit = {},
    /** -1 for the month before, +1 for the one after. */
    val onMonth: (Int) -> Unit = {},
)

@Composable
fun MonthScreen(light: Boolean, view: MonthView, actions: MonthActions) {
  val colours = if (light) HubLight else HubDark
  BoxWithConstraints(Modifier.fillMaxSize().background(colours.surface)) {
    val wide = constraints.maxWidth > constraints.maxHeight
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides colours) {
      if (wide) {
        Row(Modifier.fillMaxSize().padding(start = 56.dp, top = 32.dp, end = 56.dp, bottom = 32.dp)) {
          Column(Modifier.width(700.dp).fillMaxHeight()) {
            Navigation(actions.onBack, actions.onHome)
            Spacer(Modifier.height(24.dp))
            Box(Modifier.arriving(0)) { Heading(view, actions) }
            Spacer(Modifier.height(20.dp))
            Box(Modifier.arriving(1)) { Grid(view, actions, cell = 76.dp) }
          }
          Box(Modifier.padding(horizontal = 44.dp).width(2.dp).fillMaxHeight().background(colours.line))
          Agenda(view, Modifier.weight(1f).padding(top = 116.dp).arriving(2))
        }
      } else {
        Column(Modifier.fillMaxSize().padding(start = 52.dp, top = 36.dp, end = 52.dp, bottom = 36.dp)) {
          Navigation(actions.onBack, actions.onHome)
          Spacer(Modifier.height(28.dp))
          Box(Modifier.arriving(0)) { Heading(view, actions) }
          Spacer(Modifier.height(20.dp))
          Box(Modifier.arriving(1)) { Grid(view, actions, cell = 88.dp) }
          Box(Modifier.padding(vertical = 36.dp).fillMaxWidth().height(2.dp).background(colours.line))
          Agenda(view, Modifier.weight(1f).arriving(2))
        }
      }
    }
  }
}

@Composable
private fun Heading(view: MonthView, actions: MonthActions) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Swap(view.year to view.month, { it }, modifier = Modifier.weight(1f)) { (y, m) ->
      Label(monthTitle(y, m), 44, 1.15f, FontWeight.Light)
    }
    IconButton("Previous month", HubIcon.Back, 76.dp) { actions.onMonth(-1) }
    IconButton("Next month", HubIcon.Forward, 76.dp) { actions.onMonth(1) }
  }
}

private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

@Composable
private fun Grid(view: MonthView, actions: MonthActions, cell: Dp) {
  val c = LocalHubColours.current
  val latestAt = remember { mutableStateOf(view.year * 12 + view.month) }
  Column {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
      WEEKDAYS.forEach {
        Box(Modifier.weight(1f), Alignment.Center) { Label(it, 20, 1.3f, FontWeight.Medium, colour = c.inkMuted) }
      }
    }
    // The months lie side by side and move with the finger; letting go settles on one.
    val at = view.year * 12 + view.month
    val pager = rememberPagerState(initialPage = at) { 12 * 3000 }
    val turn by rememberUpdatedState(actions.onMonth)
    LaunchedEffect(pager) {
      snapshotFlow { pager.settledPage }.collect { settled -> if (settled != latestAt.value) turn(settled - latestAt.value) }
    }
    latestAt.value = at
    // The arrows turn the month too; the pages follow.
    LaunchedEffect(at) { if (pager.currentPage != at && !pager.isScrollInProgress) pager.animateScrollToPage(at) }
    HorizontalPager(pager, Modifier.fillMaxWidth().testTag("month-days"), beyondViewportPageCount = 1) { page ->
      Column {
        monthGrid(page / 12, page % 12, view.today).chunked(7).forEach { week ->
          Row(Modifier.fillMaxWidth()) {
            week.forEach { cellView ->
              val on = view.events?.let { eventsOn(cellView.day, it, view.zone) }.orEmpty()
              val from = if (view.calendars > 1) Calendars.sourcesOf(on) else listOf(0).takeIf { on.isNotEmpty() }.orEmpty()
              DayCell(cellView, cellView.day == view.chosen, on.size, from, cell, Modifier.weight(1f)) {
                actions.onDay(cellView.day)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun DayCell(
    cell: MonthCell,
    chosen: Boolean,
    events: Int,
    from: List<Int>,
    size: Dp,
    modifier: Modifier,
    onPress: () -> Unit,
) {
  val c = LocalHubColours.current
  val spoken = dayTitle(cell.day) + ", " + when (events) {
    0 -> "nothing on"
    1 -> "1 event"
    else -> "$events events"
  }
  Box(
      modifier.height(size).press(CircleShape, onPress = onPress).clearAndSetSemantics {
        contentDescription = spoken
        role = Role.Button
        onClick { onPress(); true }
      },
      Alignment.Center) {
        val ring by animateColorAsState(if (chosen && !cell.today) c.ink else c.ink.copy(alpha = 0f), tween(220), label = "ring")
        val grow by animateFloatAsState(if (chosen && !cell.today) 1f else 0.82f, tween(260), label = "grow")
        Box(
            Modifier.size(60.dp)
                .clip(CircleShape)
                .background(if (cell.today) c.accent else Color.Transparent)
                .graphicsLayer { if (!cell.today) { scaleX = grow; scaleY = grow } }
                .border(2.dp, ring, CircleShape),
            Alignment.Center) {
              Label(
                  "${cell.day.day}",
                  26,
                  1.1f,
                  if (cell.today || chosen) FontWeight.SemiBold else FontWeight.Normal,
                  modifier = Modifier.offset(y = if (events > 0) (-7).dp else 0.dp),
                  colour =
                      when {
                        cell.today -> c.onAccent
                        cell.inMonth -> c.ink
                        else -> c.inkMuted.copy(alpha = 0.5f)
                      })
              // Something on that day: a dot just under the number, inside the ring, one for each calendar.
              if (events > 0) {
                Row(Modifier.align(Alignment.Center).offset(y = 20.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                  from.forEach { source ->
                    Box(
                        Modifier.size(6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                  cell.today -> c.onAccent
                                  cell.inMonth -> Calendars.colour(source, c)
                                  else -> c.inkMuted.copy(alpha = 0.5f)
                                }))
                  }
                }
              }
            }
      }
}

@Composable
private fun Agenda(view: MonthView, modifier: Modifier) {
  AnimatedContent(
      view.chosen,
      modifier,
      transitionSpec = {
        val later = targetState.calendar().timeInMillis > initialState.calendar().timeInMillis
        (slideInVertically(tween(300)) { if (later) 24 else -24 } + fadeIn(tween(260, 60))) togetherWith
            fadeOut(tween(140))
      },
      label = "day") { chosen -> DayAgenda(view.copy(chosen = chosen)) }
}

@Composable
private fun DayAgenda(view: MonthView) {
  val c = LocalHubColours.current
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    Label(dayTitle(view.chosen), 34, 1.2f, FontWeight.Medium)
    Spacer(Modifier.height(24.dp))
    val events = view.events
    when {
      events == null -> {
        Words("Your calendar isn’t connected yet", 26, c.ink)
        Spacer(Modifier.height(8.dp))
        Words("Add its private address in Settings, under Everything else, then Calendar.", 22, c.inkMuted)
      }
      eventsOn(view.chosen, events, view.zone).isEmpty() -> Words("Nothing on", 26, c.inkMuted)
      else ->
          Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
            eventsOn(view.chosen, events, view.zone).forEach { e ->
              Row {
                if (view.calendars > 1)
                    Box(
                        Modifier.padding(top = 10.dp, end = 16.dp)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Calendars.colour(e.source, c))
                            .testTag("from-calendar-${e.source}"))
                Words(eventTime(e, view.zone), 22, c.inkMuted, Modifier.width(104.dp).padding(top = 3.dp))
                Column(Modifier.weight(1f)) {
                  Words(e.title, 26, c.ink, weight = FontWeight.Medium)
                  e.location?.let { Words(it, 22, c.inkMuted) }
                }
              }
            }
          }
    }
  }
}

@Composable
private fun Words(
    text: String,
    size: Int,
    colour: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
) =
    Text(
        text,
        modifier,
        color = colour,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        style =
            TextStyle(
                fontFamily = Figtree,
                fontSize = size.sp,
                fontWeight = weight,
                lineHeight = (size * 1.3f).sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false)))


/** The month as Home opens it: today, and the calendar from Settings, fetched now and every 15 minutes. */
@Composable
internal fun MonthHome(light: Boolean, onClose: () -> Unit) {
  val context = androidx.compose.ui.platform.LocalContext.current
  val today = remember { Day.of(System.currentTimeMillis()) }
  var shown by remember { mutableStateOf(today.year to today.month) }
  var chosen by remember { mutableStateOf(today) }
  val urls = remember { Calendars.urls(context) }
  val events by
      produceState<List<CalendarFeed.Event>?>(
          if (urls.isEmpty()) null else Calendars.kept(urls) ?: emptyList(), urls) {
        if (urls.isEmpty()) return@produceState
        while (true) {
          // From the start of last month, so the days already gone this month still show.
          val from = Day(today.year, today.month, 1).plus(-31).calendar().timeInMillis
          // Each calendar joins as soon as it has loaded; the others keep what they last had.
          val each = Calendars.split(value.orEmpty(), urls.size).toMutableList()
          kotlinx.coroutines.coroutineScope {
            urls.forEachIndexed { i, url ->
              launch {
                val began = android.os.SystemClock.elapsedRealtime()
                val got =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                      CalendarFeed.fetch(url, nowMillis = from, horizonDays = 220)
                    }
                android.util.Log.i("HubMonth", "calendar ${i + 1}: ${got.size} events in ${android.os.SystemClock.elapsedRealtime() - began} ms")
                // Nothing back is more likely a failed load than an emptied calendar: keep what it had.
                if (got.isNotEmpty() || each[i].isEmpty()) each[i] = got
                value = Calendars.merge(each).also { Calendars.keep(urls, it) }
              }
            }
          }
          kotlinx.coroutines.delay(15 * 60_000L)
        }
      }
  MonthScreen(
      light,
      MonthView(shown.first, shown.second, today, chosen, events, calendars = urls.size),
      MonthActions(
          onBack = onClose,
          onDay = { chosen = it },
          onMonth = { step ->
            val c = Day(shown.first, shown.second, 1).calendar().apply { add(Calendar.MONTH, step) }
            shown = c.get(Calendar.YEAR) to c.get(Calendar.MONTH)
            chosen = if (shown == today.year to today.month) today else Day(shown.first, shown.second, 1)
          }))
}
