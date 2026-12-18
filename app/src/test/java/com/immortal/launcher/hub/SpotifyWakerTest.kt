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
  fun onlyOnce_eachTimeTheLauncherStarts() {
    val w = waker()
    w.onHomeShown()
    later!!()
    w.onHomeShown()
    w.onHomeShown()
    assertEquals(listOf("spotify", "home"), did)
  }

  @Test
  fun notAtNight_butWhenHomeIsNextShownInTheDay() {
    var night = true
    val w =
        SpotifyWaker({ true }, { night }, { did += "spotify" }, { did += "home" }) { _, then -> later = then }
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
