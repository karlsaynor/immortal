/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.hypot

/**
 * A floating Back and Home control over every app, for Portals (the Mini in particular) whose
 * firmware gives no way out of a third-party app.
 *
 * Drag it and it snaps to the nearest edge, remembering the place separately for each app. It fades
 * to half strength after [IDLE_MS] without a touch, but the first tap always works. Holding Home
 * adds a recent-apps button until it fades.
 *
 * Hosted by [BarWatchService] as a TYPE_ACCESSIBILITY_OVERLAY, like [QuickBar], so it needs no
 * permission beyond what provisioning already grants. Every member runs on the main thread.
 */
object NavControl {
  private const val TAG = "ImmortalNav"
  private const val IDLE_MS = 4000L
  private const val IDLE_ALPHA = 0.5f
  private const val FADE_MS = 200L

  private val main = Handler(Looper.getMainLooper())
  private val goIdle = Runnable {
    if (recents?.visibility == View.VISIBLE) {
      recents?.visibility = View.GONE
      place()
    }
    view?.animate()?.alpha(IDLE_ALPHA)?.setDuration(FADE_MS)?.start()
  }

  private var host: AccessibilityService? = null
  private var wm: WindowManager? = null
  private var view: NavView? = null
  private var recents: View? = null
  private var lp: WindowManager.LayoutParams? = null
  private var onHome = false
  private var dreaming = false
  /** The app in front, whose remembered place is in use. */
  private var app = ""

