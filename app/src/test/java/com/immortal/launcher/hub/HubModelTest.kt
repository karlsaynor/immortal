/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import com.immortal.launcher.NowPlayingState
import com.immortal.launcher.PlaybackState
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HubModelTest {
  private val zone = TimeZone.getDefault()
  private val locale = Locale.getDefault()

  @Before
  fun setUp() {
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
    Locale.setDefault(Locale.US) // the Portal may be set to US English; Home must not follow it
  }

  @After
  fun tearDown() {
    TimeZone.setDefault(zone)
    Locale.setDefault(locale)
  }

  // Thursday 17 December 2026, 09:05 GMT
  private val now = 1_797_498_300_000L

  @Test
  fun clock_is24Hour_andBritish_whateverTheLocale() {
    assertEquals(ClockText("09", "05", "Thursday", "17 December"), clockText(now))
    assertEquals("21", clockText(now + 12 * 3_600_000L).hour)
  }

  @Test
  fun light_fromSunriseToSunset() {
    assertFalse(isLight(minute = 479, sunrise = 480, sunset = 950))
    assertTrue(isLight(480, 480, 950))
    assertTrue(isLight(949, 480, 950))
    assertFalse(isLight(950, 480, 950))
  }

  @Test
  fun weather_parses() {
    val w =
        parseWeather(
            """{"current":{"temperature_2m":8.6,"weather_code":61,"is_day":1},
                "daily":{"temperature_2m_max":[11.2],"temperature_2m_min":[-0.4],
                "sunrise":["2026-12-17T08:01"],"sunset":["2026-12-17T15:52"]}}""",
            now)
    assertEquals(HubWeather(9, 11, 0, 61, true, 481, 952, now), w)
    assertEquals("Light rain", w.condition)
    assertEquals("High 11°, low 0°", w.range)
  }

  @Test
  fun weather_hasTheNextDay_fromThisHour_andTheWeek() {
    val hours = (0 until 168).map { "\"2026-12-%02dT%02d:00\"".format(17 + it / 24, it % 24) }
    fun each(n: Int, of: (Int) -> Any?) = (0 until n).map(of).joinToString(",", "[", "]")
    val w =
        parseWeather(
            """{"current":{"time":"2026-12-17T18:45","temperature_2m":8.6,"weather_code":61,"is_day":0,
                "apparent_temperature":5.5,"relative_humidity_2m":81,"wind_speed_10m":12.4,"wind_direction_10m":231},
                "hourly":{"time":$hours,"temperature_2m":${each(168) { it }},"weather_code":${each(168) { 3 }},
                "is_day":${each(168) { 0 }},"precipitation_probability":${each(168) { if (it == 20) null else 40 }}},
                "daily":{"time":${each(7) { "\"2026-12-${17 + it}\"" }},"weather_code":${each(7) { 3 }},
                "temperature_2m_max":${each(7) { 10 + it }},"temperature_2m_min":${each(7) { it }},
                "precipitation_probability_max":${each(7) { 10 * it }},
                "sunrise":${each(7) { "\"2026-12-17T08:01\"" }},"sunset":${each(7) { "\"2026-12-17T15:52\"" }}}}""",
            now)
    assertEquals(listOf(9, 10, 0), listOf(w.temp, w.high, w.low))
    val d = w.detail!!
    assertEquals(listOf<Any>(6, 81, 12, "SW"), listOf(d.feels, d.humidity, d.wind, d.windFrom))
    assertEquals(24, d.hours.size)
    assertEquals(listOf("Now", "19:00", "20:00"), d.hours.take(3).map { it.label })
    assertEquals(listOf(18, 19, 20), d.hours.take(3).map { it.temp })
    assertEquals(listOf(40, 40, 0), d.hours.take(3).map { it.rain })
    assertEquals(listOf("Today", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed"), d.days.map { it.label })
    assertEquals(WeatherDay("Fri", 3, 11, 1, 10), d.days[1])
  }

  @Test
  fun clockTimes_areWrittenInFull() {
    assertEquals("08:01", clockTime(481))
    assertEquals("15:52", clockTime(952))
  }

  @Test
  fun weather_usesCelsius_andTheDevicesPlace() {
    val url = weatherUrl(51.5, -0.1)
    assertTrue(url.contains("temperature_unit=celsius"))
    assertTrue(url.contains("latitude=51.5&longitude=-0.1"))
  }

  @Test
  fun weather_goesStaleRatherThanShowingThisMorning() {
    val w = HubWeather(9, 11, 6, 61, true, 481, 952, now)
    assertTrue(w.isFresh(now + 2 * 3_600_000L))
    assertFalse(w.isFresh(now + 4 * 3_600_000L))
  }

  @Test
  fun everyWeatherCode_hasWordsAndAnIcon() {
    val codes = listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77,
        80, 81, 82, 85, 86, 95, 96, 99)
    for (c in codes) for (day in listOf(true, false)) {
      assertTrue("$c", condition(c, day).isNotBlank())
      assertFalse("$c", condition(c, day) == "Unknown")
      assertTrue("$c fits beside the temperature", condition(c, day).length <= 14)
    }
    assertEquals("Sunny", condition(0, true))
    assertEquals("Clear", condition(0, false))
    assertEquals(HubIcon.Moon, weatherIcon(0, false))
    assertEquals(HubIcon.MoonCloud, weatherIcon(2, false))
    assertEquals(HubIcon.Snow, weatherIcon(86, true))
  }

  private fun track(state: PlaybackState, title: String = "Slow Morning", at: Long = 0) =
      NowPlayingState(state = state, title = title, positionMs = at, durationMs = 200_000)

  @Test
  fun player_showsWhilePlaying_andForTenMinutesAfterPausing() {
    var p = playerAfter(null, track(PlaybackState.PLAYING), 1_000)
    assertTrue(p!!.visibleAt(99_999_999))
    p = playerAfter(p, track(PlaybackState.PAUSED), 5_000)
    assertTrue(p!!.visibleAt(5_000 + 10 * 60_000 - 1))
    assertFalse(p.visibleAt(5_000 + 10 * 60_000))
    // A repeat of the same paused track must not restart the ten minutes.
    p = playerAfter(p, track(PlaybackState.PAUSED), 300_000)
    assertEquals(5_000L, p!!.pausedAt)
    assertNull(playerAfter(p, null, 400_000))
  }

  @Test
  fun player_progressMovesOnWhilePlaying_andHoldsWhilePaused() {
    val p = playerAfter(null, track(PlaybackState.PLAYING, at = 50_000), 1_000)!!
    assertEquals(0.25f, p.progressAt(1_000), 0.001f)
    assertEquals(0.5f, p.progressAt(51_000), 0.001f)
    assertEquals(1f, p.progressAt(900_000), 0.001f)
    val paused = playerAfter(p, track(PlaybackState.PAUSED, at = 100_000), 51_000)!!
    assertEquals(0.5f, paused.progressAt(99_000), 0.001f)
    val live = playerAfter(null, track(PlaybackState.PLAYING).copy(durationMs = 0), 0)!!
    assertEquals(0f, live.progressAt(5_000), 0f)
  }

  @Test
  fun player_saysWhereTheMusicIs() {
    assertEquals("Spotify on this Portal", playerSource(playing = true, app = "Spotify"))
    assertEquals("Paused on this Portal", playerSource(playing = false, app = "Spotify"))
    assertEquals("Music on this Portal", playerSource(playing = true, app = null))
  }

  @Test
  fun devices_sayTheirStateInWords() {
    fun d(state: DeviceState, level: Int? = null, changing: Boolean = false) =
        HubDevice("a", "Kitchen", HubIcon.Pendant, state, level, changing)
    assertEquals("On, 80%", d(DeviceState.ON, 80).label)
    assertEquals("On", d(DeviceState.ON).label)
    assertEquals("Off", d(DeviceState.OFF, 80).label)
    assertEquals("Offline", d(DeviceState.OFFLINE).label)
    assertEquals("Turning on…", d(DeviceState.ON, changing = true).label)
    assertEquals("Turning off…", d(DeviceState.OFF, changing = true).label)
    assertEquals("Trying…", d(DeviceState.OFFLINE, changing = true).label)
    assertEquals("2 on", devicesSummary(listOf(d(DeviceState.ON), d(DeviceState.ON), d(DeviceState.OFF))))
    assertEquals("All off", devicesSummary(listOf(d(DeviceState.OFFLINE))))
  }

  @Test
  fun design_fillsTheScreenInEitherOrientation_withoutOverflowing() {
    assertEquals(1f, designScale(1280f, 800f), 0.001f)
    assertEquals(1f, designScale(800f, 1280f), 0.001f)
    assertEquals(1.35f, designScale(1920f, 1080f), 0.001f)
  }
}
