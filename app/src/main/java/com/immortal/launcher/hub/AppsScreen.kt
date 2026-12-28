/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.immortal.launcher.Curation
import com.immortal.launcher.BootAppsActivity
import com.immortal.launcher.ChimeSettingsActivity
import com.immortal.launcher.DeviceHealthActivity
import com.immortal.launcher.ImmortalSettingsActivity
import com.immortal.launcher.MqttActivity
import com.immortal.launcher.MultiRoomActivity
import com.immortal.launcher.RemotePairActivity
import com.immortal.launcher.ScreensaverSettingsActivity
import com.immortal.launcher.Skins
import com.immortal.launcher.SleepSettingsActivity
import com.immortal.launcher.StoreActivity
import com.immortal.launcher.SunriseSettingsActivity
import com.immortal.launcher.ToolsActivity
import com.immortal.launcher.WeatherLocationActivity
import com.immortal.launcher.settings.SettingsDomains
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PORTAL_SETTINGS = "com.facebook.alohaapps.settings"
private const val ANDROID_SETTINGS = "com.android.settings"

/** Runs the installer behind the scenes, with nothing in it to use. */
private val HIDDEN_AT_FIRST = setOf("moe.shizuku.privileged.api")

data class HubApp(
    val id: String,
    val name: String,
    val icon: ImageBitmap?,
    val component: ComponentName? = null,
    /** Whether it was added, rather than part of the Portal. */
    val removable: Boolean = false,
)

/** One line of the Settings page, saying plainly where it leads. */
enum class SettingsLink(val title: String, val detail: String, val icon: HubIcon) {
  Screensaver("Photos and screensaver", "Albums, clock and night hours", HubIcon.Photo),
  WeatherPlace("Weather location", "Where the forecast is for", HubIcon.Pin),
  Portal("Portal settings", "Wi-Fi, sound, display and privacy", HubIcon.Sliders),
  Hub("Immortal settings", "Look, updates, remote and more", HubIcon.Refresh),
  Tools("Tools", "Timers, lamp, intercom and more", HubIcon.Clock),
  HiddenApps("Hidden apps", "Apps kept out of the way", HubIcon.Hide),
  Android("Android settings", "Permissions and developer options", HubIcon.Apps),
}

/** A page one step further in than the list of settings, and the page it came [from]. */
enum class SettingsStep(val from: SettingsStep? = null) {
  Screensaver,
  HiddenPhotos(Screensaver),
  MoreSaver(Screensaver),
  Immortal,
}

/** Where someone is within Apps. */
class AppsView(settings: Boolean = false, app: String? = null, hiddenApps: Boolean = false) {
  var settings by mutableStateOf(settings)
  /** The app whose sheet is open. */
  var app by mutableStateOf(app)
  /** The page in Settings listing the hidden apps. */
  var hiddenApps by mutableStateOf(hiddenApps)
  var step by mutableStateOf<SettingsStep?>(null)
  /** Kept while looking at the pages beyond it. */
  internal val saver = SaverSettingsView()

  /** Closes the innermost thing that is open; false when that is Apps itself. */
  fun back(): Boolean {
    when {
      app != null -> app = null
      hiddenApps -> hiddenApps = false
      step != null -> step = step?.from
      settings -> settings = false
      else -> return false
    }
    return true
  }
}

data class AppsState(
    val light: Boolean,
    /** Null until they have been looked up. */
    val apps: List<HubApp>?,
    val hidden: Set<String> = emptySet(),
    val links: List<SettingsLink> = SettingsLink.entries,
    /** Today's short weekday and date, for the Calendar tile. */
    val today: Pair<String, String>? = null,
    /** The weather now, for the Weather tile. */
    val weather: HubWeather? = null,
)

