/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.immortal.launcher.PhotoFramePreviewActivity
import java.util.Calendar
import com.immortal.launcher.SleepScheduler
import com.immortal.launcher.ScreensaverConfig
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.immortal.launcher.MediaArt
import com.immortal.launcher.NowPlayingHub
import com.immortal.launcher.TimerAlarm
import com.immortal.launcher.TimerStore
import com.immortal.launcher.Weather
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WEATHER_EVERY_MS = 15 * 60_000L
private const val WEATHER_RETRY_MS = 60_000L
private const val RING_EVERY_MS = 5_000L
private const val NETWORK_EVERY_MS = 5_000L
private const val SEEN_HOUSE = "seen_house"

/** Outlives the screen, so coming back to Home never starts from blank. */
internal object HubCache {
  var weather: HubWeather? = null
  var player: HubPlayer? = null

  /** Whether Home would be light just now. */
  fun light(now: Long = System.currentTimeMillis()) =
      isLight(minuteOfDay(now), weather?.sunrise ?: 7 * 60, weather?.sunset ?: 19 * 60)
}

/** The way to Meta's Home for calls: to look at it, to ring someone, or to find the favourites. */
interface Caller {
  fun open()

  fun ring(person: HubPerson, way: CallWay, light: Boolean)

  fun findPeople(light: Boolean)
}

private sealed interface Showing {
  class Apps(val view: AppsView) : Showing

  object TimeUp : Showing

  object Home : Showing

  object Forecast : Showing

  object Month : Showing

  object Globe : Showing

  object Fireworks : Showing

  class AllDevices(val view: HouseView) : Showing
}

/**
 * The hub in front of Immortal's own launcher. Home is [HubScreen]; [apps] holds the open [AppsScreen],
 * [house] holds the open [HouseScreen] and [forecast] is whether the
 * [WeatherScreen] is. [calling] is who to ask about calling. The Home button clears them all.
 */
