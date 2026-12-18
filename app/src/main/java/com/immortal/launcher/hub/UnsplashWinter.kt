/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Winter and Christmas from Unsplash, when a key for it has been put on the Portal. Its free keys
 * allow 50 requests an hour, so a handful of searches, thirty pictures each, are kept for a day and
 * the pictures themselves come straight from Unsplash's image servers, which do not count.
 */
object UnsplashWinter {
  val SEARCHES =
      listOf(
          "snowy landscape",
          "snowy mountains",
          "winter forest snow",
          "frosty morning",
          "snowy village",
          "christmas lights",
          "christmas market",
          "christmas tree lights")

  private const val DAY = 24 * 3_600_000L

  /** [about] is what the picture shows, when Unsplash knows. */
  data class Photo(val url: String, val by: String, val about: String? = null) {
    /** Unsplash asks that the photographer is named wherever a picture is shown. */
    fun credit() = "Photo by $by on Unsplash"
  }

  /** The key goes in a header, never in the address. */
  fun search(words: String, width: Int): String =
      "https://api.unsplash.com/search/photos?query=" +
          URLEncoder.encode(words, "UTF-8").replace("+", "%20") +
          "&per_page=30&orientation=landscape&content_filter=high&order_by=relevant"

  fun photos(json: String, width: Int): List<Photo> {
    val results = runCatching { JSONObject(json).getJSONArray("results") }.getOrNull() ?: return emptyList()
    return (0 until results.length()).mapNotNull { i ->
      val p = results.optJSONObject(i) ?: return@mapNotNull null
      val urls = p.optJSONObject("urls") ?: return@mapNotNull null
      val raw = urls.optString("raw")
      val url = if (raw.isNotBlank()) "$raw&w=$width&fit=max&q=80" else urls.optString("regular")
      if (url.isBlank()) null
      else Photo(url, p.optJSONObject("user")?.optString("name").orEmpty().ifBlank { "Unsplash" }, about(p))
    }
  }

  /** The photographer's own words when short enough for one line, else Unsplash's plain description. */
  private fun about(p: JSONObject): String? {
    fun text(key: String) =
        p.optString(key).takeUnless { p.isNull(key) }?.replace(Regex("\\s+"), " ")?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() }
    val own = text("description")?.takeIf { it.length <= 60 }
    return (own ?: text("alt_description"))?.replaceFirstChar { it.uppercaseChar() }
  }

  fun keep(photos: List<Photo>, fetchedAt: Long): String =
      JSONObject()
          .put("at", fetchedAt)
          .put("photos", JSONArray(photos.map { JSONObject().put("url", it.url).put("by", it.by).put("about", it.about ?: "") }))
          .toString()

  fun kept(text: String): Pair<List<Photo>, Long> =
      runCatching {
            val o = JSONObject(text)
            val a = o.getJSONArray("photos")
            val photos = (0 until a.length()).map { a.getJSONObject(it) }
            // Kept before descriptions were: ask again, so they arrive.
            photos.map { p -> Photo(p.getString("url"), p.getString("by"), p.optString("about").ifBlank { null }) } to
                (if (photos.any { !it.has("about") }) 0L else o.getLong("at"))
          }
          .getOrDefault(emptyList<Photo>() to 0L)

  fun stale(fetchedAt: Long, now: Long) = now - fetchedAt > DAY
}
