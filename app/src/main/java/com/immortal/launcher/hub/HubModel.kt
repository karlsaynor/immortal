/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import com.immortal.launcher.NowPlayingState
import com.immortal.launcher.PlaybackState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.json.JSONObject

// The rules behind the hub's home screen, kept free of Android UI so they are unit-tested.

/** The design is drawn at 1280x800 (or 800x1280); everything scales together from there. */
internal fun designScale(width: Float, height: Float): Float =
    min(max(width, height) / 1280f, min(width, height) / 800f)

// --- clock -------------------------------------------------------------------

data class ClockText(val hour: String, val minute: String, val day: String, val date: String)

/** Always 24-hour and British English, whatever the Portal's own language is set to. */
internal fun clockText(now: Long): ClockText {
  val parts = SimpleDateFormat("HH|mm|EEEE|d MMMM", Locale.UK).format(Date(now)).split('|')
  return ClockText(parts[0], parts[1], parts[2], parts[3])
}

internal fun minuteOfDay(now: Long): Int =
    Calendar.getInstance().run {
      timeInMillis = now
      get(Calendar.HOUR_OF_DAY) * 60 + get(Calendar.MINUTE)
    }

/** Light from sunrise until sunset, dark otherwise. All in minutes since midnight. */
internal fun isLight(minute: Int, sunrise: Int, sunset: Int): Boolean = minute in sunrise until sunset

// --- weather -----------------------------------------------------------------

data class HubWeather(
    val temp: Int,
    val high: Int,
    val low: Int,
    val code: Int,
    val day: Boolean,
    val sunrise: Int,
    val sunset: Int,
    val fetchedAt: Long,
    /** The rest of the forecast, for the weather screen. */
    val detail: WeatherDetail? = null,
) {
  val condition: String
    get() = condition(code, day)

  val range: String
    get() = "High $high°, low $low°"

  fun isFresh(now: Long): Boolean = now - fetchedAt < 3 * 3_600_000L
}

data class WeatherDetail(
    val feels: Int,
    val humidity: Int,
    /** In miles an hour, as British forecasts have it. */
    val wind: Int,
    val windFrom: String,
    val hours: List<WeatherHour>,
    val days: List<WeatherDay>,
)

/** [rain] is the chance of it, as a percentage. */
data class WeatherHour(val label: String, val code: Int, val day: Boolean, val temp: Int, val rain: Int)

data class WeatherDay(val label: String, val code: Int, val high: Int, val low: Int, val rain: Int)

