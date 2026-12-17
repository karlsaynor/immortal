/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.immortal.launcher.hub.HubCache
import com.immortal.launcher.hub.HubSkin
import com.immortal.launcher.hub.HubWeather
import com.immortal.launcher.settings.SettingsDomains
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1280dp-h800dp-land-mdpi")
class SkinTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  private val context
    get() = compose.activity

  @Test
  fun aSkinNoLongerThere_fallsBackToTheDefault() {
    assertEquals(Skins.default, Skins.current(context))
    ImmortalSettings.setSkin(context, "classic")
    assertEquals(ClassicSkin, Skins.current(context))
    ImmortalSettings.setSkin(context, "gone")
    assertEquals(Skins.default, Skins.current(context))
    assertEquals(Skins.all.size, Skins.all.map { it.id }.toSet().size)
  }

  @Test
  fun classic_isImmortalsOwnLauncher_andNothingElse() {
    compose.setContent { ClassicSkin.home(context) {}.Content { Text("the grid") } }
    compose.onNodeWithText("the grid").assertIsDisplayed()
    compose.onNodeWithText("Apps").assertDoesNotExist()
  }

  @Test
  fun hub_standsInForTheGrid() {
    HubCache.weather = HubWeather(9, 11, 6, 61, true, 481, 952, System.currentTimeMillis())
    compose.setContent { HubSkin.home(context) {}.Content { Text("the grid") } }
    compose.onNodeWithText("Apps").assertIsDisplayed()
    compose.onNodeWithText("the grid").assertDoesNotExist()
  }

  @Test
  fun thePhotoFrame_hasControlsInTheHub_andLeavesOnATapInClassic() {
    fun controls(skin: Skin): Any? {
      ImmortalSettings.setSkin(context, skin.id)
      val frame = PhotoFrameController(context)
      frame.start()
      return frame.controls.also { frame.stop() }
    }
    assertNotNull(controls(HubSkin))
    assertNull(controls(ClassicSkin))
  }

  @Test
  fun settingsOnlyTheGridUses_showOnlyWithTheGrid() {
    val gridOnly = setOf("tileSize", "weatherWidget", "showMiniPlayer", "constrainPageWidth")
    fun shown(): Set<String> {
      val now = ImmortalSettings.load(context)
      return SettingsDomains.immortal.specs.filter { it.visibleWhen(context, now) }.map { it.key }.toSet()
    }
    assertEquals(emptySet<String>(), shown() intersect gridOnly)
    ImmortalSettings.setSkin(context, "classic")
    assertEquals(gridOnly, shown() intersect gridOnly)
  }
}
