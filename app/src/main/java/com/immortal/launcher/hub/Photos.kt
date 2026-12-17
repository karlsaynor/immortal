/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import java.io.File
import java.util.UUID

/** One of them, for putting back. [picture] is missing for those hidden before pictures were kept. */
data class HiddenPhoto(val look: String, val picture: Bitmap?)

/**
 * The photos not to be shown again. A photo is known by its looks rather than its address, as a shared
 * album's addresses change every few hours.
 */
class HiddenPhotos(context: Context) {
  private val folder = File(context.filesDir, "hidden_photos")
  private val saved = context.getSharedPreferences("hub_photos", Context.MODE_PRIVATE)

  @Volatile private var looks: Set<String> = saved.getStringSet(KEY, null)?.toSet().orEmpty()

  fun has(photo: Bitmap): Boolean = looks.isNotEmpty() && look(photo).let { l -> looks.any { near(it, l) } }

  fun add(photos: List<Bitmap>) {
    photos.forEach { keepPicture(look(it), it) }
    keep(looks + photos.map(::look))
  }

  fun remove(photos: List<Bitmap>) {
    val back = photos.map(::look)
    keep(looks.filterNot { l -> back.any { near(it, l) } }.toSet())
  }

  val count
    get() = looks.size

  /** Every hidden photo, with a small picture of it where there is one. Reads files. */
  fun all(): List<HiddenPhoto> {
    val wanted = looks.associateWith(::pictureOf)
    folder.listFiles()?.filter { it !in wanted.values }?.forEach { it.delete() }
    return wanted.map { (look, file) ->
      HiddenPhoto(look, runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull())
    }
  }

  fun set(photo: HiddenPhoto, hidden: Boolean) =
      keep(if (hidden) looks + photo.look else looks - photo.look)

  private fun pictureOf(look: String) =
      File(folder, "${UUID.nameUUIDFromBytes(look.toByteArray())}.jpg")

  private fun keepPicture(look: String, photo: Bitmap) {
    runCatching {
      folder.mkdirs()
      val scale = minOf(1f, 400f / maxOf(photo.width, photo.height))
      val small =
          Bitmap.createScaledBitmap(
              photo,
              (photo.width * scale).toInt().coerceAtLeast(1),
              (photo.height * scale).toInt().coerceAtLeast(1),
              true)
      pictureOf(look).outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }
  }

  private fun keep(now: Set<String>) {
    looks = now
    saved.edit().putStringSet(KEY, now).apply()
  }

  companion object {
    private const val KEY = "hidden"
    private const val SIDE = 16
    /** Of 256 comparisons, how many may differ for the same photo at another size. */
    private const val NEAR = 8

    fun alike(a: Bitmap, b: Bitmap) = near(look(a), look(b))

    /** For each spot on a small grid, whether it is darker than its neighbours to the right and below. */
    private fun look(photo: Bitmap): String {
      var small = photo
      // By halves, so that every part of the photo counts.
      while (small.width > 4 * SIDE && small.height > 4 * SIDE) {
        small = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
      }
      small = Bitmap.createScaledBitmap(small, SIDE + 1, SIDE + 1, true)
      val grey =
          IntArray((SIDE + 1) * (SIDE + 1)) {
            val p = small.getPixel(it % (SIDE + 1), it / (SIDE + 1))
            3 * (p shr 16 and 255) + 6 * (p shr 8 and 255) + (p and 255)
          }
      return buildString {
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
          val at = y * (SIDE + 1) + x
          val right = grey[at + 1] - grey[at] > STEP
          val below = grey[at + SIDE + 1] - grey[at] > STEP
          append('a' + (if (right) 1 else 0) + (if (below) 2 else 0))
        }
      }
    }

    /** Below this two spots count as equal, so that flat sky does not flicker between the two. */
    private const val STEP = 12

    private fun near(a: String, b: String) = a.length == b.length && a.indices.count { a[it] != b[it] } <= NEAR
  }
}

/** Whether [photo] lies the other way from the screen, and so leaves room for another beside it. */
fun wantsCompany(photo: Bitmap, width: Int, height: Int): Boolean =
    if (width > height) photo.height > photo.width * 1.1f else photo.width > photo.height * 1.1f

/** One whole photo, or two together, on a plain mount with a fine line round each. */
fun mounted(photos: List<Bitmap>, width: Int, height: Int, c: HubColours): Bitmap {
  val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(out)
  canvas.drawColor(c.surface.toArgb())
  val scale = designScale(width.toFloat(), height.toFloat())
  val margin = 48 * scale
  val wide = width > height
  val n = photos.size
  val spanW = if (wide) (width - margin * (n + 1)) / n else width - 2 * margin
  val spanH = if (wide) height - 2 * margin else (height - margin * (n + 1)) / n
  val sizes = photos.map { p -> minOf(spanW / p.width, spanH / p.height).let { p.width * it to p.height * it } }
  val line =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * scale
        color = c.line.toArgb()
      }
  val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
  // Together in the middle, the gap between them the same as the margin.
  val run = sizes.sumOf { (if (wide) it.first else it.second).toDouble() }.toFloat() + margin * (n - 1)
  var at = ((if (wide) width else height) - run) / 2
  photos.zip(sizes).forEach { (photo, size) ->
    val (w, h) = size
    val x = if (wide) at else (width - w) / 2
    val y = if (wide) (height - h) / 2 else at
    val place = RectF(x, y, x + w, y + h)
    canvas.drawBitmap(photo, null, place, smooth)
    canvas.drawRect(RectF(place).apply { inset(-9 * scale, -9 * scale) }, line)
    at += (if (wide) w else h) + margin
  }
  return out
}
