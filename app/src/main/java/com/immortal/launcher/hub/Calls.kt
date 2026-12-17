/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.immortal.launcher.RemoteInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

// One-tap calls. Meta's calling apps turn away every caller but Meta's own launcher, so the only way
// in is the way a person goes: open Meta's Home and press the favourite there. That screen is read
// only while doing so, after someone has tapped a call button, and nothing but the names of the
// favourites is kept.

/** A favourite on Home. [name] is as Meta's Home has it. */
data class HubPerson(val name: String, val short: String) {
  val initial: String
    get() = name.take(1).uppercase()
}

/** First names, with an initial where two people share one. */
internal fun people(names: List<String>): List<HubPerson> {
  fun first(name: String) = name.substringBefore(' ')
  return names.map { name ->
    val alone = names.count { first(it) == first(name) } == 1
    val last = name.substringAfterLast(' ', "")
    HubPerson(name, if (alone || last.isEmpty()) first(name) else "${first(name)} ${last.take(1)}")
  }
}

internal fun writeNames(names: List<String>): String = JSONArray(names).toString()

internal fun readNames(json: String?): List<String> =
    runCatching { JSONArray(json).let { all -> List(all.length()) { all.getString(it) } } }
        .getOrDefault(emptyList())

internal interface CallScreen {
  /** What each button says to a screen reader, or null when Meta's Home is not the one in front. */
  fun buttons(): List<String>?

  fun press(button: String): Boolean

  /** Scrolls on through the people. False at the end. */
  fun more(): Boolean
}

internal enum class CallStep {
  Wait,
  Done,
  NotFound,
  /** Meta's Home was left before it was finished. */
  Left,
}

private const val META_HOME = "com.facebook.alohaapps.launcher"
private val FAVOURITE = listOf(", Favourite", ", Favorite")
private val ENDS = listOf("Add favourites", "Add favorites")

/**
 * Presses [person] on Meta's Home or, with nobody to press, notes who the favourites are. Meant to be
 * stepped a few times a second, since the screen takes a moment to open and to scroll.
 */
internal class CallTask(private val person: String?) {
  private val found = LinkedHashSet<String>()
  private var seen = false
  private var looks = 0
  private var settled = 0

  val favourites: List<String>
    get() = found.toList()

  fun step(screen: CallScreen): CallStep {
    if (++looks > MAX_LOOKS) return CallStep.NotFound
    val buttons = screen.buttons()
    if (buttons == null) return if (seen) CallStep.Left else CallStep.Wait
    seen = true
    for (b in buttons) {
      val name = FAVOURITE.firstOrNull { b.endsWith(it) }?.let { b.removeSuffix(it) } ?: continue
      found += name
      if (name == person) return if (screen.press(b)) CallStep.Done else CallStep.NotFound
    }
    // The favourites come first, then the button for adding more, then everyone else.
    val all = buttons.any { b -> ENDS.any(b::startsWith) } || (found.isNotEmpty() && !screen.more())
    // The buttons can be there a moment before the people are.
    settled = if (all) settled + 1 else 0
    if (settled < SETTLED) return CallStep.Wait
    return if (person == null) CallStep.Done else CallStep.NotFound
  }

  private companion object {
    const val MAX_LOOKS = 32
    const val SETTLED = 4
  }
}

internal object Calls {
  private const val EVERY_MS = 250L
  private const val PREFS = "hub_people"
  private const val NAMES = "favourites"
  private val main = Handler(Looper.getMainLooper())
  private val names = MutableStateFlow<List<String>?>(null)
  private var running: Runnable? = null

  fun favourites(context: Context): StateFlow<List<String>?> {
    if (names.value == null) {
      names.value =
          readNames(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(NAMES, null))
    }
    return names
  }

  /** Follows on from opening Meta's Home. [done] is told on the main thread how it went. */
  fun start(context: Context, person: String?, done: (CallStep) -> Unit) {
    stop()
    val app = context.applicationContext
    val task = CallTask(person)
    val next =
        object : Runnable {
          override fun run() {
            val step =
                RemoteInput.host()?.let { runCatching { task.step(MetaHome(it)) }.getOrNull() }
                    ?: CallStep.NotFound
            if (step == CallStep.Wait) {
              main.postDelayed(this, EVERY_MS)
              return
            }
            running = null
            if (person == null && step == CallStep.Done) save(app, task.favourites)
            done(step)
          }
        }
    running = next
    main.postDelayed(next, EVERY_MS)
  }

  fun stop() {
    running?.let(main::removeCallbacks)
    running = null
  }

  private fun save(context: Context, found: List<String>) {
    names.value = found
    context
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(NAMES, writeNames(found))
        .apply()
  }
}

/** Meta's Home as our accessibility service sees it. */
private class MetaHome(private val service: AccessibilityService) : CallScreen {
  private val root =
      service.windows.firstNotNullOfOrNull { w ->
        w.root?.takeIf { w.isActive && it.packageName == META_HOME }
      }

  private fun all(of: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
    if (of == null) return@sequence
    yield(of)
    for (i in 0 until of.childCount) yieldAll(all(of.getChild(i)))
  }

  private fun shown() =
      all(root).filter { it.isClickable && it.isVisibleToUser && it.contentDescription != null }

  override fun buttons() = root?.let { shown().map { it.contentDescription.toString() }.toList() }

  override fun press(button: String) =
      shown().firstOrNull { it.contentDescription.toString() == button }
          ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true

  override fun more(): Boolean {
    var row = shown().firstOrNull { b -> FAVOURITE.any { b.contentDescription.endsWith(it) } }?.parent
    while (row != null && !row.isScrollable) row = row.parent
    return row?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
  }
}

/** Calls by way of Meta's Home, which [openHome] brings to the front. */
class MetaCalls(private val context: Context, private val openHome: () -> Unit) : Caller {
  /** Only touchscreen Portals have a Home that can be opened and pressed like this. */
  val possible: Boolean =
      runCatching { context.packageManager.getPackageInfo(META_HOME, 0) }.isSuccess &&
          !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

  override fun open() {
    Calls.stop()
    openHome()
  }

  override fun ring(person: HubPerson) {
    openHome()
    Calls.start(context, person.name) {
      if (it == CallStep.NotFound) say("${person.short} isn’t in your favourites here any more")
    }
  }

  override fun findPeople() {
    openHome()
    Calls.start(context, null) {
      if (it == CallStep.NotFound) say("Couldn’t read your favourites. Please try again.")
      if (it != CallStep.Done) return@start
      if (Calls.favourites(context).value.isNullOrEmpty()) say("Add some favourites here first")
      else RemoteInput.host()?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
    }
  }

  private fun say(words: String) =
      Toast.makeText(context.applicationContext, words, Toast.LENGTH_LONG).show()

  companion object {
    /** Whoever was being looked for, nobody is waiting for them now. */
    fun stop() = Calls.stop()
  }
}
