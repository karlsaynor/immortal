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
          "Christmas_markets")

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
      val info = pages.getJSONObject(key).optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
      if (!info.optString("mime", "image/jpeg").startsWith("image/")) continue
      val url = info.optString("thumburl").ifBlank { info.optString("url") }
      if (url.isNotBlank()) out.add(url)
    }
    return out
  }
}
