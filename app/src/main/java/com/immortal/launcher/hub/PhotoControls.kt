/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal const val NOTHING_LEFT = "Every photo is hidden"

/** What a press on the photo frame does. */
class PhotoActions(
    val onBack: () -> Unit = {},
    val onHome: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onPause: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onHide: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onAddPhotos: () -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onGotIt: () -> Unit = {},
)

/** Why scenery is showing in place of the person's own photos, and what to do about it. */
enum class Scenery(val title: String, val line: String, val action: String?) {
  NotChosen("No photos yet", "Showing scenery until then", "Add photos"),
  Lost("Can’t reach your photos", "Showing scenery until then", "Try again"),
  AllHidden(NOTHING_LEFT, "Showing scenery instead", null),
}

class PhotoState(val actions: PhotoActions = PhotoActions()) {
  var open by mutableStateOf(false)
  var paused by mutableStateOf(false)
  /** The first time, saying what a tap and a swipe do. */
  var intro by mutableStateOf(false)
  var light by mutableStateOf(false)
  /** The album, and when the photo was taken. */
  var title by mutableStateOf("")
  var date by mutableStateOf("")
  var scenery by mutableStateOf<Scenery?>(null)
  var pair by mutableStateOf(false)
  /** Whole photos on a mount, which can be pale right down to the bottom edge. */
  var mount by mutableStateOf(false)
  /** A film can be skipped but not hidden. */
  var film by mutableStateOf(false)
  /** How many have just been hidden, while that can still be undone. */
  var hidden by mutableStateOf(0)
  /** Whether a photo is up, and whether it is too light for the usual shade under the words. */
  var photo by mutableStateOf(false)
  var bright by mutableStateOf(false)
  /** Nothing but the dim clock: always, when [nightOnly], or while the room is dark. */
  var nightOnly by mutableStateOf(false)
  var night by mutableStateOf(false)
}

/**
 * What the hub lays over [com.immortal.launcher.PhotoFrameController]'s photos: the clock, the controls after a
 * tap, and a word about them the first time. The photo stays put while they show, so that "Hide
 * photo" is always about the one being looked at.
 */
