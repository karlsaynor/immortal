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
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import com.immortal.launcher.RemoteInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

// One-tap calls. Meta's calling apps turn away every caller but Meta's own launcher, so the only way
// in is the way a person goes: open Meta's Home and press the favourite there. That screen is read
// only while doing so, after someone has tapped a call button, and nothing but the names of the
// favourites is kept. [CallCover] hides it meanwhile. The call itself is never read: [AfterCall] goes
// by the sound alone to tell when it is over.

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

  /** Touches Meta's Home if it is showing only its clock, as it does when freshly started. */
  fun wake(): Boolean = false
}

/** Everyone gone at once means their account needs reconnecting, not that nobody is wanted: null, to keep them. */
internal fun peopleToKeep(before: List<String>?, found: List<String>): List<String>? =
    found.takeIf { it.isNotEmpty() || before.isNullOrEmpty() }

internal enum class CallStep {
  Wait,
  Done,
  NotFound,
  /** Meta's Home was left before it was finished. */
  Left,
  /** Got as far as the person's card, or the call itself, and the rest is for whoever is calling. */
  Choose,
}

/** The two ways to call, by what Meta's buttons for them say. */
enum class CallWay(internal vararg val says: String) {
  Video("video", "video call", "start video call"),
  Audio("audio", "audio call", "start audio call", "voice", "voice call", "start voice call"),
}

/** What is in front once someone has been pressed on Meta's Home: their card, then the call. */
internal interface CardScreen {
  /** The app in front. */
  val front: String?
  /** Whether a call has the microphone and speaker, which it does from when it starts connecting. */
  val inCall: Boolean

  /** What is written on each button of the card, or null when the card is not in front. */
  fun buttons(): List<List<String>>?

  fun press(button: Int): Boolean
}

private const val META_HOME = "com.facebook.alohaapps.launcher"
private const val META_CARD = "com.facebook.alohaapps.contacts"
private val CALLING_APPS =
    setOf("com.facebook.aloha.app.whatsapp", "com.facebook.aloha.app.messenger")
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
    val ready = buttons.any { b -> (FAVOURITE + ENDS).any(b::contains) }
    if (!ready && looks % WAKE_EVERY == 0) screen.wake()
    for (b in buttons) {
      val name = FAVOURITE.firstOrNull { b.endsWith(it) }?.let { b.removeSuffix(it) } ?: continue
      found += name
      if (name == person) return if (screen.press(b)) CallStep.Done else CallStep.NotFound
    }
    // The favourites come first, then the button for adding more, then everyone else.
    val all = buttons.any { b -> ENDS.any(b::startsWith) } || (found.isNotEmpty() && !screen.more())
    // The buttons can be there a moment before the people are.
    settled = if (all) settled + 1 else 0
    if (settled < if (found.isEmpty()) SETTLED_EMPTY else SETTLED) return CallStep.Wait
    return if (person == null) CallStep.Done else CallStep.NotFound
  }

  private companion object {
    const val MAX_LOOKS = 48
    const val SETTLED = 4
    const val SETTLED_EMPTY = 12
    const val WAKE_EVERY = 4
  }
}

/** Calls [person] by video or not: their button on Meta's Home, the one on their card, then the call. */
internal class RingTask(
    person: String,
    private val way: CallWay,
    /** Told once the call is placed, when stopping here would no longer hang it up. */
    private val onPlaced: () -> Unit = {},
) {
  private val find = CallTask(person)
  private var found = false
  private var pressed = false
  private var looks = 0
  private var ready = 0
  private var connected = 0
  private var unclear = 0

  /** Whether it was not only this person who was missing, but everyone. */
  val nobodyThere: Boolean
    get() = find.favourites.isEmpty()

  fun step(home: CallScreen, card: CardScreen): CallStep {
    if (!found) {
      val step = find.step(home)
      if (step != CallStep.Done) return step
      found = true
      return CallStep.Wait
    }
    if (card.front in CALLING_APPS) {
      // The call screen can stop to ask for something first, such as the camera.
      ready++
      if (card.inCall) connected++
      return if (connected >= CONNECTED || ready >= READY) CallStep.Done else CallStep.Wait
    }
    if (++looks > MAX_LOOKS) return CallStep.Choose
    if (pressed) return CallStep.Wait
    val buttons = card.buttons() ?: return CallStep.Wait
    val ours = buttons.indices.filter { i -> buttons[i].any { it.trim().lowercase() in way.says } }
    if (ours.size > 1) return if (++unclear >= UNCLEAR) CallStep.Choose else CallStep.Wait
    val button = ours.singleOrNull() ?: return CallStep.Wait
    if (!card.press(button)) return CallStep.Choose
    pressed = true
    looks = 0
    onPlaced()
    return CallStep.Wait
  }

  private companion object {
    const val MAX_LOOKS = 24
    const val READY = 8
    const val CONNECTED = 3
    const val UNCLEAR = 4
  }
}

