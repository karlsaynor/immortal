/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "ImmortalHub"
private const val HOME_DIALS = 6

// --- the devices file -----------------------------------------------------------

/** One light or plug from the devices file, which is TinyTuya's devices.json. */
internal data class TuyaDevice(
    val id: String,
    val name: String,
    val key: String,
    val ip: String,
    val version: String,
    val room: String,
    val icon: HubIcon,
    /** Where it comes on Home, or 0 when it was not chosen. */
    val home: Int,
    /** What Home calls it, when its full name would not fit. */
    val shortName: String,
    val powerDp: String,
    val brightnessDp: String?,
    val brightnessRange: IntRange,
    val modeDp: String?,
    val colourDp: String?,
) {
  /** Never the key: this ends up in logs. */
  override fun toString() = "TuyaDevice($name)"

  /** What its raw answer means. Throws when the answer leaves out whether it is on. */
  fun reading(dps: Map<String, Any>): Reading {
    val on = dps[powerDp] as? Boolean ?: throw IOException("No on or off in the answer")
    // A bulb showing a colour is as bright as that colour; its white brightness means nothing.
    val level =
        if (modeDp != null && dps[modeDp] == "colour") colourLevel(dps[colourDp])
        else (dps[brightnessDp] as? Int)?.let { raw ->
          val (lo, hi) = brightnessRange.first to brightnessRange.last
          if (hi > lo) ((raw - lo) * 100f / (hi - lo)).roundToInt().coerceIn(0, 100) else null
        }
    return Reading(on, level)
  }
}

internal data class Reading(val on: Boolean, val level: Int?)

/** Bulbs describe a colour as rrggbbhhhhssvv (older) or hhhhssssvvvv with v out of 1000. */
private fun colourLevel(raw: Any?): Int? {
  val s = raw as? String ?: return null
  return when (s.length) {
    14 -> s.substring(12).toIntOrNull(16)?.let { (it * 100 / 255f).roundToInt() }
    12 -> s.substring(8).toIntOrNull(16)?.let { (it / 10f).roundToInt() }
    else -> null
  }?.coerceIn(0, 100)
}

internal fun parseDevices(json: String): List<TuyaDevice> =
    JSONArray(json).let { all -> (0 until all.length()).map { parseDevice(all.getJSONObject(it)) } }

private fun parseDevice(d: JSONObject): TuyaDevice {
  val mapping = d.optJSONObject("mapping") ?: JSONObject()
  val dps = mapping.keys().asSequence().sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }.toList()
  fun dp(vararg codes: String) = dps.firstOrNull { mapping.getJSONObject(it).optString("code") in codes }
  val brightness = dp("bright_value", "bright_value_v2")
  val range = brightness?.let { mapping.getJSONObject(it).optJSONObject("values") }
  val name = d.getString("name")
  return TuyaDevice(
      id = d.getString("id"),
      name = name,
      key = d.getString("key"),
      ip = d.optString("ip"),
      version = d.optString("version", "3.3"),
      room = d.optString("room"),
      icon = iconFor(name, d.optString("category"), d.optString("icon")),
      home = d.optInt("home", 0),
      shortName = d.optString("short_name", name),
      powerDp = dp("switch", "switch_1", "switch_led") ?: "1",
      brightnessDp = brightness,
      brightnessRange = (range?.optInt("min", 0) ?: 0)..(range?.optInt("max", 100) ?: 100),
      modeDp = dp("work_mode"),
      colourDp = dp("colour_data", "colour_data_v2"))
}

private fun iconFor(name: String, category: String, asked: String): HubIcon {
  HubIcon.entries.firstOrNull { it.name.equals(asked.replace("-", ""), true) }?.let { return it }
  fun has(vararg words: String) = words.any { name.contains(it, ignoreCase = true) }
  return when {
    has("tree", "christmas") -> HubIcon.TreeLights
    has("lamp") -> HubIcon.Lamp
    has("coffee") -> HubIcon.Coffee
    has("light", "bulb") || category == "dj" -> HubIcon.Bulb
    else -> HubIcon.Plug
  }
}

/** The devices given a "home" number in the file, in that order, or the first few if none were. */
internal fun homeDevices(all: List<TuyaDevice>): List<TuyaDevice> =
    all.filter { it.home > 0 }.sortedBy { it.home }.ifEmpty { all }.take(HOME_DIALS)

// --- talking to them --------------------------------------------------------------

internal interface TuyaLink {
  /** Switches the device if [power] is given, then returns its raw state. Blocks. */
  fun exchange(device: TuyaDevice, power: Boolean?): Map<String, Any>

  /** Listens for devices announcing where they are. Blocks for several seconds. */
  fun find(): List<Announcement>
}

/**
 * The real thing, straight to the device over Wi-Fi. The patience is deliberate: these plugs sleep
 * between beacons and have been seen taking 13 seconds to answer.
 */
