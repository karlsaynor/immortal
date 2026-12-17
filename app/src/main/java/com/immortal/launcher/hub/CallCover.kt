/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.immortal.launcher.R
import com.immortal.launcher.RemoteInput

/**
 * Hides Meta's screens while a call is being set up on them. A TYPE_ACCESSIBILITY_OVERLAY, like the
 * floating control, so it needs no other permission and the screens beneath can still be read and
 * pressed. It never outstays [LONGEST_MS], whatever happens underneath. Main thread only.
 */
internal object CallCover {
  private const val LONGEST_MS = 20_000L
  private const val FADE_MS = 240L
  private const val CANCEL = "cancel"
  private val main = Handler(Looper.getMainLooper())
  private val leave = Runnable { go() }
  private var view: View? = null
  private var manager: WindowManager? = null

  fun show(
      title: String,
      line: String,
      initial: String?,
      light: Boolean,
      atOnce: Boolean = false,
      onCancel: (() -> Unit)? = null,
  ) {
    val service = RemoteInput.host() ?: return
    if (atOnce && view?.tag == title && view?.alpha == 1f) return
    remove()
    val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val cover = build(service, title, line, initial, if (light) HubLight else HubDark, onCancel = onCancel)
    val params =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
    runCatching { wm.addView(cover, params) }
        .onSuccess {
          view = cover
          manager = wm
          if (!atOnce) {
            cover.alpha = 0f
            cover.animate().alpha(1f).setDuration(FADE_MS / 2).start()
          }
          main.postDelayed(leave, LONGEST_MS)
        }
        .onFailure { Log.w("ImmortalHub", "no call cover", it) }
  }

  fun hide(after: Long = 0) {
    main.removeCallbacks(leave)
    if (after > 0) main.postDelayed(leave, after) else go()
  }

  fun noCancel() {
    view?.findViewWithTag<View>(CANCEL)?.let {
      it.isEnabled = false
      it.animate().alpha(0f).setDuration(FADE_MS).start()
    }
  }

  private fun go() {
    val v = view ?: return
    v.animate().alpha(0f).setDuration(FADE_MS).withEndAction { if (view === v) remove() }.start()
  }

  /** At once, for when the service behind it is going away. */
  fun remove() {
    main.removeCallbacks(leave)
    view?.let { v -> runCatching { manager?.removeViewImmediate(v) } }
    view = null
    manager = null
  }

  internal fun build(
      context: Context,
      title: String,
      line: String,
      initial: String?,
      c: HubColours,
      button: String = "Cancel",
      onCancel: (() -> Unit)?,
  ): View {
    val screen = context.resources.displayMetrics
    val scale = designScale(screen.widthPixels.toFloat(), screen.heightPixels.toFloat())
    fun px(design: Int) = (design * scale).toInt()
    fun round(fill: Color, edge: Color? = null) =
        GradientDrawable().apply {
          cornerRadius = px(84).toFloat()
          setColor(fill.toArgb())
          edge?.let { setStroke(px(2), it.toArgb()) }
        }
    fun words(text: String, size: Int, weight: Int, colour: Color) =
        TextView(context).apply {
          this.text = text
          setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale)
          setTextColor(colour.toArgb())
          gravity = Gravity.CENTER
          typeface = runCatching { ResourcesCompat.getFont(context, R.font.figtree) }.getOrNull()
          if (Build.VERSION.SDK_INT >= 26) fontVariationSettings = "'wght' $weight"
        }
    return LinearLayout(context).apply {
      tag = title
      orientation = LinearLayout.VERTICAL
      gravity = Gravity.CENTER
      setBackgroundColor(c.surface.toArgb())
      isClickable = true // nothing beneath is for touching yet
      fun add(v: View, width: Int, height: Int, above: Int) =
          addView(v, LinearLayout.LayoutParams(width, height).apply { topMargin = px(above) })
      val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
      if (initial != null) {
        val face = words(initial, 72, 500, c.ink).apply { background = round(c.face) }
        add(face, px(168), px(168), 0)
        face.breathe()
      }
      add(words(title, 48, 400, c.ink), wrap, wrap, 36)
      if (line.isNotEmpty()) add(words(line, 26, 400, c.inkMuted), wrap, wrap, 12)
      if (onCancel == null) return@apply
      val cancel =
          words(button, 26, 500, c.ink).apply {
            setPadding(px(48), 0, px(48), 0)
            background =
                RippleDrawable(
                    ColorStateList.valueOf(c.control.toArgb()),
                    round(Color.Transparent, c.outline),
                    round(Color.White))
            isFocusable = true
            tag = CANCEL
            setOnClickListener {
              isEnabled = false
              onCancel()
            }
          }
      add(cancel, wrap, px(84), 56)
    }
  }

  /** A slow swell, to show that something is happening. */
  private fun View.breathe() {
    val grow = object : Runnable {
      var out = false

      override fun run() {
        if (!isAttachedToWindow) return
        out = !out
        val to = if (out) 1.06f else 1f
        animate().scaleX(to).scaleY(to).setDuration(900).withEndAction(this).start()
      }
    }
    post(grow)
  }
}
