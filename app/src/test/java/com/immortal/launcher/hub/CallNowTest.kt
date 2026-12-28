/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the screen belongs to a call, so that nothing of ours may come over it. */
class CallNowTest {
  private fun call(mode: Int = AudioManager.MODE_NORMAL, front: String? = null, placing: Boolean = false) =
      callHasTheScreen(mode, front, placing)

  @Test
  fun aCallWithTheSound_ringingOrUnderWay() {
    assertTrue(call(AudioManager.MODE_IN_COMMUNICATION))
    assertTrue(call(AudioManager.MODE_IN_CALL))
    assertTrue(call(AudioManager.MODE_RINGTONE))
  }

  @Test
  fun aVideoCallStillRingingOut_hasNoSoundYet_butIsOnTheScreen() {
    assertTrue(call(front = "com.facebook.aloha.app.whatsapp"))
    assertTrue(call(front = "com.facebook.aloha.app.messenger"))
  }

  @Test
  fun oneBeingPlaced_countsToo() = assertTrue(call(front = "com.facebook.alohaapps.launcher", placing = true))

  @Test
  fun otherwiseNot() {
    assertFalse(call())
    assertFalse(call(front = "com.immortal.launcher"))
    assertFalse(call(front = "com.facebook.alohaapps.contacts"))
  }
}