/**
 * Opens Meta's own Contacts, which turns away every app but Meta's Home: so the Apps tab there, then
 * the Contacts button on it. Stepped a few times a second while [CallCover] hides Meta's Home.
 */
internal class ContactsTask {
  private var looks = 0
  private var last: String? = null
  private var lastAt = 0

  fun step(home: CallScreen, front: String?): CallStep {
    if (front == META_CARD) return CallStep.Done
    if (++looks > MAX_LOOKS) return CallStep.NotFound
    val buttons = home.buttons() ?: return CallStep.Wait
    val next =
        buttons.firstOrNull { it.substringBefore(',').trim() == "Contacts" }
            ?: buttons.firstOrNull { it == "Apps" }
    if (next == null) {
      if (looks % WAKE_EVERY == 0) home.wake()
      return CallStep.Wait
    }
    // A button already pressed is given a moment to work before it is pressed again.
    if (next == last && looks - lastAt < AGAIN) return CallStep.Wait
    home.press(next)
    last = next
    lastAt = looks
    return CallStep.Wait
  }

  private companion object {
    const val MAX_LOOKS = 56
    const val AGAIN = 6
    const val WAKE_EVERY = 4
  }
}

/** Once Contacts is open: leaving it for Meta's Home means going back to ours; a call looks after itself. */
internal class ContactsWatch {
  private var looks = 0

  fun step(front: String?): AfterStep =
      when {
        ++looks > MAX_LOOKS -> AfterStep.Stop
        front == null || front == META_CARD -> AfterStep.Watch
        front == META_HOME -> AfterStep.GoHome
        else -> AfterStep.Stop
      }

  companion object {
    private const val MAX_LOOKS = 3_600 // half an hour
    private val LIST = setOf("Search for people and groups", "Suggested")

    /** Back from Contacts' own list, with no keyboard to put away first, would show Meta's Home. */
    fun backLeaves(front: String?, words: List<String>, keyboard: Boolean) =
        front == META_CARD && !keyboard && words.any { it in LIST }
  }
}

internal enum class AfterStep {
  Watch,
  /** Cover the screen and go Home. */
  GoHome,
  /** Nothing more to hide. */
  Settled,
  Stop,
}

/**
 * Brings Home back when a call is over. Goes by which app is in front and whether a call has the
 * sound, so it never needs to look at the call itself. Stepped every [Calls.AFTER_EVERY_MS], only
 * from when a calling app comes to the front.
 */
internal class AfterCall {
  private var begun = false
  private var ended = 0
  private var covered = false
  private var home = false
  private var again = 0
  private var settled = 0

  fun step(inCall: Boolean, front: () -> String?): AfterStep {
    if (inCall) {
      begun = true
      ended = 0
      home = false
      again = 0
      return if (covered) AfterStep.Settled.also { covered = false } else AfterStep.Watch
    }
    if (!begun) {
      val app = front()
      return if (app == null || app in CALLING_APPS) AfterStep.Watch else AfterStep.Stop
    }
    if (++ended > MAX_LOOKS) return AfterStep.Stop
    if (ended < CERTAIN) return AfterStep.Watch
    val app = front()
    // Meta puts its own Home up when a call is over, sometimes after ours.
    if (app == META_HOME || !home && (app == META_CARD || app in CALLING_APPS)) {
      covered = true
      settled = 0
      if (again > 0) {
        again--
        return AfterStep.Watch
      }
      again = AGAIN
      return AfterStep.GoHome
    }
    if (app == null) return AfterStep.Watch
    home = true
    again = 0
    if (!covered || ++settled < SETTLED) return AfterStep.Watch
    covered = false
    return AfterStep.Settled
  }

