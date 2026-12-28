/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.immortal.launcher.HomeActivity
import com.immortal.launcher.ScreensaverConfig
import com.immortal.launcher.SleepScheduler
import java.util.Calendar

/**
 * Spotify follows the account, so while it runs here Home shows what plays on any speaker. But it
 * only shares that once its own screen has been open, and nothing brings it back after it has been
 * closed. So each time the launcher starts, Home opens Spotify for a moment and comes straight back.
 * Left running for hours it can also fall quiet, still open but sharing nothing. So when Home is
 * shown with nothing playing, at most every half hour, it first nudges Spotify in the background and,
 * if that is not enough, opens it for a moment again, but only if Home is still the thing in front.
 * Never in the night hours, when a bright screen would wake the room; then it waits for the day.
 */
class SpotifyWaker(
    private val installed: () -> Boolean,
    private val night: () -> Boolean,
    private val openSpotify: () -> Unit,
    private val backHome: () -> Unit,
    private val after: (Long, () -> Unit) -> Unit,
    private val sharing: () -> Boolean = { false },
    private val nudge: () -> Unit = {},
    private val now: () -> Long = { 0L },
    private val homeInFront: () -> Boolean = { true },
    private val inCall: () -> Boolean = { false },
) {
  private var woken = false
  private var last = 0L

  fun onHomeShown() {
    if (night() || !installed() || inCall()) return
    val t = now()
    if (!woken) {
      woken = true
      last = t
      open()
      return
    }
    if (sharing() || t - last < AGAIN_AFTER) return
    last = t
    nudge()
    after(5_000L) { if (!sharing() && !night() && !inCall() && homeInFront()) open() }
  }

  private fun open() {
    openSpotify()
    // A call answered or placed in the meantime has the screen now.
    after(3_000L) { if (!inCall()) backHome() }
  }

  companion object {
    private const val TAG = "HubSpotify"
    private const val SPOTIFY = "com.spotify.music"
    private const val AGAIN_AFTER = 30 * 60_000L
    private var shared: SpotifyWaker? = null
    @Volatile private var front: () -> Boolean = { false }

    /** One waker for the whole launcher. [inFront] says whether Home is still what is on screen. */
    fun onHomeShown(context: Context, inFront: () -> Boolean) {
      front = inFront
      val app = context.applicationContext
      val waker =
          shared
              ?: SpotifyWaker(
                      installed = { app.packageManager.getLaunchIntentForPackage(SPOTIFY) != null },
                      night = {
                        val hours = ScreensaverConfig.load(app)
                        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
                        SleepScheduler.inWindow(now, hours.overnightStartMin, hours.overnightEndMin)
                      },
                      openSpotify = {
                        Log.i(TAG, "opening Spotify so it shares what is playing")
                        app.packageManager.getLaunchIntentForPackage(SPOTIFY)?.let {
                          runCatching {
                            app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
                          }
                        }
                      },
                      backHome = {
                        // Pressing Home is never refused; starting Home from behind another app can be.
                        if (com.immortal.launcher.RemoteInput.host()
                            ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) != true)
                        runCatching {
                          app.startActivity(
                              Intent(app, HomeActivity::class.java)
                                  .addFlags(
                                      Intent.FLAG_ACTIVITY_NEW_TASK or
                                          Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                          Intent.FLAG_ACTIVITY_NO_ANIMATION))
                        }
                      },
                      after = { ms, then -> Handler(Looper.getMainLooper()).postDelayed(then, ms) },
                      sharing = { com.immortal.launcher.NowPlayingHub.current != null },
                      nudge = { nudge(app) },
                      now = { android.os.SystemClock.elapsedRealtime() },
                      homeInFront = { front() },
                      inCall = { Calls.hasTheScreen(app) })
                  .also { shared = it }
      waker.onHomeShown()
    }

    /** Asking Spotify for its music library, as a car or watch would, wakes it without showing it. */
    private fun nudge(app: Context) {
      Log.i(TAG, "nudging Spotify in the background")
      runCatching {
        var browser: android.media.browse.MediaBrowser? = null
        browser =
            android.media.browse.MediaBrowser(
                app,
                android.content.ComponentName(SPOTIFY, "com.spotify.mediabrowserservice.mediabrowserservice.SpotifyMediaBrowserService"),
                object : android.media.browse.MediaBrowser.ConnectionCallback() {
                  override fun onConnectionFailed() { Log.i(TAG, "Spotify turned the nudge away") }
                  override fun onConnected() { Log.i(TAG, "Spotify took the nudge") }
                },
                null)
        browser.connect()
        Handler(Looper.getMainLooper()).postDelayed({ runCatching { browser?.disconnect() } }, 10_000L)
      }
    }
  }
}