@Composable
fun HubHome(
    apps: MutableState<AppsView?>,
    house: MutableState<HouseView?> = remember { mutableStateOf(null) },
    forecast: MutableState<Boolean> = remember { mutableStateOf(false) },
    month: MutableState<Boolean> = remember { mutableStateOf(false) },
    calling: MutableState<HubPerson?> = remember { mutableStateOf(null) },
    onCall: () -> Unit = {},
    caller: Caller? = null,
    globe: MutableState<Boolean> = remember { mutableStateOf(false) },
    fireworks: MutableState<Boolean> = remember { mutableStateOf(false) },
) {
  val context = LocalContext.current
  val ringing by
      produceState(TimerStore.load(context).ringing) {
        val listener = { value = TimerStore.load(context).ringing }
        TimerStore.addListener(listener)
        awaitDispose { TimerStore.removeListener(listener) }
      }
  val now by rememberMinute(context)
  val weather by rememberWeather(context)
  val hub = rememberDevices(context)
  val devices = hub.value?.devices?.collectAsState()?.value
  val light = isLight(minuteOfDay(now), weather?.sunrise ?: 7 * 60, weather?.sunset ?: 19 * 60)
  val fresh = weather?.takeIf { it.isFresh(now) }
  val showing =
      when {
        ringing -> Showing.TimeUp
        apps.value != null -> Showing.Apps(apps.value!!)
        house.value != null -> Showing.AllDevices(house.value!!)
        forecast.value -> Showing.Forecast
        month.value -> Showing.Month
        globe.value -> Showing.Globe
        fireworks.value -> Showing.Fireworks
        else -> Showing.Home
      }
  AnimatedContent(
      showing,
      Modifier.fillMaxSize().background(if (light) HubLight.surface else HubDark.surface),
      transitionSpec = {
        // Going in, the new screen comes forward; coming back, it recedes to show Home again.
        val inwards = targetState != Showing.Home
        (fadeIn(tween(240)) + scaleIn(tween(300), if (inwards) 0.94f else 1.04f)) togetherWith
            (fadeOut(tween(200)) + scaleOut(tween(300), if (inwards) 1.04f else 0.94f)) using null
      },
      label = "screen",
      contentKey = { it.javaClass }) { screen ->
        when (screen) {
          Showing.TimeUp -> TimeUp(light) { TimerStore.stopRinging(context); TimerAlarm.stop(context) }
          is Showing.Apps ->
              Apps(
                  light,
                  screen.view,
                  { apps.value = null },
                  onCalendar = {
                    apps.value = null
                    month.value = true
                  },
                  onWeather = {
                    apps.value = null
                    forecast.value = true
                  },
                  onGlobe = {
                    apps.value = null
                    globe.value = true
                  },
                  weather = fresh)
          is Showing.AllDevices -> House(screen.view, hub, devices, light) { house.value = null }
          Showing.Forecast -> {
            BackHandler { forecast.value = false }
            WeatherScreen(light, fresh, remember { Weather.cachedCity(context) }) {
              forecast.value = false
            }
          }
          Showing.Month -> {
            BackHandler { month.value = false }
            MonthHome(light) { month.value = false }
          }
          Showing.Globe -> {
            BackHandler { globe.value = false }
            SnowGlobe(
                GlobeState(
                    devices.orEmpty(),
                    minuteOfDay(now),
                    weather?.sunrise ?: 7 * 60,
                    weather?.sunset ?: 19 * 60,
                    falling(fresh?.code),
                    rememberPlayer(context)?.playing == true),
                onDevice = { hub.value?.press(it.id) }) {
                  globe.value = false
                }
          }
          Showing.Fireworks -> {
            BackHandler { fireworks.value = false }
            Fireworks({ fireworks.value = false })
          }
          Showing.Home -> {
            // Spotify back after the launcher restarts or when it falls quiet, so the player can show what plays anywhere.
            val homeLifecycle = LocalLifecycleOwner.current.lifecycle
            DisposableEffect(Unit) {
              val here = java.util.concurrent.atomic.AtomicBoolean(true)
              SpotifyWaker.onHomeShown(context) {
                here.get() && calling.value == null &&
                    homeLifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
              }
              onDispose { here.set(false) }
            }
            val people = caller?.let { Calls.favourites(context).collectAsState().value }
            BackHandler(calling.value != null) { calling.value = null }
            HubScreen(
                HubState(
                    clock = clockText(now),
                    light = light,
                    weather = fresh,
                    player = rememberPlayer(context),
                    devices = (if (hub.looked) devices.orEmpty() else devices)?.let(::onHome),
                    house = devices?.ifEmpty { null }?.let(::devicesSummary),
                    people = people?.let(::people),
                    meeting = remember { Meetings.latest(context) }.collectAsState().value?.service,
                    calling = calling.value),
                HubActions(
                    onCall = { caller?.open() ?: onCall() },
                    onPerson = { calling.value = it },
                    onRing = { person, way ->
                      calling.value = null
                      caller?.ring(person, way, light)
                    },
                    onNotRinging = { calling.value = null },
                    onFindPeople = { caller?.findPeople(light) },
                    onMeeting = { Meetings.open(context) },
                    onWeather = { forecast.value = true },
                    onCalendar = { month.value = true },
                    onSecret = { fireworks.value = true },
                    onApps = { apps.value = AppsView() },
                    onNight = {
                      val hours = ScreensaverConfig.load(context)
                      val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
                      context.startActivity(
                          Intent(context, PhotoFramePreviewActivity::class.java)
                              .putExtra(PhotoFramePreviewActivity.EXTRA_NIGHT, moonShowsNight(hours, now)))
                    },
                    onDevice = { hub.value?.press(it.id) },
                    onDeviceHeld = { house.value = HouseView(device = it.id) },
                    onHouse = { house.value = HouseView() },
                    onPlayPause = NowPlayingHub::playPause,
                    onPrevious = NowPlayingHub::previous,
                    onNext = NowPlayingHub::next))
          }
        }
      }
}

@Composable
private fun House(
    view: HouseView,
    hub: DevicesView,
    devices: List<HubDevice>?,
    light: Boolean,
    onClose: () -> Unit,
) {
  val context = LocalContext.current
  val seen = remember { context.getSharedPreferences("hub", Context.MODE_PRIVATE) }
  var firstTime by remember { mutableStateOf(!seen.getBoolean(SEEN_HOUSE, false)) }
  val gotIt = {
    seen.edit().putBoolean(SEEN_HOUSE, true).apply()
    firstTime = false
  }
  var looks by remember { mutableStateOf(0) }
  val network by
      produceState(true, looks) {
        while (true) {
          value = withContext(Dispatchers.IO) { onNetwork() }
          delay(NETWORK_EVERY_MS)
        }
      }
  BackHandler { if (!view.back()) onClose() }
  HouseScreen(
      HouseState(
          light = light,
          devices = if (hub.looked) devices.orEmpty() else devices,
          network = network,
          sync = hub.value?.sync?.collectAsState()?.value,
          firstTime = firstTime),
      HouseActions(
          onBack = onClose,
          onDevice = { hub.value?.press(it.id) },
          onLevel = { d, level -> hub.value?.adjust(d.id, level = level) },
          onColour = { d, colour -> hub.value?.adjust(d.id, colour = colour) },
          onHome = { d, yes -> hub.value?.showOnHome(d.id, yes) },
          onStaysOn = { d, yes -> hub.value?.staysOn(d.id, yes) },
          onAllOff = { hub.value?.allOff(it) },
          onSync = { hub.value?.syncNow() },
          onTryAgain = { looks++ },
          onGotIt = gotIt),
      view)
}

