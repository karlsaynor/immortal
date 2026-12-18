/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.immortal.launcher.PhotoFrameController
import com.immortal.launcher.ScreensaverConfig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w1280dp-h800dp-land-mdpi")
class PhotoFrameTest {
  private val app = RuntimeEnvironment.getApplication()

  private fun photo(w: Int, h: Int, from: Int, to: Int, across: Boolean = true) =
      Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val end = if (across) w.toFloat() to 0f else 0f to h.toFloat()
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, end.first, end.second, from, to, Shader.TileMode.CLAMP) }
        Canvas(it).drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
      }

  private val sunset = photo(900, 600, Color.RED, Color.YELLOW)
  private val sea = photo(900, 600, Color.CYAN, Color.BLACK)
  private val tower = photo(600, 900, Color.WHITE, Color.BLUE, across = false)
  private val tree = photo(600, 900, Color.BLACK, Color.GREEN, across = false)

  @Test
  fun aHiddenPhoto_isKnownAgain_whereverItComesFrom_untilPutBack() {
    val hidden = HiddenPhotos(app)
    assertFalse(hidden.has(sunset))
    hidden.add(listOf(sunset))
    assertTrue(hidden.has(sunset.copy(Bitmap.Config.ARGB_8888, false)))
    assertTrue(HiddenPhotos(app).has(sunset)) // remembered
    assertTrue(hidden.has(Bitmap.createScaledBitmap(sunset, 450, 300, true))) // the same, smaller
    for (other in listOf(sea, tower, tree)) assertFalse(hidden.has(other))
    hidden.remove(listOf(sunset))
    assertFalse(HiddenPhotos(app).has(sunset))
  }

  @Test
  fun onlyPhotosThatWouldLeaveHalfTheScreenBare_arePaired() {
    assertTrue(wantsCompany(tower, 1280, 800))
    assertFalse(wantsCompany(sunset, 1280, 800))
    assertTrue(wantsCompany(sunset, 800, 1280))
    assertFalse(wantsCompany(tower, 800, 1280))
    assertFalse(wantsCompany(photo(700, 700, 0, 1), 1280, 800))
  }

  @Test
  fun aWholePhoto_sitsInAMount_withNothingCutOff() {
    val one = mounted(listOf(sunset), 1280, 800, HubLight)
    assertEquals(1280 to 800, one.width to one.height)
    assertEquals(Color.rgb(0xF5, 0xF1, 0xE8), one.getPixel(5, 5))
    // 900x600 fills the height inside the 48 margin: 1056 by 704, from 112 across.
    assertEquals(Color.RED, one.getPixel(114, 400))
    assertEquals(Color.rgb(0xF5, 0xF1, 0xE8), one.getPixel(106, 400))
    assertEquals(Color.rgb(0xDD, 0xD5, 0xC5), one.getPixel(103, 400)) // the line round it
  }

  @Test
  fun twoPhotos_goSideBySide_orOneAboveTheOtherWhenUpright() {
    val wide = mounted(listOf(tower, tree), 1280, 800, HubDark)
    assertTrue(Color.blue(wide.getPixel(380, 740)) > 200)
    assertTrue(Color.green(wide.getPixel(900, 740)) > 200)
    val upright = mounted(listOf(sunset, sea), 800, 1280, HubDark)
    assertTrue(Color.red(upright.getPixel(400, 330)) > 200)
    assertTrue(Color.red(upright.getPixel(400, 950)) < 60)
  }

  // --- the real frame, playing a folder -----------------------------------------

  private class Playing(val frame: PhotoFrameController, var exits: Int = 0)

  private fun play(vararg photos: Bitmap, then: Playing.() -> Unit) {
    val folder = File(app.filesDir, "Garden").apply { deleteRecursively(); mkdirs() }
    photos.forEachIndexed { i, p ->
      File(folder, "$i.png").outputStream().use { p.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    ScreensaverConfig.setFolder(app, folder.path)
    ScreensaverConfig.setShuffle(app, false)
    // The slow zoom of a filled screen would run Robolectric's clock on past the next photo.
    ScreensaverConfig.setFit(app, ScreensaverConfig.FIT_FIT)
    val activity = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get()
    val playing = Playing(PhotoFrameController(activity))
    playing.frame.onExit = { playing.exits++ }
    activity.setContentView(playing.frame.view)
    playing.frame.start()
    playing.frame.controls!!.gotIt()
    try {
      settle { playing.frame.controls!!.state.title == "Garden" && playing.frame.onShow.isNotEmpty() }
      playing.then()
    } finally {
      playing.frame.stop()
    }
  }

  private fun settle(done: () -> Boolean) {
    repeat(400) {
      shadowOf(Looper.getMainLooper()).idle()
      if (done()) return
      Thread.sleep(10)
    }
    throw AssertionError("it never got there")
  }

  private fun Playing.tap(x: Float = 640f, y: Float = 300f, to: Float = x) {
    for ((action, at) in listOf(MotionEvent.ACTION_DOWN to x, MotionEvent.ACTION_UP to to)) {
      frame.onTouch(MotionEvent.obtain(0, 0, action, at, y, 0))
    }
    shadowOf(Looper.getMainLooper()).idle()
  }

  private fun Playing.shows(p: Bitmap) = frame.onShow.singleOrNull()?.let { HiddenPhotos.alike(it, p) } == true

  @Test
  fun aTap_bringsTheControls_andHoldsThePhoto_ratherThanLeaving() = play(sunset, sea) {
    assertTrue(shows(sunset))
    tap()
    assertEquals(0, exits)
    assertTrue(frame.controls!!.state.open)
    assertTrue(frame.controls!!.holding)
    tap()
    assertFalse(frame.controls!!.state.open)
    assertFalse(frame.controls!!.holding)
    frame.controls!!.state.actions.onBack()
    assertEquals(1, exits)
  }

  @Test
  fun theOldDashboard_neverCoversTheHubsOwnClock_evenWhenSwitchedOn() {
    ScreensaverConfig.setAmbientDashboard(app, true)
    try {
      play(sunset, sea) {
        // Its first card would come at 45 seconds, then every 90.
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(50))
        assertFalse(frame.dashboardVisible)
      }
    } finally {
      ScreensaverConfig.setAmbientDashboard(app, false)
    }
  }

  @Test
  fun theControls_goByThemselves_butNotWhileBeingUsed() {
    fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(seconds))
    val controls = PhotoControls(app, PhotoActions(), {}, {})
    controls.toggle()
    pass(6)
    controls.state.actions.onPause() // a screensaver gives the buttons their touches directly
    pass(6)
    assertTrue(controls.state.open)
    pass(3)
    assertFalse(controls.state.open)
    assertTrue("still paused", controls.holding)
  }

  @Test
  fun hidingAPhoto_movesOn_andUndoBringsItBack() = play(sunset, sea, photo(900, 600, Color.BLACK, Color.MAGENTA)) {
    tap()
    val a = frame.controls!!.state.actions
    a.onHide()
    settle { shows(sea) }
    assertEquals(1, frame.controls!!.state.hidden)
    a.onUndo()
    settle { shows(sunset) }
    assertEquals(0, frame.controls!!.state.hidden)
    a.onHide()
    settle { shows(sea) }
    a.onPrevious()
    settle { !shows(sea) }
    assertFalse("back past the start, not to the hidden one", shows(sunset))
    assertEquals(0, frame.controls!!.state.hidden)
  }

  @Test
  fun hidingEverything_leavesSceneryRatherThanGoingRoundForEver() = play(sunset) {
    tap()
    frame.controls!!.state.actions.onHide()
    settle { frame.controls!!.state.scenery == Scenery.AllHidden }
  }

  @Test
  fun wholePhotos_pairUp_andTheNextPairFollows() {
    ScreensaverConfig.setBlurBackground(app, false)
    play(tower, tree, sunset) {
      assertEquals(2, frame.onShow.size)
      assertTrue(frame.controls!!.state.pair)
      frame.next()
      settle { shows(sunset) }
      assertFalse(frame.controls!!.state.pair)
    }
  }

  @Test
  fun theNightClock_stillLeavesWithOneTap() {
    val frame = PhotoFrameController(app)
    var exits = 0
    frame.onExit = { exits++ }
    for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
      frame.onTouch(MotionEvent.obtain(0, 0, a, 600f, 300f, 0))
    }
    assertEquals(1, exits)
  }
}