  private companion object {
    const val CERTAIN = 2
    const val AGAIN = 5
    const val SETTLED = 6
    const val MAX_LOOKS = 100
  }
}

internal object Calls {
  private const val EVERY_MS = 250L
  const val AFTER_EVERY_MS = 150L
  private const val AWAKE_MS = 5_000L
  private const val PREFS = "hub_people"
  private const val NAMES = "favourites"
  private val main = Handler(Looper.getMainLooper())
  private val names = MutableStateFlow<List<String>?>(null)
  private var running: Runnable? = null
  private var after: Runnable? = null
  private var watching: Runnable? = null
  private var awake: PowerManager.WakeLock? = null
  /** Whether the cover is up to hide the end of a call, and so is not for Home to take down. */
  var leaving = false
    private set


  fun favourites(context: Context): StateFlow<List<String>?> {
    if (names.value == null) {
      names.value =
          readNames(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(NAMES, null))
    }
    return names
  }

  /** Follows on from opening Meta's Home. [done] is told on the main thread how it went. */
  fun find(context: Context, done: (CallStep) -> Unit) {
    val app = context.applicationContext
    val task = CallTask(null)
    start({ task.step(MetaHome(it)) }) {
      if (it == CallStep.Done) peopleToKeep(favourites(app).value, task.favourites)?.let { save(app, it) }
      if (it == CallStep.Done && task.favourites.isEmpty()) return@start done(CallStep.NotFound)
      done(it)
    }
  }

  /** Follows on from opening Meta's Home: on to its Contacts, then back to ours when Contacts is left. */
  fun contacts(done: (CallStep) -> Unit) {
    val task = ContactsTask()
    start({ task.step(MetaTabs(it), frontApp(it)) }) {
      done(it)
      if (it == CallStep.Done) watchContacts()
    }
  }

  private fun watchContacts() {
    val watch = ContactsWatch()
    val next =
        object : Runnable {
          override fun run() {
            val host = RemoteInput.host()
            val step = host?.let { watch.step(frontApp(it)) } ?: AfterStep.Stop
            if (step == AfterStep.GoHome) {
              CallCover.show("", "", null, HubCache.light(), atOnce = true)
              host?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
              CallCover.hide(after = 700)
            }
            if (step == AfterStep.Watch) main.postDelayed(this, AFTER_EVERY_MS * 3) else watching = null
          }
        }
    watching = next
    main.postDelayed(next, AFTER_EVERY_MS * 3)
  }

  /**
   * For the Back button: when it would leave Contacts for Meta's Home, goes to ours instead, under
   * the cover, so Meta's Home never shows. False when Back should do what it always does.
   */
  fun backFromContacts(service: AccessibilityService): Boolean {
    val front = frontApp(service)
    if (front != META_CARD) return false
    val words =
        all(service.active(META_CARD))
            .flatMap { sequenceOf(it.text, it.contentDescription) }
            .mapNotNull { it?.toString() }
            .toList()
    val keyboard = service.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    if (!ContactsWatch.backLeaves(front, words, keyboard)) return false
    stop()
    CallCover.show("", "", null, HubCache.light(), atOnce = true)
    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
    CallCover.hide(after = 700)
    return true
  }

  fun ring(task: RingTask, done: (CallStep) -> Unit) =
      start({ task.step(MetaHome(it), MetaCard(it)) }, done)

  private fun start(step: (AccessibilityService) -> CallStep, done: (CallStep) -> Unit) {
    stop()
    stopAfter()
    val next =
        object : Runnable {
          override fun run() {
            val now =
                RemoteInput.host()?.let { runCatching { step(it) }.getOrNull() } ?: CallStep.NotFound
            if (now == CallStep.Wait) {
              main.postDelayed(this, EVERY_MS)
              return
            }
            running = null
            done(now)
          }
        }
    running = next
    main.postDelayed(next, EVERY_MS)
  }