/** Whether there is a home network to talk to devices on, with or without the internet. */
private fun onNetwork(): Boolean =
    runCatching {
          NetworkInterface.getNetworkInterfaces().asSequence().any { n ->
            n.isUp && !n.isLoopback && n.inetAddresses.asSequence().any { it.isSiteLocalAddress }
          }
        }
        .getOrDefault(true)

private class DevicesView(val value: DeviceHub?, val looked: Boolean)

/** The lights and plugs, kept up to date only while Home is the screen in use. */
@Composable
private fun rememberDevices(context: Context): DevicesView {
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  var view by remember { mutableStateOf(DevicesView(HubDevices.current, false)) }
  LaunchedEffect(lifecycle) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      while (true) {
        val hub =
            withContext(Dispatchers.IO) {
              runCatching { HubDevices.open(context) }
                  .onFailure { Log.w("ImmortalHub", "no devices: ${it.javaClass.simpleName}") }
                  .getOrNull()
            }
        view = DevicesView(hub, true)
        if (hub == null) break
        // A device set up in the phone app since: open the list again to bring it in.
        coroutineScope {
          val watching = launch { hub.watch() }
          hub.outOfDate.first { it }
          watching.cancel()
        }
      }
    }
  }
  return view
}

/** The time, redrawn on the system's own minute tick and whenever the clock is changed. */
@Composable
internal fun rememberMinute(context: Context) =
    produceState(System.currentTimeMillis()) {
      val receiver =
          object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
              value = System.currentTimeMillis()
            }
          }
      context.registerReceiver(
          receiver,
          IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
          })
      awaitDispose { context.unregisterReceiver(receiver) }
    }

@Composable
internal fun rememberWeather(context: Context) =
    produceState(HubCache.weather) {
      while (true) {
        val age = System.currentTimeMillis() - (HubCache.weather?.fetchedAt ?: 0)
        if (age in 0 until WEATHER_EVERY_MS) {
          delay(WEATHER_EVERY_MS - age)
          continue
        }
        val fetched = withContext(Dispatchers.IO) { fetchWeather(context) }
        if (fetched == null) {
          delay(WEATHER_RETRY_MS)
        } else {
          HubCache.weather = fetched
          value = fetched
        }
      }
    }

private fun fetchWeather(context: Context): HubWeather? =
    runCatching {
          val (lat, lon) = Weather.coordinates(context) ?: return null
          val c = URL(weatherUrl(lat, lon)).openConnection() as HttpURLConnection
          c.connectTimeout = 8000
          c.readTimeout = 8000
          val json = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
          parseWeather(json, System.currentTimeMillis())
        }
        .onFailure { Log.w("ImmortalHub", "weather fetch failed: ${it.javaClass.simpleName}") }
        .getOrNull()

@Composable
internal fun rememberPlayer(context: Context): PlayerView? {
  var player by remember { mutableStateOf(HubCache.player) }
  DisposableEffect(Unit) {
    val main = Handler(Looper.getMainLooper())
    val listener =
        NowPlayingHub.Listener { track ->
          val at = SystemClock.elapsedRealtime()
          main.post {
            // Subscribing replays the current track; keep what we knew about when it started.
            if (track !== HubCache.player?.track) {
              HubCache.player = playerAfter(HubCache.player, track, at)
            }
            player = HubCache.player
          }
        }
    NowPlayingHub.addListener(listener)
    onDispose { NowPlayingHub.removeListener(listener) }
  }
  val p = player ?: return null
  var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
  LaunchedEffect(p) {
    while (true) {
      now = SystemClock.elapsedRealtime()
      delay(RING_EVERY_MS)
    }
  }
  val track = p.track
  val art by
      produceState<Bitmap?>(track.artBitmap, track.artBitmap, track.artUrl) {
        value =
            track.artBitmap
                ?: track.artUrl
                    .takeIf { it.isNotBlank() }
                    ?.let { withContext(Dispatchers.IO) { MediaArt.resolveUri(context, it) } }
      }
  val app =
      remember(track.source) {
        // Our own multi-room relay is not an app anyone would recognise.
        if (track.source == context.packageName) null
        else
            runCatching {
                  val pm = context.packageManager
                  pm.getApplicationLabel(pm.getApplicationInfo(track.source, 0)).toString()
                }
                .getOrNull()
      }
  if (!p.visibleAt(now)) return null
  return PlayerView(
      title = track.title,
      artist = track.artist,
      source = playerSource(p.playing, app),
      playing = p.playing,
      progress = p.progressAt(now),
      art = remember(art) { art?.asImageBitmap() })
}

/**
 * The moon on Home: the red night clock within the night hours set in the screensaver settings,
 * whether or not they are switched on, and the screensaver outside them.
 */
internal fun moonShowsNight(hours: ScreensaverConfig.Settings, minuteOfDay: Int): Boolean =
    SleepScheduler.inWindow(minuteOfDay, hours.overnightStartMin, hours.overnightEndMin)
