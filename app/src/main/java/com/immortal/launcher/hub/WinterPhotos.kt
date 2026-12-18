/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import org.json.JSONObject

/**
 * Snow, frost and Christmas for the photo frame, from Wikimedia Commons. These are its own reviewed
 * collections (quality and featured pictures), free to show and needing no key or sign-in.
 */
object WinterPhotos {
  val CATEGORIES =
      listOf(
          "Quality_images_of_snow",
          "Featured_pictures_of_snow",
          "Quality_images_of_Christmas",
          "Featured_pictures_of_Christmas",
          "Christmas_markets",
          "Winter_landscapes")

  private val WANTED =
      Regex(
          "snow|winter|frost|hoar|ice|icicle|frozen|glacier|mountain|alp|peak|summit|ridge|forest|wood|spruce|" +
              "pine|fir|tree|lake|river|valley|landscape|sunrise|sunset|dawn|dusk|fog|mist|christmas|xmas|advent|" +
              "nativity|bauble|decoration|illumination|lights|market|candle|holly|mistletoe|reindeer|sleigh",
          RegexOption.IGNORE_CASE)

  private val UNWANTED =
      Regex(
          "polic|militia|soldier|army|protest|parade|helicopter|airbus|aircraft|plane|train|station|railway|tram|" +
              "bus|\\bcar\\b|truck|tractor|road|street|square|playground|car park|parking|tire|tyre|sodium|" +
              "people|crowd|portrait|interior|uprising|memorial|monument|grave|cemetery|sign",
          RegexOption.IGNORE_CASE)

  /** Winter scenery or Christmas, by what its title says it is. */
  fun suitable(title: String): Boolean = WANTED.containsMatchIn(title) && !UNWANTED.containsMatchIn(title)

  /** Up to 200 pictures from [category], each sized to [width] across. */
  fun query(category: String, width: Int): String =
      "https://commons.wikimedia.org/w/api.php?action=query&format=json" +
          "&generator=categorymembers&gcmtype=file&gcmlimit=200" +
          "&gcmtitle=Category:$category" +
          "&prop=imageinfo&iiprop=url|mime&iiurlwidth=$width"

  /** The pictures' addresses, screen-sized where there is one; never a video or a document. */
  fun urls(json: String): List<String> {
    val pages = runCatching { JSONObject(json).optJSONObject("query")?.optJSONObject("pages") }.getOrNull()
        ?: return emptyList()
    val out = ArrayList<String>()
    for (key in pages.keys()) {
      val page = pages.getJSONObject(key)
      if (!suitable(page.optString("title"))) continue
      val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
      if (!info.optString("mime", "image/jpeg").startsWith("image/")) continue
      val url = info.optString("thumburl").ifBlank { info.optString("url") }
      if (url.isNotBlank()) out.add(url)
    }
    return out
  }
}