data class AppsActions(
    val onBack: () -> Unit = {},
    val onHome: () -> Unit = {},
    val onOpen: (HubApp) -> Unit = {},
    val onHide: (HubApp, Boolean) -> Unit = { _, _ -> },
    val onRemove: (HubApp) -> Unit = {},
    val onMore: () -> Unit = {},
    val onLink: (SettingsLink) -> Unit = {},
    val onCalendar: () -> Unit = {},
    val onWeather: () -> Unit = {},
    val onGlobe: () -> Unit = {},
)

/** Every app, and the one page that leads to all the settings. Stateless apart from [view]. */
@Composable
fun AppsScreen(state: AppsState, actions: AppsActions, view: AppsView = remember { AppsView() }) {
  val colours = if (state.light) HubLight else HubDark
  BoxWithConstraints(Modifier.fillMaxSize().background(colours.surface)) {
    val wide = constraints.maxWidth > constraints.maxHeight
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides colours) {
          Swap(view.settings to view.hiddenApps, { it }) { (settings, hiddenApps) ->
            if (hiddenApps) {
              Page("Hidden apps", actions, wide) { Hidden(state, actions) }
            } else if (settings) {
              Page("Settings", actions, wide) {
                Links(state.links, wide) {
                  if (it == SettingsLink.HiddenApps) view.hiddenApps = true else actions.onLink(it)
                }
              }
            } else {
              Page(
                  "Apps",
                  actions,
                  wide,
                  { Pill("Settings", HubIcon.Sliders) { view.settings = true } }) {
                    Grid(state, actions, view, wide)
                  }
            }
          }
          AppSheet(state, actions, view, wide)
        }
  }
}

@Composable
private fun Page(
    title: String,
    actions: AppsActions,
    wide: Boolean,
    button: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
  val margin = if (wide) 56.dp else 52.dp
  Column(Modifier.fillMaxSize().padding(start = margin, top = 32.dp, end = margin)) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically) {
          Navigation(actions.onBack, actions.onHome)
          Label(title, 48, 1.15f, spacing = -0.02f, modifier = Modifier.weight(1f).semantics { heading() })
          button()
        }
    val scroll = rememberScrollState()
    Column(
        Modifier.bleed(margin)
            .fillMaxSize()
            .fadingTop(scroll, 40.dp)
            .springy(Orientation.Vertical)
            .verticalScroll(scroll)
            .padding(start = margin, top = 36.dp, end = margin, bottom = 40.dp)) {
          content()
        }
  }
}

@Composable
private fun Grid(state: AppsState, actions: AppsActions, view: AppsView, wide: Boolean) {
  val apps = state.apps ?: return
  val columns = if (wide) 6 else 4
  val shown = apps.filter { it.id !in state.hidden }
  // "Get more apps" takes the last place, as the next app would.
  val tiles: List<HubApp?> = listOf(HubApp(OWN_CALENDAR, "Calendar", null), HubApp(OWN_WEATHER, "Weather", null), HubApp(OWN_GLOBE, "Snow globe", null)) + shown + null
  Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
    tiles.chunked(columns).forEach { row ->
      // Wider than its circle by this much each side, so that the circles meet the margins.
      Row(Modifier.bleed((TILE - CIRCLE) / 2).fillMaxWidth(), Arrangement.SpaceBetween) {
        row.forEach { app ->
          if (app == null) MoreApps(actions.onMore)
          else if (app.id == OWN_CALENDAR) CalendarTile(state.today, actions.onCalendar)
          else if (app.id == OWN_WEATHER) WeatherTile(state.weather, actions.onWeather)
          else if (app.id == OWN_GLOBE)
              Tile(app.name, onPress = actions.onGlobe) { HubGlyph(HubIcon.Globe, 68.dp, 1.2f, LocalHubColours.current.ink) }
          else
              AppTile(app, { view.app = app.id }) { actions.onOpen(app) }
        }
        repeat(columns - row.size) { Spacer(Modifier.width(TILE)) }
      }
    }
  }
}

