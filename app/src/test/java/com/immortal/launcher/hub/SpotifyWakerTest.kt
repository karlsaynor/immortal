/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import org.junit.Assert.assertEquals
import org.junit.Test

class SpotifyWakerTest {
  private val did = mutableListOf<String>()
  private var later: (() -> Unit)? = null
  private var wait = 0L

  private fun waker(installed: Boolean = true, night: Boolean = false) =
      SpotifyWaker(
          installed = { installed },
          night = { night },
          openSpotify = { did += "spotify" },
          backHome = { did += "home" },
          after = { ms, then ->
            wait = ms
            later = then
          })

  @Test
  fun spotifyIsOpened_thenHomeComesBack_aMomentLater() {
    waker().onHomeShown()
    assertEquals(listOf("spotify"), did)
    assertEquals(3_000L, wait)
    later!!()
    assertEquals(listOf("spotify", "home"), did)
  }

  @Test
  fun notAgain_whileItStillSharesOrWithinHalfAnHour() {
    val w = waker()
    w.onHomeShown()
    later!!()
    w.onHomeShown()
    w.onHomeShown()
    assertEquals(listOf("spotify", "home"), did)
  }

  // Later in the day: Spotify can fall quiet while it still runs.
  private var clock = 0L
  private var sharing = false
  private var front = true
  private var inCall = false
  private val jobs = mutableListOf<Pair<Long, () -> Unit>>()

  private fun dayWaker() =
      SpotifyWaker(
          installed = { true },
          night = { false },
          openSpotify = { did += "spotify" },
          backHome = { did += "home" },
          after = { ms, then -> jobs += ms to then },
          sharing = { sharing },
          nudge = { did += "nudge" },
          now = { clock },
          homeInFront = { front },
          inCall = { inCall })

  private fun runJobs() {
    while (jobs.isNotEmpty()) jobs.removeAt(0).second()
  }

  private fun startedAndSettled(): SpotifyWaker {
    val w = dayWaker()
    w.onHomeShown()
    runJobs()
    did.clear()
    return w
  }

  @Test
  fun quietAfterHalfAnHour_aNudgeInTheBackgroundFirst() {
    val w = startedAndSettled()
    clock += 31 * 60_000L
    w.onHomeShown()
    assertEquals(listOf("nudge"), did)
    assertEquals(5_000L, jobs.single().first)
    sharing = true // the nudge was enough
    runJobs()
    assertEquals(listOf("nudge"), did)
  }

  @Test
  fun stillQuietAfterTheNudge_spotifyIsOpenedForAMoment() {
    val w = startedAndSettled()
    clock += 31 * 60_000L
    w.onHomeShown()
    runJobs()
    assertEquals(listOf("nudge", "spotify", "home"), did)
  }

  @Test
  fun neverOpenedOverSomethingElse() {
    val w = startedAndSettled()
    clock += 31 * 60_000L
    w.onHomeShown()
    front = false // the month, a call, the screensaver
    runJobs()
    assertEquals(listOf("nudge"), did)
  }

  @Test
  fun aCallBegunWhileSpotifyIsOpen_isNotTakenAwayForHome() {
    dayWaker().onHomeShown()
    inCall = true
    runJobs()
    assertEquals(listOf("spotify"), did)
  }

  @Test
  fun spotifyIsNeverOpenedOverACall() {
    val w = dayWaker()
    inCall = true
    w.onHomeShown()
    assertEquals(emptyList<String>(), did)
    inCall = false
    w.onHomeShown() // its first time was only put off
    assertEquals(listOf("spotify"), did)
  }

  @Test
  fun whileItShares_orTooSoon_nothing() {
    val w = startedAndSettled()
    clock += 10 * 60_000L
    w.onHomeShown()
    assertEquals(emptyList<String>(), did)
    clock += 40 * 60_000L
    sharing = true
    w.onHomeShown()
    assertEquals(emptyList<String>(), did)
  }

  @Test
  fun notAtNight_butWhenHomeIsNextShownInTheDay() {
    var night = true
    val w =
        SpotifyWaker({ true }, { night }, { did += "spotify" }, { did += "home" }, after = { _, then -> later = then })
    w.onHomeShown()
    assertEquals(emptyList<String>(), did)
    night = false
    w.onHomeShown()
    assertEquals(listOf("spotify"), did)
  }

  @Test
  fun withoutSpotify_nothing() {
    waker(installed = false).onHomeShown()
    assertEquals(emptyList<String>(), did)
  }
}