  private val dreamReceiver =
      object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
          dreaming = intent.action == Intent.ACTION_DREAMING_STARTED
          refresh()
        }
      }

  fun attach(service: AccessibilityService) {
    main.post {
      if (view != null) return@post
      host = service
      val manager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
      wm = manager
      val v = build(service)
      val params =
          WindowManager.LayoutParams(
                  WindowManager.LayoutParams.WRAP_CONTENT,
                  WindowManager.LayoutParams.WRAP_CONTENT,
                  WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                  WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                      WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                  PixelFormat.TRANSLUCENT,
              )
              .apply { gravity = Gravity.TOP or Gravity.LEFT }
      v.visibility = View.GONE
      runCatching { manager.addView(v, params) }
          .onSuccess {
            view = v
            lp = params
            service.registerReceiver(
                dreamReceiver,
                IntentFilter(Intent.ACTION_DREAMING_STARTED).apply {
                  addAction(Intent.ACTION_DREAMING_STOPPED)
                })
            refresh()
          }
          .onFailure { Log.w(TAG, "addView failed", it) }
    }
  }

  fun detach() {
    main.post {
      main.removeCallbacks(goIdle)
      view?.let { v ->
        runCatching { wm?.removeView(v) }
        runCatching { host?.unregisterReceiver(dreamReceiver) }
      }
      view = null
      recents = null
      lp = null
      host = null
      wm = null
    }
  }

  /** Told when one of Immortal's own full screens, home or the photo frame, comes and goes. */
  fun setOnHome(home: Boolean) {
    main.post {
      onHome = home
      refresh()
    }
  }

  /** Told by [BarWatchService] which app is in front, to restore that app's remembered place. */
  fun setForegroundApp(pkg: String) {
    main.post {
      if (pkg == app) return@post
      app = pkg
      place()
    }
  }

  fun applyConfig() {
    main.post { refresh() }
  }

  private fun refresh() {
    val ctx = host ?: return
    val v = view ?: return
    val show = NavSpot.shouldShow(QuickBarConfig.floatingNav(ctx), onHome, dreaming)
    if (show == (v.visibility == View.VISIBLE)) return
    v.visibility = if (show) View.VISIBLE else View.GONE
    if (show) {
      place()
      wake()
    } else {
      main.removeCallbacks(goIdle)
    }
  }

  private fun wake() {
    main.removeCallbacks(goIdle)
    view?.animate()?.cancel()
    view?.alpha = 1f
    main.postDelayed(goIdle, IDLE_MS)
  }

  private fun screen(): Point =
      Point().also { @Suppress("DEPRECATION") wm?.defaultDisplay?.getRealSize(it) }

  /** Move to the remembered place for [app], turning the control to suit its edge. */
  private fun place() {
    val ctx = host ?: return
    val v = view ?: return
    val params = lp ?: return
    val spot = QuickBarConfig.navSpot(ctx, app)
    v.orientation = if (spot.edge.vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
    val size = screen()
    val margin = (8 * ctx.resources.displayMetrics.density).toInt()
    val (x, y) = spot.origin(size.x, size.y, v.measuredWidth, v.measuredHeight, margin)
    params.x = x
    params.y = y
    runCatching { wm?.updateViewLayout(v, params) }
  }

  private fun dragBy(startX: Int, startY: Int, dx: Float, dy: Float) {
    val params = lp ?: return
    params.x = startX + dx.toInt()
    params.y = startY + dy.toInt()
    runCatching { wm?.updateViewLayout(view, params) }
  }

  private fun drop() {
    val ctx = host ?: return
    val v = view ?: return
    val params = lp ?: return
    val size = screen()
    val spot = NavSpot.snap(params.x + v.width / 2, params.y + v.height / 2, size.x, size.y)
    QuickBarConfig.setNavSpot(ctx, app, spot)
    place()
  }

  // --- UI ---------------------------------------------------------------------

  private fun build(service: AccessibilityService): NavView {
    val d = service.resources.displayMetrics.density
    fun button(icon: Int, label: String, onTap: () -> Unit) =
        ImageView(service).apply {
          setImageResource(icon)
          contentDescription = label
          scaleType = ImageView.ScaleType.FIT_CENTER
          val pad = (19 * d).toInt()
          setPadding(pad, pad, pad, pad)
          val mask = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(-1) }
          background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), null, mask)
          layoutParams = LinearLayout.LayoutParams((76 * d).toInt(), (76 * d).toInt())
          setOnClickListener { onTap() }
        }
    return NavView(service).apply {
      val pad = (6 * d).toInt()
      setPadding(pad, pad, pad, pad)
      background =
          GradientDrawable().apply {
            cornerRadius = 44 * d
            setColor(0xFF1A1D1F.toInt())
            setStroke((2 * d).toInt(), 0xFF7C8486.toInt())
          }
      addView(
          button(R.drawable.ic_nav_back, "Back") {
            // The hub sends Back from Meta's Contacts straight to its own Home, so Meta's never shows.
            val handled =
                Skins.current(service).returnsAfterCalls &&
                    runCatching { com.immortal.launcher.hub.Calls.backFromContacts(service) }.getOrDefault(false)
            if (!handled) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
          })
      val recentsButton =
          button(R.drawable.ic_app_switcher, "Recent apps") {
            runCatching {
              service.startActivity(
                  Intent(service, AppSwitcherActivity::class.java)
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
          }
      addView(
          button(R.drawable.ic_nav_home, "Home") { BackHelper.ensureImmortalHome(service) }
              .apply {
                setOnLongClickListener {
                  recentsButton.visibility = View.VISIBLE
                  place()
                  true
                }
              })
      recentsButton.visibility = View.GONE
      addView(recentsButton)
      recents = recentsButton
    }
  }

  /** The pill. Claims the touch from its buttons once a finger moves far enough to be a drag. */
  private class NavView(context: Context) : LinearLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
      wake()
      return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
      when (ev.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downX = ev.rawX
          downY = ev.rawY
          startX = lp?.x ?: 0
          startY = lp?.y ?: 0
          dragging = false
        }
        MotionEvent.ACTION_MOVE ->
            if (hypot(ev.rawX - downX, ev.rawY - downY) > slop) dragging = true
      }
      return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
      when (ev.actionMasked) {
        MotionEvent.ACTION_MOVE -> {
          if (hypot(ev.rawX - downX, ev.rawY - downY) > slop) dragging = true
          if (dragging) dragBy(startX, startY, ev.rawX - downX, ev.rawY - downY)
        }
        MotionEvent.ACTION_UP,
        MotionEvent.ACTION_CANCEL -> if (dragging) drop()
      }
      return true
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
      super.onConfigurationChanged(newConfig)
      post { place() }
    }
  }
}