/** The app's icon filling its circle, the circle its own colour; on white when it has none. */
@Composable
private fun AppTile(app: HubApp, onHold: () -> Unit, onPress: () -> Unit) {
  val icon = app.icon
  val tint =
      remember(icon) {
        icon?.let {
          val pixels = IntArray(it.width * it.height)
          it.readPixels(pixels)
          iconBackground(pixels, it.width, it.height)?.let(::Color)
        }
      }
  Tile(app.name, onHold = onHold, onPress = onPress, circle = tint ?: Color.White) {
    if (icon == null) return@Tile
    // A little inside its circle, which is the same colour, so it is never enlarged past its detail.
    if (tint != null) Image(icon, null, Modifier.size(108.dp).clip(CircleShape))
    else Image(icon, null, Modifier.size(92.dp))
  }
}

/** Every hidden app, each with a way back into Apps. */
@Composable
private fun Hidden(state: AppsState, actions: AppsActions) {
  val c = LocalHubColours.current
  val hidden = state.apps.orEmpty().filter { it.id in state.hidden }
  if (hidden.isEmpty()) {
    Label("Nothing is hidden. To hide an app, hold it in Apps.", 24, 1.4f, colour = c.inkMuted)
    return
  }
  hidden.forEach { app ->
    Row(
        Modifier.fillMaxWidth().heightIn(min = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically) {
          app.icon?.let { Image(it, null, Modifier.size(64.dp).clip(RoundedCornerShape(16.dp))) }
          Label(app.name, 26, 1.3f, FontWeight.Medium, clip = true, modifier = Modifier.weight(1f))
          Pill("Show", HubIcon.Apps) { actions.onHide(app, false) }
        }
    Line()
  }
}

private const val OWN_CALENDAR = "hub:calendar"
private const val OWN_WEATHER = "hub:weather"
private const val OWN_GLOBE = "hub:globe"

/** Today, as Home shows the date: the weekday small above a light, large number. */
@Composable
private fun CalendarTile(today: Pair<String, String>?, onPress: () -> Unit) {
  val c = LocalHubColours.current
  Tile("Calendar", onPress = onPress) {
    if (today == null) HubGlyph(HubIcon.Calendar, 56.dp, 1.4f, c.ink)
    else
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Label(today.first, 20, 1.2f, FontWeight.Medium, colour = c.accentText)
          Label(today.second, 56, 1.0f, FontWeight.Light, spacing = -0.03f)
        }
  }
}

/** The sky now, as Home's weather line draws it, over the temperature. */
@Composable
private fun WeatherTile(w: HubWeather?, onPress: () -> Unit) {
  val c = LocalHubColours.current
  Tile("Weather", onPress = onPress) {
    if (w == null) HubGlyph(HubIcon.SunCloud, 56.dp, 1.3f, c.ink)
    else
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          HubGlyph(weatherIcon(w.code, w.day), 48.dp, 1.3f, c.ink)
          Label("${w.temp}°", 34, 1.0f, FontWeight.Light, spacing = -0.03f)
        }
  }
}

private val TILE = 174.dp
private val CIRCLE = 132.dp

@Composable
private fun MoreApps(onPress: () -> Unit) =
    Tile("Get more", onPress = onPress) {
      HubGlyph(HubIcon.Plus, 60.dp, 1.4f, LocalHubColours.current.ink)
    }

@Composable
private fun Tile(
    name: String,
    strength: Float = 1f,
    onHold: (() -> Unit)? = null,
    onPress: () -> Unit,
    circle: Color = LocalHubColours.current.control,
    picture: @Composable () -> Unit,
) {
  Column(
      Modifier.width(TILE)
          .alpha(strength)
          .press(onHold = onHold, onPress = onPress)
          .semantics(mergeDescendants = true) {},
      verticalArrangement = Arrangement.spacedBy(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(CIRCLE).background(circle, CircleShape),
            contentAlignment = Alignment.Center) {
              picture()
            }
        Words(name, 24, LocalHubColours.current.ink, weight = FontWeight.Medium, align = TextAlign.Center, lines = 2)
      }
}

