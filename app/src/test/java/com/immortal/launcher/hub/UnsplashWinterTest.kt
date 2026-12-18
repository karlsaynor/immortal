/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UnsplashWinterTest {
  @Test
  fun eachSearch_asksForThirtyWideReviewedPictures_withoutTheKeyInTheAddress() {
    val q = UnsplashWinter.search("christmas market", 1600)
    assertTrue(q.startsWith("https://api.unsplash.com/search/photos?"))
    assertTrue("query=christmas%20market" in q)
    assertTrue("per_page=30" in q)
    assertTrue("orientation=landscape" in q)
    assertTrue("content_filter=high" in q)
    assertFalse("client_id" in q)
  }

  @Test
  fun afewSearches_coverSnowFrostAndChristmas() {
    assertTrue(UnsplashWinter.SEARCHES.size in 5..10)
    assertTrue(UnsplashWinter.SEARCHES.any { "christmas" in it })
    assertTrue(UnsplashWinter.SEARCHES.any { "snow" in it })
  }

  @Test
  fun itReadsEachPicture_sizedForTheScreen_withWhoTookIt() {
    val json =
        """
        {"total":2,"results":[
          {"urls":{"raw":"https://images.unsplash.com/photo-1?ixid=abc","regular":"https://r/1"},"user":{"name":"Nils Rasmusson"}},
          {"urls":{"regular":"https://r/2"},"user":{"name":"Ana"}},
          {"user":{"name":"No picture"}}
        ]}
        """
    val photos = UnsplashWinter.photos(json, 1600)
    assertEquals(
        listOf(
            UnsplashWinter.Photo("https://images.unsplash.com/photo-1?ixid=abc&w=1600&fit=max&q=80", "Nils Rasmusson"),
            UnsplashWinter.Photo("https://r/2", "Ana")),
        photos)
    assertEquals("Photo by Nils Rasmusson on Unsplash", photos[0].credit())
    assertTrue(UnsplashWinter.photos("not json", 1600).isEmpty())
  }

  @Test
  fun eachPicture_saysWhatItShows_whenUnsplashKnows() {
    val json =
        """
        {"results":[
          {"urls":{"regular":"https://r/1"},"user":{"name":"A"},"description":"Christmas market in Vienna","alt_description":"people walking"},
          {"urls":{"regular":"https://r/2"},"user":{"name":"B"},"description":null,"alt_description":"snow covered pine trees during daytime."},
          {"urls":{"regular":"https://r/3"},"user":{"name":"C"},"description":"${"Very long story ".repeat(10)}","alt_description":"a frosty field"},
          {"urls":{"regular":"https://r/4"},"user":{"name":"D"},"description":"  ","alt_description":null}
        ]}
        """
    assertEquals(
        listOf("Christmas market in Vienna", "Snow covered pine trees during daytime", "A frosty field", null),
        UnsplashWinter.photos(json, 1600).map { it.about })
  }

  @Test
  fun aListKeptBeforeDescriptions_isAskedForAgain() {
    val old = """{"at":1000,"photos":[{"url":"https://r/1","by":"Ana"}]}"""
    assertEquals(0L, UnsplashWinter.kept(old).second)
    val photos = listOf(UnsplashWinter.Photo("https://r/1", "Ana", "Snowy hills"), UnsplashWinter.Photo("https://r/2", "Bo"))
    assertEquals(photos to 5L, UnsplashWinter.kept(UnsplashWinter.keep(photos, 5L)))
  }

  @Test
  fun theList_isKept_andAskedForAgainOnlyAfterADay() {
    val photos = listOf(UnsplashWinter.Photo("https://r/1", "Ana"), UnsplashWinter.Photo("https://r/2", "Bo"))
    val kept = UnsplashWinter.keep(photos, fetchedAt = 1_000L)
    assertEquals(photos to 1_000L, UnsplashWinter.kept(kept))
    assertFalse(UnsplashWinter.stale(1_000L, 1_000L + 23 * 3_600_000L))
    assertTrue(UnsplashWinter.stale(1_000L, 1_000L + 25 * 3_600_000L))
    assertEquals(emptyList<UnsplashWinter.Photo>() to 0L, UnsplashWinter.kept("rubbish"))
  }
}
