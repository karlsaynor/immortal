/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher

import android.app.Application
import android.os.Looper
import android.provider.Settings
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Meta's Home makes itself the screensaver every time it opens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ScreensaverGuardTest {
  private val app = RuntimeEnvironment.getApplication()
  private val metas = "com.facebook.alohaapps.launcher/com.facebook.aloha.app.home.touch.HomeDreamService"

  private fun set(value: String) {
    Settings.Secure.putString(app.contentResolver, "screensaver_components", value)
    app.contentResolver.notifyChange(Settings.Secure.getUriFor("screensaver_components"), null)
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
  }

  private fun now() = Settings.Secure.getString(app.contentResolver, "screensaver_components")

  @Test
  fun whenMetasHomeTakesTheScreensaver_itIsTakenBack() {
    SettingsGuard.watchScreensaver(app)
    set(metas)
    assertTrue(now(), now().endsWith("com.immortal.launcher.PhotoDreamService"))
  }

  @Test
  fun aPortalKeptDark_isNotLitUpByIt() {
    SettingsGuard.watchScreensaver(app)
    SettingsGuard.setSystemScreensaverEnabled(app, false)
    set(metas)
    assertEquals(0, Settings.Secure.getInt(app.contentResolver, "screensaver_enabled"))
  }

  @Test
  fun withImmortalsScreensaverSwitchedOff_othersAreLeftAlone() {
    ScreensaverConfig.setEnabled(app, false)
    SettingsGuard.watchScreensaver(app)
    set(metas)
    assertEquals(metas, now())
  }
}