@Composable
private fun Links(links: List<SettingsLink>, wide: Boolean, onLink: (SettingsLink) -> Unit) {
  val columns = if (wide) 2 else 1
  links.chunked(columns).forEach { row ->
    Row(horizontalArrangement = Arrangement.spacedBy(56.dp)) {
      row.forEach { link -> Link(link, Modifier.weight(1f)) { onLink(link) } }
      repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
  }
}

@Composable
private fun Link(link: SettingsLink, modifier: Modifier, onPress: () -> Unit) {
  val c = LocalHubColours.current
  Column(
      modifier
          .press(RoundedCornerShape(12.dp), onPress = onPress)
          .semantics(mergeDescendants = true) {}) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically) {
              HubGlyph(link.icon, 40.dp, 1.5f, c.ink)
              Column(Modifier.weight(1f)) {
                Label(link.title, 26, 1.3f, FontWeight.Medium, clip = true)
                Label(link.detail, 22, 1.3f, colour = c.inkMuted, clip = true)
              }
              HubGlyph(HubIcon.Forward, 32.dp, 1.6f, c.inkMuted)
            }
        Line()
      }
}

@Composable
private fun AppSheet(state: AppsState, actions: AppsActions, view: AppsView, wide: Boolean) {
  AnimatedContent(
      state.apps?.firstOrNull { it.id == view.app },
      Modifier.fillMaxSize(),
      transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) using null },
      label = "sheet",
      contentKey = { it?.id }) { app ->
        val close = { view.app = null }
        if (app == null) Box(Modifier.fillMaxSize())
        else
            Sheet(side = wide, onClose = close) {
              Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                      Words(
                          app.name,
                          30,
                          LocalHubColours.current.ink,
                          Modifier.weight(1f).semantics { heading() },
                          FontWeight.SemiBold)
                      IconButton("Close", HubIcon.Close, 72.dp, close)
                    }
                val hidden = app.id in state.hidden
                Choice("Show in Apps", HubIcon.Apps, !hidden) { actions.onHide(app, !hidden) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                  Pill("Open", HubIcon.Forward, style = PillStyle.Primary) {
                    close()
                    actions.onOpen(app)
                  }
                  if (app.removable) {
                    Pill("Remove", HubIcon.Close) {
                      close()
                      actions.onRemove(app)
                    }
                  }
                }
              }
            }
      }
}

/** A finished timer, which rings until it is stopped. */
@Composable
internal fun TimeUp(light: Boolean, onStop: () -> Unit) {
  val colours = if (light) HubLight else HubDark
  BoxWithConstraints(Modifier.fillMaxSize().background(colours.surface), Alignment.Center) {
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f), LocalHubColours provides colours) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.breathing(true)) { HubGlyph(HubIcon.Clock, 160.dp, 1.1f, colours.accentText) }
            Label("Time’s up", 112, 1.4f, FontWeight.Light, spacing = -0.04f)
            Spacer(Modifier.height(32.dp))
            Box(
                Modifier.size(320.dp, 120.dp)
                    .background(colours.accent, CircleShape)
                    .press(CircleShape, onPress = onStop)
                    .semantics { contentDescription = "Stop the timer" },
                contentAlignment = Alignment.Center) {
                  Words("Stop", 40, colours.onAccent, weight = FontWeight.SemiBold, align = TextAlign.Center)
                }
          }
        }
  }
}

// --- the Portal's side -----------------------------------------------------------