class PhotoControls(
    private val context: Context,
    actions: PhotoActions,
    /** Told when the photos should wait, and when to go on. */
    private val onHold: (Boolean) -> Unit,
    /** Told when there is only the dim clock, and when the photos are back. */
    private val onNight: (Boolean) -> Unit,
) {
  val state: PhotoState =
      PhotoState(
          PhotoActions(
              onBack = actions.onBack,
              onHome = actions.onHome,
              onPrevious = used { moved(); actions.onPrevious() },
              onPause = used { hold { state.paused = !state.paused } },
              onNext = used { moved(); actions.onNext() },
              onHide = used { state.hidden = if (state.pair) 2 else 1; actions.onHide() },
              onUndo = used { moved(); actions.onUndo() },
              onAddPhotos = actions.onAddPhotos,
              onTryAgain = used(actions.onTryAgain),
              onGotIt = ::gotIt))

  val holding: Boolean
    get() = state.open || state.paused || state.night

  private val owner = Owner()
  private val main = Handler(Looper.getMainLooper())
  private val close = Runnable { open(false) }
  private val saved = context.getSharedPreferences("hub_photos", Context.MODE_PRIVATE)

  val view: View =
      ComposeView(context).apply {
        setContent {
          Saver(state) { night ->
            hold { state.night = night }
            onNight(night)
          }
          PhotoOverlay(state)
        }
      }

  /** A screensaver is not an activity, so what Compose asks of one has to be stood in for. */
  fun start(root: View) {
    root.setViewTreeLifecycleOwner(owner)
    root.setViewTreeSavedStateRegistryOwner(owner)
    owner.lifecycle.currentState = Lifecycle.State.RESUMED
    state.light = HubCache.light()
    state.intro = !saved.getBoolean(KNOWN, false)
  }

  fun stop() {
    main.removeCallbacksAndMessages(null)
    owner.lifecycle.currentState = Lifecycle.State.DESTROYED
  }

  /** Whether a touch was for the controls. The hosts take every touch, so it has to be passed on by hand. */
  fun touch(event: MotionEvent): Boolean {
    if (state.open) stayOpen()
    return view.dispatchTouchEvent(event)
  }

  fun toggle() = open(!state.open)

  fun gotIt() {
    state.intro = false
    saved.edit().putBoolean(KNOWN, true).apply()
  }

  /** The photos have moved on, so there is nothing left to undo. */
  fun moved() {
    state.hidden = 0
  }

  fun taken(millis: Long?) {
    state.date = millis?.let { SimpleDateFormat("d MMMM yyyy", Locale.UK).format(Date(it)) }.orEmpty()
  }

  private fun open(now: Boolean) {
    hold {
      state.open = now
      if (!now) state.hidden = 0
    }
    main.removeCallbacks(close)
    if (now) stayOpen()
  }

  /** A screensaver hands the buttons their touches without [touch], so each press keeps the controls up too. */
  private fun used(press: () -> Unit): () -> Unit = {
    if (state.open) stayOpen()
    press()
  }

  private fun stayOpen() {
    main.removeCallbacks(close)
    main.postDelayed(close, OPEN_MS)
  }

  private fun hold(change: () -> Unit) {
    val before = holding
    change()
    if (holding != before) onHold(holding)
  }

  private class Owner : LifecycleOwner, SavedStateRegistryOwner {
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle = LifecycleRegistry(this)
    override val savedStateRegistry
      get() = saved.savedStateRegistry

    init {
      saved.performRestore(null)
    }
  }

  private companion object {
    const val KNOWN = "known"
    const val OPEN_MS = 8_000L
  }
}

// --- the look ------------------------------------------------------------------

internal val OnPhoto = HubDark.copy(ink = Color.White, outline = Color.White)
/** Dark enough behind the words on the brightest photo. */
private val SHADE =
    Brush.verticalGradient(
        0f to Color.Transparent, 0.28f to Color(0x5C000000), 0.55f to Color(0x80000000), 1f to Color(0x8A000000))

/** For a pale mount, as dark as a band but without its edge. */
private val BAND =
    Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color(0xA0000000), 1f to Color(0xB0000000))

/** Stateless apart from [s]. Sizes are the design's own, scaled to the panel as on Home. */
@Composable
fun PhotoOverlay(s: PhotoState) {
  BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = constraints.maxWidth > constraints.maxHeight
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides OnPhoto) {
          AnimatedVisibility(s.open, enter = fadeIn(tween(220)), exit = fadeOut(tween(220))) {
            Box(Modifier.fillMaxSize()) { Controls(s, wide) }
          }
        }
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f),
        LocalHubColours provides if (s.light) HubLight else HubDark) {
          AnimatedVisibility(s.intro && !s.night && !s.nightOnly, enter = fadeIn(tween(220)), exit = fadeOut(tween(220))) {
            Sheet(onClose = s.actions.onGotIt) { Intro(s.actions.onGotIt) }
          }
        }
  }
}

@Composable
private fun BoxScope.Controls(s: PhotoState, wide: Boolean) {
  val a = s.actions
  val margin = if (wide) 56.dp else 52.dp
  Box(
      Modifier.align(Alignment.BottomCenter)
          .fillMaxWidth()
          .then(
              if (s.mount) Modifier.height(if (wide) 250.dp else 350.dp).background(BAND)
              else Modifier.fillMaxHeight(0.56f).background(SHADE)))
  Box(Modifier.padding(start = margin, top = 32.dp)) { Navigation(a.onBack, a.onHome) }
  if (wide) {
    Row(
        Modifier.align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(start = margin, end = margin, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
        verticalAlignment = Alignment.CenterVertically) {
          Box(Modifier.weight(1f)) { About(s) }
          Moves(s)
          Hide(s)
        }
  } else {
    Column(
        Modifier.align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(start = margin, end = margin, bottom = 52.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp)) {
          Box(Modifier.heightIn(min = 84.dp), contentAlignment = Alignment.CenterStart) { About(s) }
          Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Moves(s)
            Hide(s)
          }
        }
  }
}

