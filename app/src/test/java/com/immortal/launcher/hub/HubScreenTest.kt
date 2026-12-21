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
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import android.content.Intent
import com.immortal.launcher.PhotoFramePreviewActivity
import com.immortal.launcher.ScreensaverConfig
import com.immortal.launcher.TimerStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Lays Home out at the Portal Mini's size, checks everything stays on screen and big enough to
 * touch, and saves a picture of each state to app/build/hub-screens.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w1280dp-h800dp-land-mdpi")
class HubScreenTest : HubPictures() {
  private val clock = ClockText("10", "24", "Thursday", "17 December")
  private val longClock = ClockText("20", "08", "Wednesday", "30 September")
  private val rain = HubWeather(9, 11, 6, 61, true, 481, 952, 0)
  private val widest = HubWeather(-10, -10, -12, 80, false, 481, 952, 0)
  private val player =
      PlayerView("Slow Morning", "The Harbour Set", "Spotify", true, 0.38f, null)
  private val longPlayer =
      player.copy(
          title = "Symphony No. 5 in C-sharp minor: IV. Adagietto",
          artist = "Berliner Philharmoniker and Sir Simon Rattle",
          playing = false)
  private val devices =
      listOf(
          HubDevice("1", "Kitchen", HubIcon.Pendant, DeviceState.ON, 80),
          HubDevice("2", "Lounge lamp", HubIcon.Lamp, DeviceState.ON, 45),
          HubDevice("3", "Hall", HubIcon.Bulb, DeviceState.OFF),
          HubDevice("4", "Tree lights", HubIcon.TreeLights, DeviceState.ON, changing = true),
          HubDevice("5", "Coffee", HubIcon.Coffee, DeviceState.OFF),
          HubDevice("6", "Fan", HubIcon.Bulb, DeviceState.OFFLINE))

  private fun check(name: String, state: HubState) = check(name) { HubScreen(state, HubActions()) }

  @Test fun landscape_today() = check("landscape-today", HubState(clock, true, rain))

  @Test fun landscape_music() = check("landscape-music", HubState(clock, true, rain, player))

  @Test fun landscape_devices() =
      check("landscape-devices", HubState(clock, true, rain, player, devices))

  private val christmas =
      player.copy(title = "Frosty the Snowman (with The Cass County Boys)", artist = "Gene Autry, Cass County Boys")

  private fun showsWhole(text: String) {
    val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
    compose.onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
    val layout = layouts.single()
    assertFalse("\"$text\" is cut short", layout.isLineEllipsized(layout.lineCount - 1))
  }

  /** The lights and plugs are there to reach, not to look at: the time and the music lead. */
  @Test
  fun theControls_stayQuiet_andTheSongShowsWhole() {
    check("landscape-christmas", HubState(clock, true, rain, christmas, devices + devices.map { it.copy(id = it.id + "b") }))
    val dial = compose.onAllNodesWithText("Kitchen", useUnmergedTree = true).fetchSemanticsNodes().first()
    val each = generateSequence(dial) { it.parent }.first { SemanticsActions.OnClick in it.config }
    assertTrue("the controls are ${each.size.height}px tall", each.size.height <= 170)
    assertTrue("only ${each.size.width}px wide each, so seven show", each.size.width <= 175)
    showsWhole(christmas.title)
    showsWhole(christmas.artist)
  }

  /** The time and the date open the month, in both arrangements. */
  @Test
  fun theTimeAndDate_openTheMonth() {
    var opened = 0
    compose.setContent { HubScreen(HubState(clock, true, rain, player, devices), HubActions(onCalendar = { opened++ })) }
    compose.onNodeWithContentDescription("10:24, Thursday 17 December. Open the calendar").performClick()
    assertEquals(1, opened)
  }

  /** The controls sit down by the calls, leaving the open space under the time and music. */
  @Test
  fun theControls_sitDownByTheCalls() {
    check("landscape-lower", HubState(clock, true, rain, player, devices))
    val dial = compose.onAllNodesWithText("Kitchen", useUnmergedTree = true).fetchSemanticsNodes().first()
    val bottom = generateSequence(dial) { it.parent }.first { SemanticsActions.OnClick in it.config }.boundsInRoot.bottom
    val call = compose.onNodeWithText("Call").fetchSemanticsNode().boundsInRoot.top
    assertTrue("${call - bottom}px between the controls and the calls", call - bottom <= 70)
  }