internal class LanLink(
    private val port: Int = 6668,
    private val patienceMs: Long = 15_000,
    private val wifi: WifiManager? = null,
) : TuyaLink {
  override fun exchange(device: TuyaDevice, power: Boolean?): Map<String, Any> {
    if (device.ip.isBlank()) throw IOException("No address known")
    return connect(device.ip).use { first ->
      runCatching { talk(first, device, power) }
    }.getOrElse { e ->
      if (e !is IOException) throw e
      // They take one connection at a time, so a clash with the Mac or a phone is normal.
      Thread.sleep(1000)
      connect(device.ip).use { talk(it, device, power) }
    }
  }

  private fun connect(ip: String): Socket {
    val giveUp = System.nanoTime() + patienceMs * 1_000_000
    while (true) {
      val socket = Socket()
      try {
        socket.connect(InetSocketAddress(ip, port), 1500)
        socket.soTimeout = 3000
        socket.tcpNoDelay = true
        return socket
      } catch (e: IOException) {
        socket.close()
        if (System.nanoTime() > giveUp) throw e
        Thread.sleep(500)
      }
    }
  }

  private fun talk(socket: Socket, device: TuyaDevice, power: Boolean?): Map<String, Any> {
    val codec = TuyaCodec(device.id, device.key, device.version)
    val input = DataInputStream(socket.getInputStream().buffered())
    val output = socket.getOutputStream()
    if (codec.hasSession) {
      output.write(codec.startSession())
      output.write(codec.finishSession(codec.read(input)))
    }
    val state = HashMap<String, Any>()
    if (power != null) {
      output.write(codec.control(device.powerDp, power))
      codec.dps(codec.read(input))?.let(state::putAll)
    }
    output.write(codec.query(device.powerDp))
    // Updates can arrive in between; the reply to the query has everything.
    repeat(8) {
      try {
        val message = codec.read(input)
        val dps = codec.dps(message) ?: return@repeat
        state.putAll(dps)
        if (codec.isQueryReply(message)) return state
      } catch (e: TuyaCodec.NamedQueryNeeded) {
        output.write(codec.query(device.powerDp))
      } catch (e: SocketTimeoutException) {
        if (device.powerDp in state) return state
        throw e
      }
    }
    return state
  }

  override fun find(): List<Announcement> {
    val lock = wifi?.createMulticastLock("immortal-hub")?.apply { acquire() }
    val found = HashMap<String, Announcement>()
    try {
      listOf(6666, 6667)
          .map { udpPort ->
            kotlin.concurrent.thread {
              runCatching {
                    DatagramSocket(null).use { s ->
                      s.reuseAddress = true
                      s.bind(InetSocketAddress(udpPort))
                      s.soTimeout = 1000
                      val end = System.nanoTime() + LISTEN_MS * 1_000_000
                      val packet = DatagramPacket(ByteArray(2048), 2048)
                      while (System.nanoTime() < end) {
                        try {
                          s.receive(packet)
                        } catch (e: SocketTimeoutException) {
                          continue
                        }
                        val a = parseAnnouncement(packet.data.copyOf(packet.length)) ?: continue
                        // Where it came from, rather than where it says it is.
                        val from = packet.address.hostAddress ?: continue
                        synchronized(found) { found[a.id] = a.copy(ip = from) }
                      }
                    }
                  }
                  .onFailure { Log.w(TAG, "could not listen for devices: ${it.message}") }
            }
          }
          .forEach { it.join() }
    } finally {
      lock?.release()
    }
    return found.values.toList()
  }

  private companion object {
    const val LISTEN_MS = 8_000L
  }
}

// --- keeping track ------------------------------------------------------------------

/**
 * Keeps [devices] true and carries out taps. Each device is talked to on its own, one thing at a
 * time, so one that is unplugged never holds up the screen or the rest.
 */