/** The album and date, or what has just been hidden, or why this is not one of your photos. */
@Composable
private fun About(s: PhotoState) {
  Swap(s.hidden to s.scenery, { it }, Alignment.CenterStart) { (hidden, scenery) ->
    Row(
        Modifier.heightIn(min = 84.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically) {
          if (hidden > 0) {
            Label(if (hidden > 1) "Both hidden" else "Photo hidden", 30, 1.15f, FontWeight.SemiBold)
            Pill("Undo", null, onPress = s.actions.onUndo)
            return@Row
          }
          Column(
              Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val title = scenery?.title ?: s.title
                val line = scenery?.line ?: s.date
                if (title.isNotEmpty()) Label(title, 30, 1.15f, FontWeight.SemiBold, clip = true)
                if (line.isNotEmpty()) Label(line, 24, 1.35f, clip = true)
              }
          scenery?.action?.let {
            Pill(it, null, onPress = if (scenery == Scenery.Lost) s.actions.onTryAgain else s.actions.onAddPhotos)
          }
        }
  }
}

@Composable
private fun Moves(s: PhotoState) {
  Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Round("Previous photo", HubIcon.Previous, s.actions.onPrevious)
    if (s.paused) Round("Play", HubIcon.Play, s.actions.onPause)
    else Round("Pause", HubIcon.Pause, s.actions.onPause)
    Round("Next photo", HubIcon.Next, s.actions.onNext)
  }
}

@Composable
private fun Hide(s: PhotoState) {
  if (!s.film) Pill(if (s.pair) "Hide both" else "Hide photo", HubIcon.Hide, onPress = s.actions.onHide)
}

@Composable
private fun Round(label: String, icon: HubIcon, onPress: () -> Unit) {
  val c = LocalHubColours.current
  Box(
      Modifier.size(84.dp)
          .border(2.dp, c.outline, CircleShape)
          .press(CircleShape, onPress = onPress)
          .semantics { contentDescription = label },
      contentAlignment = Alignment.Center) {
        HubGlyph(icon, 38.dp, 1.6f, c.ink)
      }
}

@Composable
private fun Intro(onClose: () -> Unit) {
  val c = LocalHubColours.current
  Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
    Row(Modifier.fillMaxWidth().height(72.dp), verticalAlignment = Alignment.CenterVertically) {
      Label(
          "Your photo frame", 30, 1.15f, FontWeight.SemiBold,
          modifier = Modifier.weight(1f).semantics { heading() })
      IconButton("Close", HubIcon.Close, 72.dp, onClose)
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceAround) {
      How(HubIcon.Pause, "Tap", "Pause, hide a", "photo or go Home", c)
      How(HubIcon.Forward, "Swipe", "Next or previous", "photo", c)
    }
    Pill("Got it", HubIcon.Check, style = PillStyle.Primary, onPress = onClose)
  }
}

@Composable
private fun How(icon: HubIcon, how: String, what: String, more: String, c: HubColours) {
  Column(Modifier.width(226.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(132.dp).background(c.control, CircleShape), contentAlignment = Alignment.Center) {
      HubGlyph(icon, 63.dp, 1.5f, c.ink)
    }
    Label(how, 26, 1.2f, FontWeight.Medium, modifier = Modifier.padding(top = 16.dp, bottom = 16.dp))
    Label(what, 24, 1.35f, colour = c.inkMuted)
    Label(more, 24, 1.35f, colour = c.inkMuted)
  }
}