  @Test fun landscape_dark() =
      check("landscape-dark", HubState(longClock, false, widest, longPlayer, devices))

  /** Real names, which are longer than the design's, and every state a dial can be in. */
  private val longNames =
      listOf(
          HubDevice("1", "Desk lamps", HubIcon.Lamp, DeviceState.ON),
          HubDevice("2", "Freezer", HubIcon.Plug, DeviceState.UNKNOWN),
          HubDevice("3", "Corner lamp", HubIcon.Lamp, DeviceState.ON, 100),
          HubDevice("4", "Fairy tree & Shelf lamp", HubIcon.TreeLights, DeviceState.OFF, changing = true),
          HubDevice("5", "Garden fairy lights", HubIcon.TreeLights, DeviceState.OFFLINE, changing = true),
          HubDevice("6", "Radio", HubIcon.Plug, DeviceState.OFFLINE))

  @Test
  fun landscape_longNames() {
    check("landscape-long-names", HubState(clock, true, rain, player, longNames))
    showsWhole("Fairy tree & Shelf lamp")
  }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_longNames() =
      check("portrait-long-names", HubState(clock, false, rain, player, longNames))

  @Test
  fun pressingADial_saysWhichDevice() {
    val pressed = mutableListOf<String>()
    compose.setContent {
      HubScreen(
          HubState(clock, true, rain, null, longNames), HubActions(onDevice = { pressed += it.id }))
    }
    compose.onNodeWithText("Corner lamp", substring = true).performClick()
    assertEquals(listOf("3"), pressed)
  }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun theHouseButton_saysHowManyAreOn_whicheverWayUp() {
    compose.setContent { HubScreen(HubState(clock, true, rain, devices = devices, house = "5 on"), HubActions()) }
    compose.onNodeWithText("5 on").assertIsDisplayed()
  }

  @Test fun landscape_noInternet() = check("landscape-no-internet", HubState(clock, true))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_today() = check("portrait-today", HubState(clock, true, rain))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_dark() =
      check("portrait-dark", HubState(longClock, false, widest, longPlayer, devices))

  @Test
  @Config(qualifiers = "w1280dp-h800dp-land-mdpi", fontScale = 1.3f)
  fun systemFontSize_doesNotBreakHome() = check("landscape-large-font", HubState(clock, true, rain, player))

  /** The apps are looked up in the background. */
  private fun appsAreUp() =
      compose.waitUntil(5000) { runCatching { compose.onNodeWithText("Get more").assertIsDisplayed() }.isSuccess }

  private fun back() = compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

  @Test
  fun apps_andItsSettings_stayInTheDesign_andBackGoesOneStep() {
    HubCache.weather = rain.copy(fetchedAt = System.currentTimeMillis()) // no network in tests
    compose.setContent { HubHome(mutableStateOf(null), onCall = {}) }
    compose.onNodeWithText("Apps").performClick()
    appsAreUp()
    compose.onNodeWithText("Settings").performClick()
    compose.onNodeWithText("Photos and screensaver").assertIsDisplayed()
    back()
    appsAreUp()
    back()
    compose.onNodeWithText("Get more").assertDoesNotExist()
    compose.onNodeWithText("Apps").performClick()
    compose.onNodeWithText("Settings").performClick()
    compose.onNodeWithContentDescription("Home").performClick()
    compose.onNodeWithText("Photos and screensaver").assertDoesNotExist()
    compose.onNodeWithText("Apps").assertIsDisplayed()
  }

  // --- night clock -------------------------------------------------------------

  private fun pressingTheMoon_asksForTheNightClock() {
    var night = 0
    compose.setContent { HubScreen(HubState(clock, false, rain, player), HubActions(onNight = { night++ })) }
    compose.onNodeWithContentDescription("Night clock").assertIsDisplayed().performClick()
    assertEquals(1, night)
  }

  @Test fun theMoon_asksForTheNightClock_landscape() = pressingTheMoon_asksForTheNightClock()

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun theMoon_asksForTheNightClock_portrait() = pressingTheMoon_asksForTheNightClock()

  @Test
  fun theMoon_showsTheNightClock_onlyWithinTheNightHours_evenWithThemSwitchedOff() {
    val hours = ScreensaverConfig.Settings(overnightEnabled = false, overnightStartMin = 22 * 60, overnightEndMin = 7 * 60)
    assertTrue(moonShowsNight(hours, 23 * 60))
    assertTrue(moonShowsNight(hours, 3 * 60))
    assertFalse(moonShowsNight(hours, 7 * 60))
    assertFalse(moonShowsNight(hours, 12 * 60))
  }

