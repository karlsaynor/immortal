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
 * Never in the night hours, when a bright screen would wake the room; then it waits for the day.
 */
class SpotifyWaker(
    private val installed: () -> Boolean,
    private val night: () -> Boolean,
    private val openSpotify: () -> Unit,
    private val backHome: () -> Unit,
    private val after: (Long, () -> Unit) -> Unit,
) {
  private var done = false

  fun onHomeShown() {
    if (done || night()) return
    done = true
    if (!installed()) return
    openSpotify()
    after(3_000L, backHome)
  }

  companion object {
    private const val TAG = "HubSpotify"
    private const val SPOTIFY = "com.spotify.music"
    private var shared: SpotifyWaker? = null

    /** Once for the whole launcher, however often Home is shown. */
    fun onHomeShown(context: Context) {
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
                      after = { ms, then -> Handler(Looper.getMainLooper()).postDelayed(then, ms) })
                  .also { shared = it }
      waker.onHomeShown()
    }
  }
}