  /** Told which app has come to the front, so as to come back from a call however it was begun. */
  fun inFront(app: String) {
    // Back out of Contacts: Meta's Home is replaced as soon as it shows, rather than at the next look.
    if (app == META_HOME) main.post { watching?.let { main.removeCallbacks(it); it.run() } }
    if (app !in CALLING_APPS) return
    main.post {
      if (after != null) return@post
      val task = AfterCall()
      val next =
          object : Runnable {
            override fun run() {
              val host = RemoteInput.host()
              val calling = host?.let(::inCall) == true
              // Left alone the screen times out mid-call, and the photo frame comes up over it.
              if (calling) keepAwake(host!!)
              val step = host?.let { task.step(calling) { frontApp(it) } } ?: AfterStep.Stop
              if (step == AfterStep.GoHome) {
                leaving = true
                CallCover.show("Call ended", "", null, HubCache.light(), atOnce = true)
                host?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
              } else if (step != AfterStep.Watch && leaving) {
                leaving = false
                CallCover.hide()
              }
              if (step == AfterStep.Stop) after = null else main.postDelayed(this, AFTER_EVERY_MS)
            }
          }
      after = next
      main.post(next)
    }
  }

  /** Whether the screen belongs to a call, being placed or under way, so nothing of ours may cover it. */
  fun hasTheScreen(context: Context): Boolean =
      callHasTheScreen(audio(context).mode, RemoteInput.host()?.let(::frontApp), running != null)

  /** Whether a call has the sound, or is being placed. Unlike [hasTheScreen], a calling app left open is not one. */
  fun underWay(context: Context): Boolean = callHasTheScreen(audio(context).mode, null, running != null)

