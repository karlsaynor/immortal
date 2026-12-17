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
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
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
import com.immortal.launcher.TimerStore
import com.immortal.launcher.Weather
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val WEATHER_EVERY_MS = 15 * 60_000L
private const val WEATHER_RETRY_MS = 60_000L
private const val RING_EVERY_MS = 5_000L

/** Outlives the screen, so coming back to Home never starts from blank. */
internal object HubCache {
  var weather: HubWeather? = null
  var player: HubPlayer? = null
}

/**
 * The hub in front of Immortal's own launcher. Home is [HubScreen]; "Apps" opens [apps], which is
 * upstream's grid unchanged, and [showApps] is cleared by the Home button or Back.
 */
@Composable
fun HubHome(showApps: MutableState<Boolean>, onCall: () -> Unit, apps: @Composable () -> Unit) {
  val context = LocalContext.current
  // Only upstream's grid can silence a ringing timer, so it takes over until that is done.
  val ringing by
      produceState(TimerStore.load(context).ringing) {
        val listener = { value = TimerStore.load(context).ringing }
        TimerStore.addListener(listener)
        awaitDispose { TimerStore.removeListener(listener) }
      }
  if (showApps.value || ringing) {
    BackHandler { showApps.value = false }
    Column(Modifier.fillMaxSize().background(HubDark.surface)) {
      Box(Modifier.weight(1f)) { apps() }
      if (!ringing) {
        CompositionLocalProvider(LocalHubColours provides HubDark) {
          Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), Alignment.Center) {
            Pill("Home", HubIcon.Home) { showApps.value = false }
          }
        }
      }
    }
    return
  }

  val now by rememberMinute(context)
  val weather by rememberWeather(context)
  val hub = rememberDevices(context)
  val devices = hub.value?.devices?.collectAsState()?.value
  val minute = minuteOfDay(now)
  HubScreen(
      HubState(
          clock = clockText(now),
          light = isLight(minute, weather?.sunrise ?: 7 * 60, weather?.sunset ?: 19 * 60),
          weather = weather?.takeIf { it.isFresh(now) },
          player = rememberPlayer(context),
          devices = if (hub.looked) devices.orEmpty() else devices),
      HubActions(
          onCall = onCall,
          onApps = { showApps.value = true },
          onDevice = { hub.value?.press(it.id) },
          onPlayPause = NowPlayingHub::playPause,
          onPrevious = NowPlayingHub::previous,
          onNext = NowPlayingHub::next))
}

private class DevicesView(val value: DeviceHub?, val looked: Boolean)

/** The lights and plugs, kept up to date only while Home is the screen in use. */
@Composable
private fun rememberDevices(context: Context): DevicesView {
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  var view by remember { mutableStateOf(DevicesView(HubDevices.current, false)) }
  LaunchedEffect(lifecycle) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      val hub =
          withContext(Dispatchers.IO) {
            runCatching { HubDevices.open(context) }
                .onFailure { Log.w("ImmortalHub", "no devices: ${it.javaClass.simpleName}") }
                .getOrNull()
          }
      view = DevicesView(hub, true)
      hub?.watch()
    }
  }
  return view
}

/** The time, redrawn on the system's own minute tick and whenever the clock is changed. */
@Composable
private fun rememberMinute(context: Context) =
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
private fun rememberWeather(context: Context) =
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
private fun rememberPlayer(context: Context): PlayerView? {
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
