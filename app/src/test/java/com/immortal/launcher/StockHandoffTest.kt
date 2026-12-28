/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */


package com.immortal.launcher

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Meta's Home, freshly started, asks for the screensaver and dismisses it over and over, which hid
 * it behind the photo frame before anyone could be called from it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StockHandoffTest {
  private val context: Context = ApplicationProvider.getApplicationContext()

  private fun on() = Settings.Secure.getInt(context.contentResolver, "screensaver_enabled", -1)

  @Test
  fun metasHome_cannotStartTheScreensaver_whileItIsOpenForACall() {
    SettingsGuard.reaffirmScreensaver(context)
    assertEquals(1, on())
    DreamPolicy.markBridge(context)
    assertEquals(0, on())
  }

  @Test
  fun leftThere_theScreensaverIsBackOnceTheScreenGoesOff() {
    DreamPolicy.markBridge(context)
    DreamPolicy.onScreenOff(context)
    assertEquals(1, on())
  }

  @Test
  fun aSleepOfOurOwn_isLeftAlone() {
    DreamPolicy.clearBridge(context)
    SettingsGuard.setSystemScreensaverEnabled(context, false)
    DreamPolicy.onScreenOff(context)
    assertEquals(0, on())
  }
}
