/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.immortal.launcher.ScreensaverConfig
import com.immortal.launcher.settings.SettingsDomains
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val UPRIGHT = "w800dp-h1280dp-port-mdpi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w1280dp-h800dp-land-mdpi")
class SaverTest : HubPictures() {
  private val rain = HubWeather(9, 11, 6, 61, true, 481, 952, 0)
  private val player = PlayerView("Slow Morning", "The Harbour Set", "Spotify", true, 0.38f, null)
  private val look = SaverLook(ClockText("10", "24", "Thursday", "17 December"), true, rain, player)

  private fun hills(top: Int, bottom: Int) =
      Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).also {
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 0f, 320f, top, bottom, Shader.TileMode.CLAMP) }
        Canvas(it).drawRect(0f, 0f, 320f, 320f, paint)
      }

  private val pier = hills(0xFFE8A05A.toInt(), 0xFF2A3A55.toInt())
  private val beach = hills(0xFF9CC7D4.toInt(), 0xFFF4EFE4.toInt())

  private fun saver(name: String, look: SaverLook, photo: Bitmap = pier) =
      check("saver-$name") {
        Box(Modifier.fillMaxSize()) {
          Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
          SaverScreen(look)
        }
      }

  @Test fun corner() = saver("corner", look)

  @Test fun overALightPhoto() = saver("light", look.copy(bright = true), beach)

  @Test fun large() = saver("large", look.copy(face = SaverFace.Large))

  @Test fun stacked() = saver("stacked", look.copy(face = SaverFace.Stacked))

  @Test fun hands() = saver("hands", look.copy(face = SaverFace.Hands))

  @Test fun quiet() = saver("quiet", look.copy(weather = null, player = null))

  @Test fun withoutPhotos() = saver("plain", look.copy(photo = false))

  @Test fun withoutPhotos_dark() = saver("plain-dark", look.copy(photo = false, light = false))

  @Test fun night() = saver("night", look.copy(night = true))

  @Test fun aTimer() = saver("timer", look.copy(timer = "4:32"))

  @Test @Config(qualifiers = UPRIGHT) fun corner_upright() = saver("corner-upright", look)

  @Test @Config(qualifiers = UPRIGHT) fun large_upright() = saver("large-upright", look.copy(face = SaverFace.Large))

  @Test @Config(qualifiers = UPRIGHT)
  fun stacked_upright() = saver("stacked-upright", look.copy(face = SaverFace.Stacked))

  @Test @Config(qualifiers = UPRIGHT) fun hands_upright() = saver("hands-upright", look.copy(face = SaverFace.Hands))

  @Test @Config(qualifiers = UPRIGHT) fun plain_upright() = saver("plain-upright", look.copy(photo = false))

  @Test @Config(qualifiers = UPRIGHT) fun night_upright() = saver("night-upright", look.copy(night = true))

  /** The longest of everything, in the arrangement with the least room. */
  @Test
  @Config(qualifiers = UPRIGHT)
  fun longest_upright() =
      saver(
          "longest-upright",
          look.copy(
              clock = ClockText("20", "08", "Wednesday", "30 September"),
              weather = HubWeather(-10, -10, -12, 80, false, 481, 952, 0),
              player = player.copy(title = "Symphony No. 5 in C-sharp minor: IV. Adagietto"),
              face = SaverFace.Large))

  private val longTrack =
      player.copy(
          title = "Have Yourself A Merry Little Christmas - Remastered 1999",
          artist = "Frank Sinatra, The B. Swanson Quartet, Nelson Riddle")

  private fun showsWhole(text: String) {
    val node = compose.onNodeWithText(text).fetchSemanticsNode()
    val layouts = mutableListOf<TextLayoutResult>()
    node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
    val layout = layouts.single()
    assertFalse("\"$text\" is cut short", layout.isLineEllipsized(layout.lineCount - 1))
  }

  /** The whole name of the song, and everyone singing it, however the screen is arranged. */
  private fun longSong(face: SaverFace) {
    saver("long-${face.id}", look.copy(player = longTrack, face = face))
    showsWhole(longTrack.title)
    showsWhole(longTrack.artist)
  }

  @Test fun aLongSong_isShownWhole_corner() = longSong(SaverFace.Corner)

  @Test fun aLongSong_isShownWhole_large() = longSong(SaverFace.Large)

  @Test fun aLongSong_isShownWhole_stacked() = longSong(SaverFace.Stacked)

  @Test fun aLongSong_isShownWhole_hands() = longSong(SaverFace.Hands)

  @Test @Config(qualifiers = UPRIGHT) fun aLongSong_isShownWhole_upright() = longSong(SaverFace.Corner)

  /** While the first photo is on its way, everything already sits where it will stay. */
  @Test
  fun beforeThePhoto_theLayoutIsAlreadyTheSame() {
    val now = androidx.compose.runtime.mutableStateOf(look.copy(photo = false))
    compose.setContent { SaverScreen(now.value) }
    compose.waitForIdle()
    val song = compose.onNodeWithText(player.title).fetchSemanticsNode().boundsInRoot
    now.value = look
    compose.mainClock.advanceTimeBy(2_000)
    compose.waitForIdle()
    assertEquals(song, compose.onNodeWithText(player.title).fetchSemanticsNode().boundsInRoot)
  }

  /** Red is the light that least disturbs eyes used to the dark, or sleep. */
  @Test
  fun atNight_everythingIsRed() {
    saver("night-red", look.copy(night = true, timer = "4:32"))
    val shot = android.graphics.BitmapFactory.decodeFile("build/hub-screens/saver-night-red.png")
    var lit = 0
    for (x in 0 until shot.width) for (y in 0 until shot.height) {
      val p = shot.getPixel(x, y)
      val r = p shr 16 and 255
      if (maxOf(r, p shr 8 and 255, p and 255) < 40) continue
      lit++
      assertTrue("at $x, $y", (p shr 8 and 255) * 3 < r && (p and 255) * 6 < r)
    }
    assertTrue(lit > 1000)
  }

  @Test
  fun atNight_thereIsOnlyTheTime() {
    compose.setContent { SaverScreen(look.copy(night = true)) }
    compose.onNodeWithText("10:24").assertIsDisplayed()
    compose.onNodeWithText("Slow Morning").assertDoesNotExist()
    compose.onNodeWithText("Thursday 17 December").assertDoesNotExist()
  }

  @Test
  fun aPhotoIsCalledLight_byItsLowerPart_whereTheWordsGo() {
    assertTrue(isBright(beach))
    assertFalse(isBright(pier))
  }

  /** A hand over the sensor is not night, and neither is a lamp being passed the end of it. */
  @Test
  fun theRoomIsDark_onlyOnceItHasBeenForAWhile_andLightAgainSoon() {
    var lux by mutableStateOf<Float?>(null)
    var dark = false
    compose.mainClock.autoAdvance = false
    compose.setContent { dark = rememberDark(lux) }
    fun wait(seconds: Int) {
      androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
      repeat(seconds) { compose.mainClock.advanceTimeBy(1000L) }
    }
    wait(60)
    assertFalse("no sensor", dark)
    lux = 0f
    wait(10)
    lux = 30f
    wait(40)
    assertFalse("a hand passing", dark)
    // What the Portal Mini's sensor says in a dark room, with a photo lighting it a little.
    repeat(40) {
      lux = (it % 2).toFloat()
      wait(1)
    }
    assertTrue(dark)
    lux = 2f // the glow of the clock itself
    wait(60)
    assertTrue(dark)
    lux = 30f
    wait(6)
    assertFalse(dark)
  }

  // --- its settings -------------------------------------------------------------

  private val albums =
      listOf(
          SaverAlbum("folder", "Garden", "A folder on this Portal", pier.asImageBitmap(), true),
          SaverAlbum("default", "Scenery", "A new photo each time", beach.asImageBitmap(), false))
  private val state =
      SaverSettingsState(true, ScreensaverConfig.Settings(intervalSec = 60, overnightEnabled = true, overnightNightClock = true), albums, 300, 3)

  private fun settings(name: String, view: SaverSettingsView, light: Boolean = true) =
      check("saver-settings-$name") { SaverSettingsScreen(state.copy(light = light), SaverSettingsActions(), view) }

  @Test fun settings_photos() = settings("photos", SaverSettingsView())

  @Test fun settings_clock() = settings("clock", SaverSettingsView(SaverTab.Clock))

  @Test fun settings_night() = settings("night", SaverSettingsView(SaverTab.Night), false)

  @Test fun settings_hours() = settings("hours", SaverSettingsView(SaverTab.Night, SaverSheet.Hours), false)

  @Test fun settings_every() = settings("every", SaverSettingsView(sheet = SaverSheet.Every))

  @Test @Config(qualifiers = UPRIGHT) fun settings_photosUpright() = settings("photos-upright", SaverSettingsView())

  @Test @Config(qualifiers = UPRIGHT)
  fun settings_clockUpright() = settings("clock-upright", SaverSettingsView(SaverTab.Clock))

  @Test @Config(qualifiers = UPRIGHT)
  fun settings_nightUpright() = settings("night-upright", SaverSettingsView(SaverTab.Night), false)

  @Test
  fun settings_hidden() =
      check("saver-settings-hidden") {
        HiddenPhotosScreen(
            true, listOf(HiddenPhoto("a", pier), HiddenPhoto("b", beach), HiddenPhoto("c", null)), setOf("a", "c"), {}, {}, { _, _ -> })
      }

  private fun saved() = ScreensaverConfig.load(compose.activity)

  /** Every control against what is really stored, as the photo frame will read it. */
  @Test
  fun everySetting_isKept() {
    val view = SaverSettingsView()
    compose.setContent { SaverSettings(true, view, {}, {}, {}, {}) }
    compose.onNodeWithText("Show whole photos").performScrollTo().performClick()
    assertEquals(ScreensaverConfig.FIT_FIT, saved().fit)
    assertFalse(saved().blurBackground)
    compose.onNodeWithText("Change photo every").performScrollTo().performClick()
    compose.onNodeWithText("5 minutes").performClick()
    assertEquals(300, saved().intervalSec)

    compose.onNodeWithText("Clock").performClick()
    compose.onNodeWithText("Stacked").performClick()
    compose.onNodeWithText("Weather").performScrollTo().performClick()
    compose.onNodeWithText("What’s playing").performScrollTo().performClick()
    assertEquals("stacked", saved().hubFace)
    assertFalse(saved().showWeather)
    assertFalse(saved().showNowPlaying)

    compose.onNodeWithText("Night").performClick()
    compose.onNodeWithText("Night clock").performClick()
    assertTrue(saved().overnightEnabled && saved().overnightNightClock)
    compose.onNodeWithText("When the room is dark").performClick()
    assertTrue(saved().nightWhenDark)
    val from = saved().overnightStartMin
    compose.onNodeWithText("Hours").performClick()
    compose.onNodeWithContentDescription("Start later").performClick()
    compose.onNodeWithContentDescription("End earlier").performClick()
    compose.onNodeWithContentDescription("End earlier").performClick()
    assertEquals(from + 15, saved().overnightStartMin)
    assertEquals(7 * 60 - 30, saved().overnightEndMin)
    compose.onNodeWithContentDescription("Close").performClick()
    compose.onNodeWithText("Night clock").performClick()
    assertFalse(saved().overnightEnabled)
  }

  @Test
  fun choosingScenery_keepsTheAlbum_toGoBackTo() {
    ScreensaverConfig.setFolder(compose.activity, "/sdcard/Garden")
    compose.setContent { SaverSettings(true, SaverSettingsView(), {}, {}, {}, {}) }
    compose.onNodeWithText("Scenery").performClick()
    assertFalse(saved().usesFolder)
    compose.onNodeWithText("Garden").performClick()
    assertTrue(saved().usesFolder)
  }

  @Test
  fun hiddenPhotos_comeBackWhenUnticked() {
    val hidden = HiddenPhotos(compose.activity)
    hidden.add(listOf(pier))
    compose.setContent { HiddenPage(true, {}, {}) }
    compose.waitUntil(5000) { runCatching { compose.onNodeWithContentDescription("Hidden photo 1").assertIsDisplayed() }.isSuccess }
    compose.onNodeWithContentDescription("Hidden photo 1").performClick()
    assertFalse(HiddenPhotos(compose.activity).has(pier))
    compose.onNodeWithContentDescription("Hidden photo 1").performClick()
    assertTrue(HiddenPhotos(compose.activity).has(pier))
  }

  // --- everything else, from the settings list ------------------------------------

  @Test
  fun otherSettings_areDrawnFromTheList_inTheDesign() {
    check("settings-list") {
      SettingsPage(true, "Immortal settings", {}, {}) { wide ->
        SpecRows(SettingsDomains.immortal, wide, HUB_LEAVES_OUT)
      }
    }
    compose.onNodeWithText("Hide status bar").performClick()
    compose.onNodeWithText("Look").performClick()
    compose.onNodeWithText("Classic").performClick()
    assertEquals("classic", com.immortal.launcher.ImmortalSettings.skin(compose.activity))
  }

  @Test
  @Config(qualifiers = UPRIGHT)
  fun otherSettings_upright() =
      check("settings-list-upright") {
        SettingsPage(false, "More options", {}, {}) { wide -> SpecRows(SettingsDomains.screensaver, wide, SAVER_HAS) }
      }

  @Test
  fun aNumber_stepsWithinItsLimits() {
    compose.setContent {
      SettingsPage(true, "More options", {}, {}) { wide -> SpecRows(SettingsDomains.screensaver, wide, SAVER_HAS) }
    }
    compose.onNodeWithText("Idle screen-off").performScrollTo().performClick()
    compose.onNodeWithContentDescription("Less").performClick()
    assertEquals(0, saved().idleSleepMin)
    compose.onNodeWithContentDescription("More").performClick()
    assertEquals(5, saved().idleSleepMin)
  }
}