internal fun clockTime(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

/** One request for everything shown. Celsius and miles an hour by design, not by locale. */
internal fun weatherUrl(lat: Double, lon: Double): String =
    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
        "&current=temperature_2m,weather_code,is_day,apparent_temperature,relative_humidity_2m," +
        "wind_speed_10m,wind_direction_10m" +
        "&hourly=temperature_2m,weather_code,is_day,precipitation_probability" +
        "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset,weather_code," +
        "precipitation_probability_max" +
        "&forecast_days=7&temperature_unit=celsius&wind_speed_unit=mph&timezone=auto"

internal fun parseWeather(json: String, now: Long): HubWeather {
  val root = JSONObject(json)
  val current = root.getJSONObject("current")
  val daily = root.getJSONObject("daily")
  fun degrees(key: String) = daily.getJSONArray(key).getDouble(0).roundToInt()
  // Local times such as "2026-12-17T08:01".
  fun minutes(key: String): Int {
    val (h, m) = daily.getJSONArray(key).getString(0).substringAfter('T').split(':')
    return h.toInt() * 60 + m.toInt()
  }
  return HubWeather(
      temp = current.getDouble("temperature_2m").roundToInt(),
      high = degrees("temperature_2m_max"),
      low = degrees("temperature_2m_min"),
      code = current.getInt("weather_code"),
      day = current.getInt("is_day") == 1,
      sunrise = minutes("sunrise"),
      sunset = minutes("sunset"),
      fetchedAt = now,
      detail = runCatching { parseDetail(current, root.getJSONObject("hourly"), daily) }.getOrNull())
}

private fun parseDetail(current: JSONObject, hourly: JSONObject, daily: JSONObject): WeatherDetail {
  fun JSONObject.whole(key: String, i: Int) =
      getJSONArray(key).optDouble(i, 0.0).let { if (it.isNaN()) 0 else it.roundToInt() }
  val thisHour = current.getString("time").take(13) // "2026-12-17T18"
  val times = hourly.getJSONArray("time")
  val start = (0 until times.length()).first { times.getString(it).take(13) >= thisHour }
  val hours =
      (start until min(start + 24, times.length())).map { i ->
        WeatherHour(
            if (i == start) "Now" else times.getString(i).substringAfter('T'),
            hourly.whole("weather_code", i),
            hourly.whole("is_day", i) == 1,
            hourly.whole("temperature_2m", i),
            hourly.whole("precipitation_probability", i))
      }
  val dates = daily.getJSONArray("time")
  val date = SimpleDateFormat("yyyy-MM-dd", Locale.UK)
  val name = SimpleDateFormat("EEE", Locale.UK)
  val days =
      (0 until dates.length()).map { i ->
        WeatherDay(
            if (i == 0) "Today" else name.format(date.parse(dates.getString(i))!!),
            daily.whole("weather_code", i),
            daily.whole("temperature_2m_max", i),
            daily.whole("temperature_2m_min", i),
            daily.whole("precipitation_probability_max", i))
      }
  val points = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
  return WeatherDetail(
      feels = current.getDouble("apparent_temperature").roundToInt(),
      humidity = current.getInt("relative_humidity_2m"),
      wind = current.getDouble("wind_speed_10m").roundToInt(),
      windFrom = points[(current.getDouble("wind_direction_10m") / 45).roundToInt() % 8],
      hours = hours,
      days = days)
}

/** Words for an Open-Meteo weather code. */
internal fun condition(code: Int, day: Boolean): String =
    when (code) {
      0 -> if (day) "Sunny" else "Clear"
      1 -> if (day) "Mostly sunny" else "Mostly clear"
      2 -> "Partly cloudy"
      3 -> "Cloudy"
      45, 48 -> "Fog"
      51, 53, 55 -> "Drizzle"
      56, 57, 66, 67 -> "Freezing rain"
      61 -> "Light rain"
      63 -> "Rain"
      65 -> "Heavy rain"
      71 -> "Light snow"
      73, 77 -> "Snow"
      75 -> "Heavy snow"
      80 -> "Light showers"
      81 -> "Showers"
      82 -> "Heavy showers"
      85, 86 -> "Snow showers"
      95 -> "Thunderstorm"
      96, 99 -> "Hail storm"
      else -> "Unknown"
    }

internal fun weatherIcon(code: Int, day: Boolean): HubIcon =
    when (code) {
      0 -> if (day) HubIcon.Sun else HubIcon.Moon
      1, 2 -> if (day) HubIcon.SunCloud else HubIcon.MoonCloud
      45, 48 -> HubIcon.Fog
      in 51..67, in 80..82, in 95..99 -> HubIcon.Rain
      in 71..77, 85, 86 -> HubIcon.Snow
      else -> HubIcon.Cloud
    }

// --- music -------------------------------------------------------------------

/** A track, plus when we heard about it, so progress and "recently paused" can be worked out. */
data class HubPlayer(val track: NowPlayingState, val heardAt: Long, val pausedAt: Long?) {
  val playing: Boolean
    get() = track.state == PlaybackState.PLAYING

  /** Playing, or paused within the last ten minutes. Times are elapsed realtime. */
  fun visibleAt(now: Long): Boolean = pausedAt == null || now - pausedAt < PAUSED_FOR_MS

  fun progressAt(now: Long): Float {
    if (track.durationMs <= 0) return 0f
    val at = track.positionMs + if (playing) now - heardAt else 0
    return (at / track.durationMs.toFloat()).coerceIn(0f, 1f)
  }

  companion object {
    const val PAUSED_FOR_MS = 10 * 60_000L
  }
}

internal fun playerAfter(before: HubPlayer?, track: NowPlayingState?, now: Long): HubPlayer? {
  if (track == null || !track.active) return null
  val paused = track.state == PlaybackState.PAUSED
  return HubPlayer(track, now, pausedAt = if (paused) before?.pausedAt ?: now else null)
}

internal fun playerSource(playing: Boolean, app: String?): String =
    (if (playing) app ?: "Music" else "Paused") + " on this Portal"

// --- devices -----------------------------------------------------------------

enum class DeviceState {
  /** Not heard from yet. */
  UNKNOWN,
  ON,
  OFF,
  OFFLINE,
}

/** A light or plug. While [changing], [state] is the one being moved to. */
data class HubDevice(
    val id: String,
    val name: String,
    val icon: HubIcon,
    val state: DeviceState,
    val level: Int? = null,
    val changing: Boolean = false,
    val fullName: String = name,
    val room: String = "",
    val canDim: Boolean = false,
    val canColour: Boolean = false,
    val colour: HubColour? = null,
    /** Its place on Home, or 0 to come after those with one. */
    val home: Int = 0,
    val hidden: Boolean = false,
    /** Left alone by "All off". */
    val staysOn: Boolean = false,
    /** Out of the Portal's reach, so controlled through the internet. */
    val away: Boolean = false,
) {
  val label: String
    get() =
        when (state) {
          DeviceState.UNKNOWN -> "Checking…"
          DeviceState.ON ->
              if (changing) "Turning on…" else if (level != null) "On, $level%" else "On"
          DeviceState.OFF -> if (changing) "Turning off…" else "Off"
          DeviceState.OFFLINE -> if (changing) "Trying…" else "Offline"
        }
}

/** The colours a light can be given. The whites have a [warmth], 0 being the warmest. */
enum class HubColour(val label: String, val rgb: Int, val warmth: Int? = null) {
  Warm("Warm", 0xFFC47A, 0),
  Soft("Soft", 0xFFE0B5, 40),
  Daylight("Daylight", 0xF4F7FF, 100),
  Blue("Blue", 0x5B8DEF),
  Pink("Pink", 0xE58BB0),
}

/** How the last sync with the Tuya account that was asked for went. */
sealed interface SyncState {
  data object Ready : SyncState

  data object Busy : SyncState

  data class Done(val changes: Int) : SyncState

  data object Failed : SyncState
}

/** Home's devices: those given a place in that order, then the rest. */
internal fun onHome(devices: List<HubDevice>): List<HubDevice> =
    devices.filter { !it.hidden }.sortedBy { if (it.home > 0) it.home else Int.MAX_VALUE }

/** What "All off" would switch off. */
internal fun turnsOff(devices: List<HubDevice>): List<HubDevice> =
    devices.filter { it.state == DeviceState.ON && !it.staysOn }

internal class HubRoom(val name: String, val devices: List<HubDevice>)

/** Rooms by name, with anything not in one at the end. */
internal fun roomsOf(devices: List<HubDevice>): List<HubRoom> =
    devices
        .groupBy { it.room }
        .toSortedMap(compareBy<String> { it.isEmpty() }.thenBy(String.CASE_INSENSITIVE_ORDER) { it })
        .map { (room, list) -> HubRoom(room.ifEmpty { "Other" }, list) }

/** "3 on, 1 offline". */
internal fun houseSummary(devices: List<HubDevice>): String {
  val offline = devices.count { it.state == DeviceState.OFFLINE }
  return devicesSummary(devices) + if (offline > 0) ", $offline offline" else ""
}

internal fun devicesSummary(devices: List<HubDevice>): String =
    devices.count { it.state == DeviceState.ON }.let { if (it == 0) "All off" else "$it on" }