  private fun pressTheMoon(within: Boolean): Intent {
    val context = compose.activity
    val now = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }
    // An hour either side of now, or the hours well away from it.
    ScreensaverConfig.setOvernightStartMin(context, if (within) now - 60 else now + 60)
    ScreensaverConfig.setOvernightEndMin(context, if (within) now + 60 else now + 120)
    HubCache.weather = rain.copy(fetchedAt = System.currentTimeMillis()) // no network in tests
    compose.setContent { HubHome(mutableStateOf(null), onCall = {}) }
    compose.onNodeWithContentDescription("Night clock").performClick()
    val started = Shadows.shadowOf(compose.activity).nextStartedActivity
    assertEquals(PhotoFramePreviewActivity::class.java.name, started.component?.className)
    return started
  }

  @Test
  fun theMoon_withinTheNightHours_opensTheRedNightClock() {
    assertTrue(pressTheMoon(within = true).getBooleanExtra(PhotoFramePreviewActivity.EXTRA_NIGHT, false))
  }

  @Test
  fun theMoon_outsideTheNightHours_startsTheScreensaver() {
    assertFalse(pressTheMoon(within = false).getBooleanExtra(PhotoFramePreviewActivity.EXTRA_NIGHT, false))
  }

  @Test fun landscape_withTheMoon() = check("landscape-moon", HubState(clock, false, rain, player, devices, "5 on"))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_withTheMoon() = check("portrait-moon", HubState(clock, false, rain, player, devices, "5 on"))

  @Test
  fun aRingingTimer_isStoppedInTheDesign() {
    HubCache.weather = rain.copy(fetchedAt = System.currentTimeMillis())
    compose.setContent { HubHome(mutableStateOf(null), onCall = {}) }
    compose.runOnUiThread { TimerStore.markRinging(compose.activity) }
    compose.onNodeWithText("Time’s up").assertIsDisplayed()
    compose.onNodeWithContentDescription("Stop the timer").performClick()
    compose.onNodeWithText("Time’s up").assertDoesNotExist()
    assertEquals(false, TimerStore.load(compose.activity).ringing)
  }

  private val apps =
      listOf("Aurora Store", "Chromium", "Photo Booth", "Recipes", "Spotify", "A very long name for an app", "Installer")
          .mapIndexed { i, name ->
            val icon = Bitmap.createBitmap(168, 168, Bitmap.Config.ARGB_8888)
            icon.eraseColor(android.graphics.Color.HSVToColor(floatArrayOf(i * 50f, 0.6f, 0.7f)))
            HubApp("app$i", name, icon.asImageBitmap(), removable = i != 1)
          }

  private fun apps(name: String, light: Boolean, view: AppsView = AppsView()) =
      check(name) { AppsScreen(AppsState(light, apps, setOf("app6"), today = "Fri" to "18", weather = rain), AppsActions(), view) }

  @Test fun apps_landscape() = apps("apps-landscape", true)

  @Test fun apps_settings() = apps("apps-settings", true, AppsView(settings = true))

  @Test fun apps_sheet() = apps("apps-sheet", false, AppsView(app = "app4"))

  @Test fun timeUp() = check("apps-time-up") { TimeUp(true) {} }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun apps_portrait() = apps("apps-portrait", false)

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun apps_portraitSettings() = apps("apps-portrait-settings", false, AppsView(settings = true))

  @Test
  fun apps_open_hide_andRemove() {
    val done = mutableListOf<String>()
    compose.setContent {
      AppsScreen(
          AppsState(true, apps, setOf("app6")),
          AppsActions(
              onOpen = { done += "open ${it.name}" },
              onHide = { app, hide -> done += "${if (hide) "hide" else "show"} ${app.name}" },
              onRemove = { done += "remove ${it.name}" },
              onMore = { done += "more" }))
    }
    compose.onNodeWithText("Spotify").performClick()
    compose.onNodeWithText("Get more").performClick()
    compose.onNodeWithText("Installer").assertDoesNotExist()
    compose.onNodeWithText("Show 1 hidden app").assertDoesNotExist() // kept in Settings now
    compose.onNodeWithText("Chromium").performScrollTo().performTouchInput { longClick() }
    compose.onNodeWithText("Remove").assertDoesNotExist() // part of the Portal
    compose.onNodeWithContentDescription("Close").performClick()
    compose.onNodeWithText("Spotify").performTouchInput { longClick() }
    compose.onNodeWithText("Remove").performClick()
    assertEquals(listOf("open Spotify", "more", "remove Spotify"), done)
  }

  @Test
  fun calendarAndWeather_areAppsToo() {
    val done = mutableListOf<String>()
    compose.setContent {
      AppsScreen(
          AppsState(true, apps, setOf("app6")),
          AppsActions(onCalendar = { done += "calendar" }, onWeather = { done += "weather" }))
    }
    compose.onNodeWithText("Calendar").performClick()
    compose.onNodeWithText("Weather").performClick()
    assertEquals(listOf("calendar", "weather"), done)
  }

  @Test
  fun calendarAndWeather_showTodayAndTheSky_likeHome() {
    compose.setContent { AppsScreen(AppsState(true, apps, setOf("app6"), today = "Fri" to "18", weather = rain), AppsActions()) }
    compose.onNodeWithText("18", useUnmergedTree = true).assertIsDisplayed()
    compose.onNodeWithText("Fri", useUnmergedTree = true).assertIsDisplayed()
    compose.onNodeWithText("9°", useUnmergedTree = true).assertIsDisplayed()
  }

  @Test
  fun hiddenApps_areKeptInSettings() {
    val done = mutableListOf<String>()
    val view = AppsView(settings = true)
    compose.setContent {
      AppsScreen(
          AppsState(true, apps, setOf("app6")),
          AppsActions(onHide = { app, hide -> done += "${if (hide) "hide" else "show"} ${app.name}" }),
          view)
    }
    compose.onNodeWithText("Hidden apps").performScrollTo().performClick()
    compose.onNodeWithText("Installer").assertIsDisplayed()
    compose.onNodeWithText("Spotify").assertDoesNotExist()
    compose.onNodeWithText("Show").performClick()
    assertEquals(listOf("show Installer"), done)
  }

  @Test fun apps_hidden() = apps("apps-hidden", true, AppsView(settings = true, hiddenApps = true))

  @Test
  fun buttons_work() {
    val pressed = mutableListOf<String>()
    compose.setContent {
      HubScreen(
          HubState(clock, true, rain, player),
          HubActions(
              onCall = { pressed += "call" },
              onApps = { pressed += "apps" },
              onPlayPause = { pressed += "pause" },
              onPrevious = { pressed += "previous" },
              onNext = { pressed += "next" }))
    }
    compose.onNodeWithText("Call").assertIsDisplayed().performClick()
    compose.onNodeWithText("Apps").performClick()
    compose.onNodeWithContentDescription("Pause").performClick()
    compose.onNodeWithContentDescription("Previous track").performClick()
    compose.onNodeWithContentDescription("Next track").performClick()
    assertEquals(listOf("call", "apps", "pause", "previous", "next"), pressed)
  }

  // --- calls -----------------------------------------------------------------------

  private val people = people(listOf("Ana Smith", "Ben Smith", "Ana Jones", "Cat", "Maximilian Brown", "Dan"))

  @Test
  fun landscape_people() =
      check("landscape-people", HubState(clock, true, rain, player, house, "5 on", people))

  @Test
  fun landscape_twoPeople() =
      check("landscape-two-people", HubState(clock, false, rain, null, house, "11 on", people.take(2)))

  @Test
  fun landscape_nobodyYet() =
      check("landscape-nobody-yet", HubState(clock, true, rain, null, house, "5 on", emptyList()))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_people() =
      check("portrait-people", HubState(clock, false, rain, player, house, "5 on", people))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_nobodyYet() =
      check("portrait-nobody-yet", HubState(clock, true, rain, null, house, "5 on", emptyList()))

  @Test
  fun people_andTheWeather_canBeTapped() {
    val done = mutableListOf<String>()
    compose.setContent {
      HubScreen(
          HubState(clock, true, rain, null, house, "5 on", people),
          HubActions(
              onPerson = { done += it.name },
              onFindPeople = { done += "find" },
              onWeather = { done += "weather" }))
    }
    compose.onNodeWithContentDescription("Call Ana Smith").performClick()
    compose.onNodeWithContentDescription("Call Dan").performScrollTo().performClick()
    compose.onNodeWithContentDescription("Update favourites").performScrollTo().performClick()
    compose.onNodeWithContentDescription("Weather.", substring = true).performClick()
    assertEquals(listOf("Ana Smith", "Dan", "find", "weather"), done)
  }

  @Test
  fun landscape_meeting() =
      check("landscape-meeting", HubState(clock, true, rain, player, house, "5 on", people, "Teams"))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_meeting() =
      check("portrait-meeting", HubState(clock, false, rain, player, house, "5 on", people.take(3), "Meet"))

  // --- the photo frame ---------------------------------------------------------

  private fun photos(name: String, pair: Boolean = false, state: PhotoState.() -> Unit) {
    val m = compose.activity.resources.displayMetrics
    fun hills(w: Int, h: Int) =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
          Canvas(it).apply {
            drawColor(0xFFF2EFE6.toInt())
            val p = android.graphics.Paint().apply { color = 0xFF7FA58C.toInt() }
            drawCircle(w * 0.3f, h * 1.1f, h * 0.6f, p)
            drawCircle(w * 0.8f, h * 1.2f, h * 0.7f, p.apply { color = 0xFF56806A.toInt() })
          }
        }
    val wide = m.widthPixels > m.heightPixels
    val photo =
        when {
          pair && wide -> mounted(listOf(hills(600, 900), hills(600, 800)), m.widthPixels, m.heightPixels, HubLight)
          pair -> mounted(listOf(hills(900, 600), hills(900, 600)), m.widthPixels, m.heightPixels, HubDark)
          else -> hills(m.widthPixels, m.heightPixels)
        }
    val s = PhotoState().apply { title = "Summer 2026"; date = "14 August 2026"; this.pair = pair; mount = pair }.apply(state)
    check(name) {
      androidx.compose.foundation.Image(
          androidx.compose.ui.graphics.painter.BitmapPainter(photo.asImageBitmap()), null, androidx.compose.ui.Modifier)
      PhotoOverlay(s)
    }
  }

  @Test fun landscape_photo() = photos("landscape-photo") { open = true }

  @Test
  fun aLongDescription_wrapsRatherThanBeingCut() {
    val s =
        PhotoState(PhotoActions()).apply {
          open = true
          title = "An empty road with mountains in the background"
          date = "Photo by Christopher Izquierdo on Unsplash"
        }
    compose.setContent { PhotoOverlay(s) }
    val node = compose.onNodeWithText("An empty road with mountains in the background").fetchSemanticsNode()
    val result = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
    node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(result)
    assertFalse("the description was cut", result.single().hasVisualOverflow)
  }

  @Test fun landscape_photoDescribed() =
      photos("landscape-photo-described") {
        open = true
        title = "An empty road with mountains in the background"
        date = "Photo by Christopher Izquierdo on Unsplash"
      }

  @Test fun landscape_photoHidden() = photos("landscape-photo-hidden") { open = true; hidden = 1; paused = true }

  @Test fun landscape_photoPair() = photos("landscape-photo-pair", pair = true) { open = true }

  @Test fun landscape_photoNone() = photos("landscape-photo-none") { open = true; scenery = Scenery.NotChosen }

  @Test fun landscape_photoLost() = photos("landscape-photo-lost") { open = true; scenery = Scenery.Lost }

  @Test
  fun theIntroduction_waitsForThePhotos_ratherThanCoverTheNightClock() {
    val s = PhotoState(PhotoActions()).apply { intro = true; nightOnly = true }
    compose.setContent { PhotoOverlay(s) }
    compose.onNodeWithText("Got it").assertDoesNotExist()
    s.nightOnly = false
    compose.onNodeWithText("Got it").assertExists()
    s.night = true // the room has gone dark
    compose.waitForIdle()
    compose.onNodeWithText("Got it").assertDoesNotExist()
  }

  @Test fun landscape_photoFirst() = photos("landscape-photo-first") { intro = true; light = true }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_photo() = photos("portrait-photo", pair = true) { open = true }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_photoLost() = photos("portrait-photo-lost") { open = true; scenery = Scenery.Lost }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_photoFirst() = photos("portrait-photo-first") { intro = true }

  @Test
  fun callingSomeone_asksVideoOrAudio() {
    val done = mutableListOf<String>()
    compose.setContent {
      HubScreen(
          HubState(clock, true, rain, null, house, "5 on", people, calling = people[0]),
          HubActions(
              onRing = { p, way -> done += "${p.name} $way" },
              onNotRinging = { done += "closed" }))
    }
    compose.onNodeWithText("Video").performClick()
    compose.onNodeWithText("Audio").performClick()
    compose.onNodeWithContentDescription("Close").performClick()
    compose.onRoot().performTouchInput { click(Offset(100f, 100f)) }
    assertEquals(listOf("Ana Smith Video", "Ana Smith Audio", "closed", "closed"), done)
  }

  @Test
  fun landscape_calling() =
      check("landscape-calling", HubState(clock, true, rain, player, house, "5 on", people, calling = people[0]))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_calling() =
      check("portrait-calling", HubState(clock, false, rain, player, house, "5 on", people, calling = people[4]))

  /** Drawn without a window, where it would swell for ever. */
  private fun cover(name: String, light: Boolean, initial: String?) {
    val colours = if (light) HubLight else HubDark
    val line = "Starting a video call"
    val view = CallCover.build(compose.activity, "Calling Maximilian", line, initial, colours) {}
    val screen = compose.activity.resources.displayMetrics
    fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
    view.measure(exactly(screen.widthPixels), exactly(screen.heightPixels))
    view.layout(0, 0, screen.widthPixels, screen.heightPixels)
    val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(picture))
    File("build/hub-screens").apply { mkdirs() }.resolve("$name.png").outputStream().use {
      picture.compress(Bitmap.CompressFormat.PNG, 100, it)
    }
    val parts = (view as android.view.ViewGroup).let { v -> List(v.childCount) { v.getChildAt(it) } }
    assertTrue(parts.all { it.left >= 0 && it.right <= view.width && it.bottom <= view.height })
    assertTrue(parts.last().height >= 72)
  }

  @Test fun landscape_callCover() = cover("landscape-call-cover", true, "M")

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_callCover() = cover("portrait-call-cover", false, "M")

  /** Green is for what is on or playing, so people must not be drawn with it. */
  @Test
  fun people_areNotGreen() {
    compose.setContent { HubScreen(HubState(clock, false, rain, null, emptyList(), null, people), HubActions()) }
    compose.waitForIdle()
    val view = compose.activity.window.decorView.findViewById<View>(android.R.id.content)
    val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(picture))
    val box = compose.onNodeWithContentDescription("Call Ana Smith").fetchSemanticsNode().boundsInRoot
    assertEquals(0xFF272B2E.toInt(), picture.getPixel(box.left.toInt() + 12, box.center.y.toInt()))
  }

  // --- weather ---------------------------------------------------------------------

  private fun forecast(code: Int, day: Boolean, temp: Int = 9) =
      HubWeather(
          temp, temp + 2, temp - 3, code, day, 481, 952, System.currentTimeMillis(),
          WeatherDetail(
              feels = temp - 4,
              humidity = 81,
              wind = 12,
              windFrom = "SW",
              hours =
                  List(24) {
                    WeatherHour(
                        if (it == 0) "Now" else "%02d:00".format((18 + it) % 24),
                        listOf(code, 3, 0)[it / 4 % 3], it in 14..21, temp + listOf(0, -1, -3, -2, 1, 2)[it / 4],
                        listOf(80, 45, 5)[it / 4 % 3])
                  },
              days =
                  listOf("Today", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed").mapIndexed { i, name ->
                    WeatherDay(name, listOf(code, 3, 0, 61, 71, 45, 2)[i], temp + 2 + i % 3, temp - 3 - i % 4, i * 15)
                  }))

  private fun weather(name: String, light: Boolean, w: HubWeather?) =
      check(name) { WeatherScreen(light, w, "Lincoln") {} }

  @Test fun weather_rain() = weather("weather-rain", true, forecast(61, true))

  @Test fun weather_sun() = weather("weather-sun", true, forecast(0, true, 24))

  @Test fun weather_snow() = weather("weather-snow", true, forecast(75, true, -8))

  @Test fun weather_cloud() = weather("weather-cloud", true, forecast(3, true))

  @Test fun weather_fog() = weather("weather-fog", true, forecast(45, true))

  @Test fun weather_night() = weather("weather-night", false, forecast(0, false))

  @Test fun weather_withoutTheRest() = weather("weather-short", true, rain)

  @Test fun weather_none() = weather("weather-none", false, null)

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun weather_portrait() = weather("weather-portrait", true, forecast(80, true, -10))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun weather_portrait_factsAreBelowTheTemperature() {
    compose.setContent { WeatherScreen(true, forecast(80, true, -10), "Lincoln") {} }
    fun box(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue(box("High -8°, low -13°").bottom <= box("Feels like").top + 4)
    assertTrue(box("Lincoln").top >= 116) // clear of Back and Home
  }

  @Test
  fun tappingTheWeather_opensIt_andHomeOrBackLeaves() {
    HubCache.weather = forecast(61, true)
    compose.setContent { HubHome(mutableStateOf(null), onCall = {}) }
    fun open() = compose.onNodeWithContentDescription("Weather.", substring = true).performClick()
    open()
    compose.onNodeWithText("Humidity").assertIsDisplayed()
    compose.onNodeWithText("Apps").assertDoesNotExist()
    compose.onNodeWithContentDescription("Home").performClick()
    compose.onNodeWithText("Humidity").assertDoesNotExist()
    open()
    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    compose.onNodeWithText("Humidity").assertDoesNotExist()
    compose.onNodeWithText("Apps").assertIsDisplayed()
  }

  // --- more devices than fit, and the House screen ---------------------------------

  /** A whole house, with names as long as real ones. */
  private val house =
      listOf(
              Triple("Moon lamp", "Guest room", DeviceState.OFF),
              Triple("Towel rail", "Back bedroom", DeviceState.OFF),
              Triple("Bookcase", "Lounge", DeviceState.ON),
              Triple("Radio", "Lounge", DeviceState.OFFLINE),
              Triple("Bedside clock", "Back bedroom", DeviceState.OFF),
              Triple("Sewing lights", "Sewing room", DeviceState.ON),
              Triple("Outside lights", "Front bedroom", DeviceState.ON),
              Triple("Desk lamps", "Study", DeviceState.UNKNOWN),
              Triple("Freezer", "Sewing room", DeviceState.ON),
              Triple("Corner lamp", "Lounge", DeviceState.ON),
              Triple("Fairy tree", "Lounge", DeviceState.OFFLINE))
          .mapIndexed { i, (name, room, state) ->
            val bulb = name == "Corner lamp"
            HubDevice(
                "$i", name, if (bulb) HubIcon.Lamp else HubIcon.Plug, state, if (bulb) 17 else null,
                fullName = if (name == "Fairy tree") "Fairy tree & Shelf lamp" else name,
                room = room, canDim = bulb, canColour = bulb,
                colour = if (bulb) HubColour.Warm else null, staysOn = name == "Freezer")
          }

  private fun house(
      name: String,
      view: HouseView = HouseView(),
      state: HouseState = HouseState(true, house, sync = SyncState.Ready),
  ) = check(name) { HouseScreen(state, HouseActions(), view) }

  @Test
  fun landscape_moreDevicesThanFit() =
      check("landscape-scrolls", HubState(clock, false, rain, null, house, "5 on"))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun portrait_moreDevicesThanFit() =
      check("portrait-scrolls", HubState(clock, true, rain, player, house, "5 on"))

  @Test
  fun theLastDevice_canBeScrolledToAndPressed_andHoldingAsksForMore() {
    val done = mutableListOf<String>()
    compose.setContent {
      HubScreen(
          HubState(clock, true, rain, null, house, "5 on"),
          HubActions(
              onDevice = { done += it.name },
              onDeviceHeld = { done += "held ${it.name}" },
              onHouse = { done += "house" }))
    }
    compose.onNodeWithText("Fairy tree").performScrollTo().performClick()
    compose.onNodeWithText("Corner lamp").performTouchInput { longClick() }
    compose.onNodeWithText("5 on").performClick()
    assertEquals(listOf("Fairy tree", "held Corner lamp", "house"), done)
  }

  @Test fun house_landscape() = house("house-landscape")

  /** Side by side, two rooms' names must not read as one. */
  private fun roomsStandApart(name: String) {
    house(name)
    val rows =
        house.map { it.room }.distinct()
            // The last is the heading: the tabs along the top say the same names.
            .map { compose.onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().last() }
            // Not boundsInRoot, which is cut off at the edge of the screen.
            .groupBy { it.positionInRoot.y }.values.map { row -> row.sortedBy { it.positionInRoot.x } }
    val gaps =
        rows.flatMap { row -> row.zipWithNext { a, b -> b.positionInRoot.x - a.positionInRoot.x - a.size.width } }
    assertTrue("no rooms side by side", gaps.isNotEmpty())
    assertTrue("rooms are only ${gaps.min()}px apart", gaps.min() >= 64)
  }

  @Test fun house_roomsStandApart() = roomsStandApart("house-rooms-apart")

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun house_roomsStandApart_portrait() = roomsStandApart("house-rooms-apart-portrait")

  /** The House screen has room for what the phone app calls things. */
  @Test
  fun house_showsFullNames() {
    house("house-full-names")
    showsWhole("Fairy tree & Shelf lamp")
  }

  @Test fun house_dark() = house("house-dark", state = HouseState(false, house, sync = SyncState.Done(2)))

  @Test fun house_oneRoom() = house("house-one-room", HouseView("Lounge"))

  @Test fun house_detail() = house("house-detail", HouseView(device = "9"))

  @Test
  fun house_detailDark() =
      house("house-detail-dark", HouseView(device = "9"), HouseState(false, house))

  @Test fun house_detailOffline() = house("house-detail-offline", HouseView(device = "10"))

  @Test fun house_allOff() = house("house-all-off", HouseView(confirming = true))

  @Test
  fun house_firstTime() = house("house-first-time", state = HouseState(true, house, firstTime = true))

  @Test fun house_loading() = house("house-loading", state = HouseState(true, null))

  @Test fun house_empty() = house("house-empty", state = HouseState(true, emptyList()))

  @Test
  fun house_noNetwork() = house("house-no-network", state = HouseState(false, house, network = false))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun house_portrait() =
      house("house-portrait", state = HouseState(true, house, sync = SyncState.Failed))

  @Test
  @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
  fun house_portraitDetail() =
      house("house-portrait-detail", HouseView(device = "9"), HouseState(false, house))

  @Test
  fun house_controlsWork() {
    val done = mutableListOf<String>()
    val view = HouseView()
    compose.setContent {
      HouseScreen(
          HouseState(true, house, sync = SyncState.Ready),
          HouseActions(
              onBack = { done += "back" },
              onDevice = { done += it.name },
              onLevel = { _, level -> done += "$level" },
              onColour = { _, colour -> done += colour.label },
              onHome = { _, yes -> done += "home $yes" },
              onStaysOn = { _, yes -> done += "stays $yes" },
              onAllOff = { off -> done += "off ${off.joinToString { it.name }}" },
              onSync = { done += "sync" }),
          view)
    }
    fun took(): List<String> = done.toList().also { done.clear() }
    compose.onNodeWithText("Bookcase").performClick()
    compose.onNodeWithText("Sync with Tuya").performScrollTo().performClick()
    compose.onNodeWithContentDescription("Turn everything off").performClick()
    compose.onNodeWithText("4 devices will turn off. Freezer stays on.").assertIsDisplayed()
    compose.onNodeWithText("Not now").performClick()
    assertEquals(listOf("Bookcase", "sync"), took())
    compose.onNodeWithContentDescription("Turn everything off").performClick()
    compose.onNode(hasText("All off") and !hasContentDescription("Turn", substring = true)).performClick()
    assertEquals(listOf("off Bookcase, Sewing lights, Outside lights, Corner lamp"), took())

    compose.onNodeWithContentDescription("Turn off everything in Lounge").performScrollTo().performClick()
    assertEquals(listOf("off Bookcase, Corner lamp"), took())
    compose.onNode(hasText("Study") and isSelectable()).performClick()
    compose.onNodeWithText("Bookcase").assertDoesNotExist()
    compose.onNode(hasText("All") and isSelectable()).performClick()

    compose.onNodeWithText("Corner lamp").performScrollTo().performTouchInput { longClick() }
    compose.onNodeWithText("Blue").performClick()
    compose.onNodeWithText("Show on Home").performClick()
    compose.onNodeWithText("Turn off with All off").performClick()
    assertEquals(listOf("Blue", "home false", "stays true"), took())
    compose.onNodeWithContentDescription("Brightness").performTouchInput { swipeRight(width * 0.3f, width * 1f) }
    val levels = took().map { it.toInt() }
    assertEquals(100, levels.last())
    assertTrue("$levels", levels.size > 3 && levels == levels.sorted())
    compose.onNodeWithText("Brightness").performTouchInput { click() } // the sheet itself does not close it
    assertEquals("9", view.device)
    compose.onRoot().performTouchInput { click(Offset(100f, 400f)) } // but the space beside it does
    assertEquals(null, view.device)
    assertEquals(emptyList<String>(), took())
    compose.onNodeWithContentDescription("Back").performClick()
    assertEquals(listOf("back"), took())
  }
}