@Composable
internal fun Apps(
    light: Boolean,
    view: AppsView,
    onHome: () -> Unit,
    onCalendar: () -> Unit = {},
    onWeather: () -> Unit = {},
    onGlobe: () -> Unit = {},
    weather: HubWeather? = null,
) {
  val context = LocalContext.current
  val back = { if (!view.back()) onHome() }
  BackHandler(onBack = back)
  val prefs = remember { context.getSharedPreferences("hub", Context.MODE_PRIVATE) }
  var hidden by remember {
    mutableStateOf(prefs.getStringSet("hidden_apps", null)?.toSet() ?: HIDDEN_AT_FIRST)
  }
  fun open(intent: Intent?) {
    if (intent == null) return
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Log.w("ImmortalHub", "could not open: ${it.javaClass.simpleName}") }
  }
  Swap(view.step, { it }, modifier = Modifier.fillMaxSize()) { step ->
    when (step) {
      SettingsStep.Screensaver ->
          SaverSettings(
              light,
              view.saver,
              back,
              onHome,
              { view.step = SettingsStep.HiddenPhotos },
              { view.step = SettingsStep.MoreSaver })
      SettingsStep.HiddenPhotos -> HiddenPage(light, back, onHome)
      SettingsStep.MoreSaver ->
          SettingsPage(light, "More options", back, onHome) { wide ->
            SpecRows(SettingsDomains.screensaver, wide, SAVER_HAS)
            SpecRows(SettingsDomains.calendar, wide, heading = "Calendar")
          }
      SettingsStep.Immortal ->
          SettingsPage(light, "Immortal settings", back, onHome) { wide ->
            ImmortalPage(wide, ::open)
          }
      null ->
  AppsScreen(
      AppsState(
          light,
          rememberApps(context),
          hidden,
          links = remember {
            SettingsLink.entries.filter { it == SettingsLink.HiddenApps || it.intent(context) != null }
          },
          today =
              java.util.Calendar.getInstance().let {
                java.text.SimpleDateFormat("EEE", java.util.Locale.UK).format(it.time) to
                    "${it.get(java.util.Calendar.DAY_OF_MONTH)}"
              },
          weather = weather),
      AppsActions(
          onBack = back,
          onHome = onHome,
          onOpen = { app ->
            open(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(app.component))
          },
          onHide = { app, hide ->
            hidden = if (hide) hidden + app.id else hidden - app.id
            prefs.edit().putStringSet("hidden_apps", hidden).apply()
          },
          // Android asks before anything goes.
          onRemove = { open(Intent(Intent.ACTION_DELETE, Uri.parse("package:${it.id}"))) },
          onMore = { open(Intent(context, StoreActivity::class.java)) },
          onCalendar = onCalendar,
          onWeather = onWeather,
          onGlobe = onGlobe,
          onLink = {
            when (it) {
              SettingsLink.Screensaver -> view.step = SettingsStep.Screensaver
              SettingsLink.Hub -> view.step = SettingsStep.Immortal
              else -> open(it.intent(context))
            }
          }),
      view)
    }
  }
}

/** What has a place of its own in the hub, or is only for the classic look. */
internal val HUB_LEAVES_OUT =
    setOf("weatherLocation", "multiRoomEnabled", "snapcastHost", "maPort", "maUsername", "maPassword")

/** Immortal's own settings, then the features that need a whole screen to set up. */
@Composable
private fun ImmortalPage(wide: Boolean, open: (Intent) -> Unit) {
  val context = LocalContext.current
  SpecRows(SettingsDomains.immortal, wide, HUB_LEAVES_OUT) {
    // Another look has another Home, so start again with that one.
    if (Skins.current(context) !== HubSkin) (context as? Activity)?.recreate()
  }
  Label(
      "Features",
      30,
      1.2f,
      FontWeight.SemiBold,
      modifier = Modifier.padding(top = 28.dp, bottom = 4.dp).semantics { heading() })
  fun go(title: String, detail: String, icon: HubIcon, screen: Class<*>): @Composable () -> Unit = {
    ValueRow(title, detail, icon) { open(Intent(context, screen)) }
  }
  Rows(
      wide,
      listOf(
          go("Chimes and spoken time", "On the hour, with quiet hours", HubIcon.Speaker, ChimeSettingsActivity::class.java),
          go("Sleep and idle", "When the screen turns off", HubIcon.Moon, SleepSettingsActivity::class.java),
          go("Wake-up light", "Brightens the screen at a set time", HubIcon.Sunrise, SunriseSettingsActivity::class.java),
          go("Phone remote", "Set things up from your phone", HubIcon.Phone, RemotePairActivity::class.java),
          go("Home Assistant", "Share this Portal’s state over MQTT", HubIcon.Home, MqttActivity::class.java),
          go("Multi-room audio", "Play along with other speakers", HubIcon.Speaker, MultiRoomActivity::class.java),
          go("Start on boot", "Apps to open when the Portal starts", HubIcon.Power, BootAppsActivity::class.java),
          go("Check this Portal", "Permissions, and how to fix them", HubIcon.Check, DeviceHealthActivity::class.java),
          go("Everything else", "Immortal’s full settings page", HubIcon.Sliders, ImmortalSettingsActivity::class.java)))
}