  /** Lets go by itself, so nothing can leave the screen on for good. */
  @Suppress("DEPRECATION") // the only kind that works from behind another app
  fun keepAwake(context: Context) {
    val lock =
        awake
            ?: context.applicationContext
                .getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "immortal:call")
                .apply { setReferenceCounted(false) }
                .also { awake = it }
    lock.acquire(AWAKE_MS)
  }

  fun stop() {
    running?.let(main::removeCallbacks)
    running = null
    watching?.let(main::removeCallbacks)
    watching = null
  }

  /** Someone has asked for Meta's Home again, so it is not to be taken away from them. */
  fun stopAfter() {
    after?.let(main::removeCallbacks)
    after = null
    leaving = false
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

internal fun frontApp(service: AccessibilityService): String? =
    service.windows
        .firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
        ?.let { runCatching { it.root?.packageName?.toString() }.getOrNull() }

private fun audio(context: Context) = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

private fun inCall(context: Context): Boolean =
    audio(context).mode.let { it == AudioManager.MODE_IN_COMMUNICATION || it == AudioManager.MODE_IN_CALL }

/** Pure: a call ringing, ringing out or under way, going by the sound and by what is in [front]. */
internal fun callHasTheScreen(mode: Int, front: String?, placing: Boolean): Boolean =
    placing ||
        front in CALLING_APPS ||
        mode == AudioManager.MODE_IN_COMMUNICATION ||
        mode == AudioManager.MODE_IN_CALL ||
        mode == AudioManager.MODE_RINGTONE

private fun AccessibilityService.active(app: String): AccessibilityNodeInfo? =
    windows.firstNotNullOfOrNull { w -> w.root?.takeIf { w.isActive && it.packageName == app } }

private fun all(
    of: AccessibilityNodeInfo?,
    into: (AccessibilityNodeInfo) -> Boolean = { true },
): Sequence<AccessibilityNodeInfo> = sequence {
  if (of == null) return@sequence
  yield(of)
  for (i in 0 until of.childCount) of.getChild(i)?.takeIf(into)?.let { yieldAll(all(it, into)) }
}

/** The person's card, as our accessibility service sees it. */
private class MetaCard(private val service: AccessibilityService) : CardScreen {
  override val front = frontApp(service)
  override val inCall = inCall(service)

  private fun shown() =
      all(service.active(META_CARD)).filter { it.isClickable && it.isVisibleToUser }.toList()

  // A button's words can be on the things inside it, but not on another button inside it.
  override fun buttons() =
      if (front != META_CARD) null
      else
          shown().map { button ->
            all(button) { !it.isClickable }
                .flatMap { sequenceOf(it.contentDescription, it.text) }
                .mapNotNull { it?.toString() }
                .toList()
          }

  override fun press(button: Int) =
      shown().getOrNull(button)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
}

/** Its clock fills the screen with a picture to touch; with the tabs showing there is nothing to wake. */
private fun wakeClock(root: AccessibilityNodeInfo?): Boolean {
  if (all(root).any { it.isVisibleToUser && it.text?.toString() == "Apps" }) return false
  return root?.findAccessibilityNodeInfosByViewId("$META_HOME:id/slideshow")?.firstOrNull()
      ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
}

/** Meta's Home as our accessibility service sees it. */
private class MetaHome(service: AccessibilityService) : CallScreen {
  private val root = service.active(META_HOME)

  private fun shown() =
      all(root).filter { it.isClickable && it.isVisibleToUser && it.contentDescription != null }

  override fun buttons() = root?.let { shown().map { it.contentDescription.toString() }.toList() }

  override fun wake() = wakeClock(root)

  override fun press(button: String) =
      shown().firstOrNull { it.contentDescription.toString() == button }
          ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true

  override fun more(): Boolean {
    var row = shown().firstOrNull { b -> FAVOURITE.any { b.contentDescription.endsWith(it) } }?.parent
    while (row != null && !row.isScrollable) row = row.parent
    return row?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
  }
}

/** Meta's Home by what its buttons say or are labelled, as its tabs carry words rather than descriptions. */
private class MetaTabs(service: AccessibilityService) : CallScreen {
  private val root = service.active(META_HOME)

  private fun named() =
      all(root)
          .filter { it.isClickable && it.isVisibleToUser }
          .mapNotNull { b ->
            val said =
                all(b) { !it.isClickable }
                    .flatMap { sequenceOf(it.contentDescription, it.text) }
                    .mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
                    .firstOrNull()
            said?.let { it to b }
          }

  override fun buttons() = root?.let { named().map { it.first }.toList() }

  override fun wake() = wakeClock(root)

  override fun press(button: String) =
      named().firstOrNull { it.first == button }?.second?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true

  override fun more() = false
}

/** Calls by way of Meta's Home, which [openHome] brings to the front. */
class MetaCalls(private val context: Context, private val openHome: () -> Unit) : Caller {
  /** Only touchscreen Portals have a Home that can be opened and pressed like this. */
  val possible: Boolean =
      runCatching { context.packageManager.getPackageInfo(META_HOME, 0) }.isSuccess &&
          !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

  /** Meta's Contacts, with its Home hidden on the way; should that fail, its Home is left showing as before. */
  override fun open() {
    Calls.stop()
    Calls.stopAfter()
    CallCover.show("Opening contacts", "", null, HubCache.light(), onCancel = ::goHome)
    openHome()
    Calls.contacts { if (it == CallStep.Done) CallCover.hide(after = 300) else CallCover.hide() }
  }

  override fun ring(person: HubPerson, way: CallWay, light: Boolean) {
    val task = RingTask(person.name, way, CallCover::noCancel)
    val line = if (way == CallWay.Video) "Starting a video call" else "Starting an audio call"
    CallCover.show("Calling ${person.short}", line, person.initial, light, onCancel = ::goHome)
    openHome()
    Calls.ring(task) {
      CallCover.hide()
      if (it == CallStep.NotFound)
          say(if (task.nobodyThere) GONE else "${person.short} isn’t in your favourites here any more")
      if (it == CallStep.Choose) say("Please choose how to call ${person.short}")
    }
  }

  override fun findPeople(light: Boolean) {
    CallCover.show("Finding your favourites", "This takes a few seconds", null, light, onCancel = ::goHome)
    openHome()
    Calls.find(context) {
      if (it == CallStep.NotFound) say(if (Calls.favourites(context).value.isNullOrEmpty()) "Add some favourites here first" else GONE)
      if (it == CallStep.Done) goHome() else CallCover.hide()
    }
  }

  /** The cover goes when Home is back, so that nothing of Meta's shows on the way. */
  private fun goHome() {
    Calls.stop()
    CallCover.hide(after = 700)
    RemoteInput.host()?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
  }

  private fun say(words: String) =
      Toast.makeText(context.applicationContext, words, Toast.LENGTH_LONG).show()

  companion object {
    private const val GONE = "No favourites showing. In Contacts here, check WhatsApp and Messenger are still connected."

    /** Whoever was being looked for, nobody is waiting for them now. */
    fun stop() {
      Calls.stop()
      if (!Calls.leaving) CallCover.hide()
    }
  }
}
