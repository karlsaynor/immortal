/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.app.Application
import com.immortal.launcher.ScreensaverConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WinterPhotosTest {
  @Test
  fun winter_isAFeedOfItsOwn() {
    assertTrue(ScreensaverConfig.FEED_WINTER in ScreensaverConfig.FEEDS)
    assertEquals("Winter and Christmas", ScreensaverConfig.feedLabel(ScreensaverConfig.FEED_WINTER))
  }

  @Test
  fun itAsksWikimediaCommons_forReviewedSnowAndChristmasPictures_sizedForTheScreen() {
    assertTrue("Quality_images_of_snow" in WinterPhotos.CATEGORIES)
    assertTrue("Quality_images_of_Christmas" in WinterPhotos.CATEGORIES)
    val q = WinterPhotos.query("Featured_pictures_of_snow", 1280)
    assertTrue(q.startsWith("https://commons.wikimedia.org/w/api.php?"))
    assertTrue("gcmtitle=Category:Featured_pictures_of_snow" in q)
    assertTrue("iiurlwidth=1280" in q)
  }

  @Test
  fun itReadsThePictureAddresses_preferringTheScreenSizedOnes_andLeavingOutVideo() {
    val json =
        """
        {"query":{"pages":{
          "1":{"title":"File:Snowy pines.jpg","imageinfo":[{"url":"https://u/full.jpg","thumburl":"https://u/1280.jpg","mime":"image/jpeg"}]},
          "2":{"title":"File:Market.jpg","imageinfo":[{"url":"https://u/market.jpg","mime":"image/jpeg"}]},
          "3":{"title":"File:Sledging.webm","imageinfo":[{"url":"https://u/s.webm","thumburl":"https://u/s.jpg","mime":"video/webm"}]},
          "4":{"title":"File:Nothing.jpg"}
        }}}
        """
    assertEquals(setOf("https://u/1280.jpg", "https://u/market.jpg"), WinterPhotos.urls(json).toSet())
    assertTrue(WinterPhotos.urls("not json").isEmpty())
  }

  private val scenery = ScreensaverConfig.Settings()

  @Test
  fun winter_isOfferedBesideTheScenery_andChosenWhenItIsTheFeed() {
    val plain = albumsOf(scenery.copy(feed = ScreensaverConfig.FEED_PICSUM))
    assertEquals(listOf("Scenery", "Winter"), plain.map { it.title })
    assertTrue(plain[0].chosen)
    assertFalse(plain[1].chosen)
    val winter = albumsOf(scenery.copy(feed = ScreensaverConfig.FEED_WINTER))
    assertFalse(winter[0].chosen)
    assertTrue(winter[1].chosen)
  }
}
