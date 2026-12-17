/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.addCallback

/**
 * A Teams or Meet meeting, full screen in the Portal's web engine. It lasts only while it is in
 * front: leaving it for Home, or the screen going off, ends it, so that the camera and microphone
 * are never on unseen. Home offers the way back in.
 */
class MeetingActivity : ComponentActivity() {
  private lateinit var frame: FrameLayout
  private var web: WebView? = null
  private var notice: View? = null
  private var shown = false
  private var arrived = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (Build.VERSION.SDK_INT >= 27) {
      setTurnScreenOn(true)
      setShowWhenLocked(true)
    }
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    frame = FrameLayout(this)
    setContentView(frame)
    onBackPressedDispatcher.addCallback(this) { askToLeave() }
    join()
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    join()
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (!hasFocus) return
    shown = true
    @Suppress("DEPRECATION")
    window.decorView.systemUiVisibility =
        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
  }

  override fun onStop() {
    super.onStop()
    if (shown) finish()
  }

  override fun onDestroy() {
    close()
    super.onDestroy()
  }

  private fun close() {
    web?.let {
      frame.removeView(it)
      it.destroy()
    }
    web = null
  }

  @SuppressLint("SetJavaScriptEnabled")
  private fun join() {
    val meeting = Meetings.last(this) ?: return finish()
    close()
    arrived = false
    val view = WebView(this)
    web = view
    view.settings.apply {
      javaScriptEnabled = true
      domStorageEnabled = true
      mediaPlaybackRequiresUserGesture = false
      useWideViewPort = true
      loadWithOverviewMode = true
      allowFileAccess = false
      allowContentAccess = false
      userAgentString = browserName(userAgentString)
    }
    CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
    view.setBackgroundColor(0xFF070808.toInt())
    view.webChromeClient =
        object : WebChromeClient() {
          override fun onPermissionRequest(request: PermissionRequest) {
            val wanted = setOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE, PermissionRequest.RESOURCE_AUDIO_CAPTURE)
            val given = request.resources.filter { it in wanted }
            if (given.isEmpty() || !isMeetingSite(request.origin.toString())) request.deny()
            else request.grant(given.toTypedArray())
          }
        }
    view.webViewClient =
        object : WebViewClient() {
          override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
            if (staysInMeeting(request.url.toString())) return false
            Log.w("ImmortalHub", "the meeting's page asked for an app (${request.url.scheme})")
            if (v === web && request.isForMainFrame && !arrived) failed(meeting.service)
            return true
          }

          override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) {
            if (v === web && notice?.tag != FAILED) say("Opening ${meeting.service}", "This takes a few seconds")
          }

          override fun onPageFinished(v: WebView, url: String) {
            if (v !== web || !url.startsWith("https://") || notice?.tag == FAILED) return
            arrived = true
            clear()
          }

          override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (v === web && request.isForMainFrame) failed(meeting.service)
          }

          override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w("ImmortalHub", "the meeting's page stopped, crashed=${detail.didCrash()}")
            if (v === web) {
              close()
              failed(meeting.service)
            }
            return true
          }
        }
    frame.addView(view, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    say("Opening ${meeting.service}", "This takes a few seconds")
    view.loadUrl(meeting.url)
  }

  private fun failed(service: String) =
      say("Couldn’t open $service", "Check the Wi-Fi, then try again", FAILED, "Try again") {
        clear()
        join()
      }

  private fun say(
      title: String,
      line: String,
      tag: String = "opening",
      button: String = "Cancel",
      onPress: () -> Unit = ::finish,
  ) {
    clear()
    notice =
        CallCover.build(this, title, line, null, HubDark, button, onPress).also {
          it.tag = tag
          frame.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
  }

  private fun clear() {
    notice?.let(frame::removeView)
    notice = null
  }

  private fun askToLeave() {
    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setMessage("Leave the meeting?")
        .setPositiveButton("Stay", null)
        .setNegativeButton("Leave") { _, _ -> finish() } // the Portal draws this one in red
        .show()
  }

  private companion object {
    const val FAILED = "failed"
  }
}