/** What it opens, or null when this Portal has no such thing. */
private fun SettingsLink.intent(context: Context): Intent? =
    when (this) {
      SettingsLink.Screensaver -> Intent(context, ScreensaverSettingsActivity::class.java)
      SettingsLink.WeatherPlace -> Intent(context, WeatherLocationActivity::class.java)
      SettingsLink.Hub -> Intent(context, ImmortalSettingsActivity::class.java)
      SettingsLink.Tools -> Intent(context, ToolsActivity::class.java)
      SettingsLink.Portal -> context.packageManager.getLaunchIntentForPackage(PORTAL_SETTINGS)
      SettingsLink.Android -> context.packageManager.getLaunchIntentForPackage(ANDROID_SETTINGS)
      SettingsLink.HiddenApps -> null
    }

/** Kept for the next time Apps opens, so it never starts blank. */
private var lastApps: List<HubApp>? = null

@Composable
private fun rememberApps(context: Context): List<HubApp>? {
  var changes by remember { mutableStateOf(0) }
  DisposableEffect(Unit) {
    val receiver =
        object : BroadcastReceiver() {
          override fun onReceive(c: Context, i: Intent) {
            changes++
          }
        }
    context.registerReceiver(
        receiver,
        IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
          addAction(Intent.ACTION_PACKAGE_REMOVED)
          addAction(Intent.ACTION_PACKAGE_REPLACED)
          addDataScheme("package")
        })
    onDispose { context.unregisterReceiver(receiver) }
  }
  return produceState(lastApps, changes) {
        value = withContext(Dispatchers.IO) { installedApps(context) }
        lastApps = value
      }
      .value
}

/** The icon drawn for the densest screen the app provides, so it stays sharp at the size Apps shows it. */
private fun sharpIcon(pm: android.content.pm.PackageManager, found: android.content.pm.ResolveInfo): android.graphics.drawable.Drawable {
  val a = found.activityInfo
  val res = a.iconResource.takeIf { it != 0 } ?: a.applicationInfo.icon
  return runCatching {
        pm.getResourcesForApplication(a.applicationInfo)
            .getDrawableForDensity(res, android.util.DisplayMetrics.DENSITY_XXXHIGH, null)!!
      }
      .getOrElse { found.loadIcon(pm) }
}

/**
 * The apps worth a place: not ones Meta keeps to itself, which upstream's [Curation] lists, nor the
 * ones it files under Settings, which have a page of their own.
 */
internal fun installedApps(context: Context): List<HubApp> {
  val pm = context.packageManager
  return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
      .filter {
        val pkg = it.activityInfo.packageName
        pkg != context.packageName &&
            Curation.folderFor(pkg) == null &&
            !Curation.isHidden(pkg, it.loadLabel(pm).toString())
      }
      .distinctBy { it.activityInfo.packageName }
      .mapNotNull { found ->
        runCatching {
              val a = found.activityInfo
              HubApp(
                  a.packageName,
                  Curation.displayLabel(a.packageName, found.loadLabel(pm).toString()),
                  sharpIcon(pm, found).toBitmap(256, 256).asImageBitmap(),
                  ComponentName(a.packageName, a.name),
                  a.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0)
            }
            .getOrNull()
      }
      .sortedBy { it.name.lowercase(Locale.UK) }
}
