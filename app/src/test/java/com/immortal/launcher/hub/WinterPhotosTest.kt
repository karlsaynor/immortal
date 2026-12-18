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
          "2":{"title":"File:Christmas market.jpg","imageinfo":[{"url":"https://u/market.jpg","mime":"image/jpeg"}]},
          "3":{"title":"File:Sledging.webm","imageinfo":[{"url":"https://u/s.webm","thumburl":"https://u/s.jpg","mime":"video/webm"}]},
          "4":{"title":"File:Nothing.jpg"},
          "5":{"title":"File:Police in the square in snow.jpg","imageinfo":[{"url":"https://u/police.jpg","mime":"image/jpeg"}]}
        }}}
        """
    assertEquals(setOf("https://u/1280.jpg", "https://u/market.jpg"), WinterPhotos.urls(json).toSet())
    assertTrue(WinterPhotos.urls("not json").isEmpty())
  }

  /** Scenery and Christmas, not whatever else happened to be photographed in the snow. */
  @Test
  fun onlyWinterSceneryAndChristmas_areShown() {
    listOf(
            "File:Snow-covered spruce forest at dawn.jpg",
            "File:Matterhorn from Riffelsee in winter.jpg",
            "File:Hoarfrost on a beech branch.jpg",
            "File:Christmas market in Strasbourg.jpg",
            "File:Christmas tree and lights at Rockefeller Center.jpg")
        .forEach { assertTrue(it, WinterPhotos.suitable(it)) }
    listOf(
            "File:Police officers on duty in the old town square in winter.jpg",
            "File:2018-01-01 (173) ÖAMTC Christophorus 14 Airbus H135 in alpine operation in snow.jpg",
            "File:Train station and village Boding in snow.jpg",
            "File:January Uprising Square and Sosnowiec Główny Train Station at night with winter illumination.jpg",
            "File:Playground with zip-line in the snow.jpg",
            "File:Car tire tracks in snow under sodium light.jpg",
            "File:IMG 4471.jpg")
        .forEach { assertFalse(it, WinterPhotos.suitable(it)) }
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