internal class DeviceHub(
    list: List<TuyaDevice>,
    private val link: TuyaLink,
    private val scope: CoroutineScope,
    private val onMoved: (List<TuyaDevice>) -> Unit,
) {
  private class Entry(@Volatile var device: TuyaDevice) {
    val lock = Mutex()
    @Volatile var misses = 0
    @Volatile var pressed = false
  }

  private val entries = list.map(::Entry)
  private val byId = entries.associateBy { it.device.id }
  private val searching = Mutex()
  private var searchedAt: Long? = null

  private val shown =
      MutableStateFlow(list.map { HubDevice(it.id, it.shortName, it.icon, DeviceState.UNKNOWN) })
  val devices: StateFlow<List<HubDevice>> = shown.asStateFlow()

  /** Keeps checking until cancelled: often enough to notice changes made from elsewhere. */
  suspend fun watch() = coroutineScope {
    entries.forEach { e ->
      launch {
        while (true) {
          check(e)
          delay(if (e.misses > 0) RECHECK_MS else CHECK_MS)
        }
      }
    }
  }

  /** For tests, which name a device rather than give its id. */
  internal suspend fun check(name: String) = check(entries.single { it.device.name == name })

  private suspend fun check(e: Entry) =
      e.lock.withLock {
        if (e.pressed) return@withLock
        try {
          val reading = ask(e, null)
          if (!e.pressed) show(e, reading)
        } catch (failure: IOException) {
          e.misses++
          val unseen = now(e).state == DeviceState.UNKNOWN
          if (!e.pressed && (unseen || e.misses >= MISSES_ALLOWED)) offline(e, failure)
          if (e.misses == 1 || e.misses == MISSES_ALLOWED) search()
        }
      }

  fun press(idOrName: String) {
    val e = byId[idOrName] ?: entries.single { it.device.name == idOrName }
    if (e.pressed) return
    val before = now(e)
    // Something unseen is looked at, not switched: nobody can say which way it would go.
    val want =
        when (before.state) {
          DeviceState.ON -> false
          DeviceState.OFF -> true
          else -> null
        }
    e.pressed = true
    change(e) {
      it.copy(
          changing = true,
          state =
              when (want) {
                true -> DeviceState.ON
                false -> DeviceState.OFF
                null -> before.state
              })
    }
    scope.launch {
      e.lock.withLock {
        try {
          val reading =
              try {
                ask(e, want)
              } catch (failure: IOException) {
                val was = e.device.ip
                search()
                if (e.device.ip == was) throw failure
                ask(e, want)
              }
          show(e, reading)
        } catch (failure: IOException) {
          e.misses = maxOf(e.misses, 1)
          offline(e, failure)
        } finally {
          e.pressed = false
        }
      }
    }
  }

  private suspend fun ask(e: Entry, power: Boolean?): Reading =
      withContext(Dispatchers.IO) { e.device.reading(link.exchange(e.device, power)) }

  private fun show(e: Entry, r: Reading) {
    e.misses = 0
    change(e) {
      it.copy(
          state = if (r.on) DeviceState.ON else DeviceState.OFF, level = r.level, changing = false)
    }
  }

  private fun offline(e: Entry, why: IOException) {
    Log.i(TAG, "${e.device.name} is not answering: ${why.javaClass.simpleName}")
    change(e) { it.copy(state = DeviceState.OFFLINE, changing = false) }
  }

  private fun now(e: Entry) = shown.value.single { it.id == e.device.id }

  private fun change(e: Entry, how: (HubDevice) -> HubDevice) = shown.update { all ->
    all.map { if (it.id == e.device.id) how(it) else it }
  }

  /** Looks for devices whose address changed, after a router restart say. Rationed. */
  private suspend fun search() =
      searching.withLock {
        val time = System.nanoTime() / 1_000_000
        if (searchedAt?.let { time - it < SEARCH_EVERY_MS } == true) return@withLock
        val found = withContext(Dispatchers.IO) { link.find() }
        searchedAt = System.nanoTime() / 1_000_000
        var moved = false
        for (a in found) {
          val e = byId[a.id] ?: continue
          val version = a.version.ifBlank { e.device.version }
          if (a.ip == e.device.ip && version == e.device.version) continue
          e.device = e.device.copy(ip = a.ip, version = version)
          moved = true
        }
        if (moved) onMoved(entries.map { it.device })
      }

  private companion object {
    const val CHECK_MS = 30_000L
    const val RECHECK_MS = 10_000L
    const val MISSES_ALLOWED = 3
    const val SEARCH_EVERY_MS = 60_000L
  }
}

// --- where the file lives -------------------------------------------------------------

/**
 * Holds the one [DeviceHub]. The devices file carries the keys to people's homes, so once pushed
 * over adb it is moved out of shared storage into private storage that backups leave out.
 */
internal object HubDevices {
  const val FILE = "hub-devices.json"
  private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
  @Volatile private var hub: DeviceHub? = null

  /** The hub if it is already open, to show at once. */
  val current: DeviceHub?
    get() = hub

  @Synchronized
  fun open(context: Context): DeviceHub? {
    val private = File(context.noBackupFilesDir, FILE)
    val pushed = File(context.getExternalFilesDir(null), FILE)
    if (take(pushed, private)) hub = null
    hub?.let { return it }
    if (!private.exists()) return null
    val json = private.readText()
    val all = parseDevices(json)
    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    return DeviceHub(homeDevices(all), LanLink(wifi = wifi), scope) { moved ->
          private.write(withAddresses(private.readText(), moved))
        }
        .also { hub = it }
  }

  /** Moves a newly pushed file in, if it is there and makes sense. */
  internal fun take(pushed: File, private: File): Boolean {
    if (!pushed.exists()) return false
    return runCatching {
          val json = pushed.readText()
          parseDevices(json)
          private.write(json)
          pushed.delete()
        }
        .onFailure { Log.w(TAG, "the devices file could not be used: ${it.javaClass.simpleName}") }
        .isSuccess
  }

  private fun File.write(text: String) {
    val part = File(path + ".part")
    part.writeText(text)
    if (!part.renameTo(this)) throw IOException("Could not save $name")
  }

  internal fun withAddresses(json: String, moved: List<TuyaDevice>): String {
    val all = JSONArray(json)
    val byId = moved.associateBy { it.id }
    for (i in 0 until all.length()) {
      val d = all.getJSONObject(i)
      byId[d.getString("id")]?.let { d.put("ip", it.ip).put("version", it.version) }
    }
    return all.toString()
  }
}
