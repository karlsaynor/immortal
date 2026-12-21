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
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "ImmortalHub"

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
    /** Where it comes on Home, or 0 to come after those with a place. */
    val home: Int,
    val hidden: Boolean,
    val staysOn: Boolean,
    /** What Home calls it, when its full name would not fit. */
    val shortName: String,
    val powerDp: String,
    val brightnessDp: String?,
    val brightnessRange: IntRange,
    val modeDp: String?,
    val colourDp: String?,
    val warmthDp: String?,
    val warmthRange: IntRange,
    /** Newer bulbs write colours another way. */
    val newColours: Boolean,
    /** What the Tuya account calls each of its numbered values. */
    val codes: Map<String, String>,
) {
  val canColour = modeDp != null && colourDp != null

  /** Never the key: this ends up in logs. */
  override fun toString() = "TuyaDevice($name)"

  /** What its raw answer means. Throws when the answer leaves out whether it is on. */
  fun reading(dps: Map<String, Any>): Reading {
    val on = dps[powerDp] as? Boolean ?: throw IOException("No on or off in the answer")
    val showing = shownColour(dps)
    // A bulb showing a colour is as bright as that colour; its white brightness means nothing.
    val level =
        if (inColour(dps)) showing?.level else (dps[brightnessDp] as? Int)?.let(brightnessRange::percentAt)
    val colour =
        when {
          !canColour -> null
          inColour(dps) ->
              showing?.let { HubColour.entries.firstOrNull { c -> it.looksLike(LightColour.of(c.rgb, 100)) } }
          else ->
              (dps[warmthDp] as? Int)?.let(warmthRange::percentAt)?.let { now ->
                HubColour.entries.firstOrNull { it.warmth != null && abs(it.warmth - now) <= 15 }
              }
        }
    return Reading(on, level, colour)
  }

  /** Raw values from the Tuya account, turned into what the device itself would have said. */
  fun fromCodes(values: Map<String, Any>): Map<String, Any> =
      codes
          .mapNotNull { (dp, code) ->
            val value = values[code] ?: return@mapNotNull null
            val own = if (dp == colourDp) LightColour.fromAccount(value.toString(), newColours) else value
            own?.let { dp to it }
          }
          .toMap()

  fun toCodes(values: Map<String, Any>): Map<String, Any> =
      values.entries.associate { (dp, value) ->
        val code = codes[dp] ?: throw IOException("Tuya has no name for value $dp")
        code to (if (dp == colourDp) LightColour.parse(value as String)!!.forAccount(newColours) else value)
      }

  private fun inColour(dps: Map<String, Any>) = modeDp != null && dps[modeDp] == "colour"

  private fun shownColour(dps: Map<String, Any>) = (dps[colourDp] as? String)?.let(LightColour::parse)

  /** What to send to bring about [change], given the state [now] that it was last seen in. */
  fun values(change: Change, now: Map<String, Any>): Map<String, Any> {
    change.power?.let { return mapOf(powerDp to it) }
    if (change == Change()) return emptyMap()
    val out = linkedMapOf<String, Any>(powerDp to true)
    val colour = change.colour?.takeIf { canColour }
    val level = (change.level ?: runCatching { reading(now).level }.getOrNull() ?: 100).coerceIn(1, 100)
    val bright = brightnessDp?.let { it to brightnessRange.valueAt(level) }
    when {
      // The bulb's own whites are far better than white mixed from colours.
      colour?.warmth != null && warmthDp != null -> {
        out[modeDp!!] = "white"
        out[warmthDp] = warmthRange.valueAt(colour.warmth)
        bright?.let { out += it }
      }
      colour != null -> {
        out[modeDp!!] = "colour"
        out[colourDp!!] = LightColour.of(colour.rgb, level).text(newColours)
      }
      change.level == null -> {}
      inColour(now) -> {
        val showing = shownColour(now)
        if (showing != null) {
          out[colourDp!!] =
              showing.copy(level = level).text((now[colourDp] as String).length == NEW_COLOUR_LENGTH)
        }
      }
      else -> bright?.let { out += it }
    }
    return out
  }
}

private fun IntRange.percentAt(raw: Int): Int? =
    if (last > first) ((raw - first) * 100f / (last - first)).roundToInt().coerceIn(0, 100) else null

private fun IntRange.valueAt(percent: Int) = (first + percent / 100f * (last - first)).roundToInt()

/** Something to bring about. Empty just has a look. Dimming or colouring a light turns it on. */
internal data class Change(
    val power: Boolean? = null,
    val level: Int? = null,
    val colour: HubColour? = null,
)

internal data class Reading(val on: Boolean, val level: Int?, val colour: HubColour? = null)

private const val NEW_COLOUR_LENGTH = 12

/**
 * A colour as bulbs describe one: rrggbbhhhhssvv on older ones, with s and v out of 255, or
 * hhhhssssvvvv with them out of 1000. [level] is v as a percentage.
 */
private data class LightColour(val hue: Int, val saturation: Float, val level: Int) {
  fun looksLike(other: LightColour) =
      abs((hue - other.hue + 540) % 360 - 180) <= 12 && abs(saturation - other.saturation) <= 0.1f

  fun text(new: Boolean): String {
    val v = level / 100f
    if (new) return "%04x%04x%04x".format(hue, (saturation * 1000).roundToInt(), level * 10)
    fun part(n: Int): Int { // the usual conversion from hue, saturation and value
      val k = (n + hue / 60f) % 6
      return ((v - v * saturation * minOf(k, 4 - k, 1f).coerceAtLeast(0f)) * 255).roundToInt()
    }
    return "%02x%02x%02x%04x%02x%02x"
        .format(part(5), part(3), part(1), hue, (saturation * 255).roundToInt(), (v * 255).roundToInt())
  }

  fun forAccount(new: Boolean): JSONObject {
    val full = if (new) 1000 else 255
    return JSONObject()
        .put("h", hue)
        .put("s", (saturation * full).roundToInt())
        .put("v", (level / 100f * full).roundToInt())
  }

  companion object {
    fun fromAccount(json: String, new: Boolean): String? =
        runCatching {
              val full = if (new) 1000f else 255f
              val c = JSONObject(json)
              LightColour(
                      c.getDouble("h").roundToInt(),
                      c.getDouble("s").toFloat() / full,
                      (c.getDouble("v") * 100 / full).roundToInt())
                  .text(new)
            }
            .getOrNull()

    fun parse(s: String): LightColour? {
      fun at(from: Int, to: Int) = s.substring(from, to).toInt(16)
      return runCatching {
            when (s.length) {
              14 -> LightColour(at(6, 10), at(10, 12) / 255f, (at(12, 14) * 100 / 255f).roundToInt())
              NEW_COLOUR_LENGTH ->
                  LightColour(at(0, 4), at(4, 8) / 1000f, (at(8, 12) / 10f).roundToInt())
              else -> null
            }
          }
          .getOrNull()
          ?.let { it.copy(level = it.level.coerceIn(0, 100)) }
    }

    fun of(rgb: Int, level: Int): LightColour {
      val (r, g, b) = listOf(16, 8, 0).map { (rgb shr it) and 0xFF }
      val high = maxOf(r, g, b)
      val spread = (high - minOf(r, g, b)).toFloat()
      val sixths =
          when {
            spread == 0f -> 0f
            high == r -> (g - b) / spread
            high == g -> 2 + (b - r) / spread
            else -> 4 + (r - g) / spread
          }
      return LightColour(
          ((sixths * 60).roundToInt() + 360) % 360, if (high == 0) 0f else spread / high, level)
    }
  }
}

internal fun parseDevices(json: String): List<TuyaDevice> =
    JSONArray(json).let { all -> (0 until all.length()).map { parseDevice(all.getJSONObject(it)) } }

private fun parseDevice(d: JSONObject): TuyaDevice {
  val mapping = d.optJSONObject("mapping") ?: JSONObject()
  val dps = mapping.keys().asSequence().sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }.toList()
  fun dp(vararg codes: String) = dps.firstOrNull { mapping.getJSONObject(it).optString("code") in codes }
  val brightness = dp("bright_value", "bright_value_v2")
  val warmth = dp("temp_value", "temp_value_v2")
  val colour = dp("colour_data", "colour_data_v2")
  fun range(dp: String?): IntRange {
    val values = dp?.let { mapping.getJSONObject(it).optJSONObject("values") }
    return (values?.optInt("min", 0) ?: 0)..(values?.optInt("max", 100) ?: 100)
  }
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
      hidden = d.optBoolean(HIDDEN),
      staysOn = d.optBoolean(STAYS_ON),
      shortName = d.optString("short_name", name),
      powerDp = dp("switch", "switch_1", "switch_led") ?: "1",
      brightnessDp = brightness,
      brightnessRange = range(brightness),
      modeDp = dp("work_mode"),
      colourDp = colour,
      warmthDp = warmth,
      warmthRange = range(warmth),
      newColours = colour != null && mapping.getJSONObject(colour).optString("code") == "colour_data_v2",
      codes = dps.associateWith { mapping.getJSONObject(it).optString("code") })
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

/** Choices made on the Portal, kept in the devices file under these names. */
private const val HIDDEN = "hidden"
private const val STAYS_ON = "stays_on"

// --- talking to them --------------------------------------------------------------

/** The device is there but its answer made no sense, or it gave none: most often its key changed. */
internal class NotUnderstood(cause: IOException) : IOException(cause.message, cause)

internal interface TuyaLink {
  /**
   * Sends the device any [values] to take on, then returns its raw state. Blocks. Throws
   * [NotUnderstood] when the device was reached but could not be talked to.
   */
  fun exchange(device: TuyaDevice, values: Map<String, Any>): Map<String, Any>

  /** Listens for devices announcing where they are. Blocks for several seconds. */
  fun find(): List<Announcement>

  /** Whether this device is being controlled the long way round, through the internet. */
  fun away(id: String): Boolean = false

  /** Someone is waiting for this device, so any rationing is to be put aside. */
  fun lookAgain(id: String) {}
}

/** The way to a device through the Tuya account. Both block. */
internal interface Internet {
  fun read(device: TuyaDevice): Map<String, Any>

  fun write(device: TuyaDevice, values: Map<String, Any>)
}

/**
 * Goes through the [internet] to a device that cannot be reached over Wi-Fi, for as long as that
 * lasts. Some plugs stop hearing some of the things on their network while staying online.
 *
 * Tuya allows an account only so many requests a month, so what it said last is made to do for a
 * while. [near] has a quick look at whether the device can be reached over Wi-Fi again.
 */
internal class BackupLink(
    private val wifi: TuyaLink,
    private val internet: Internet,
    private val near: (TuyaDevice) -> Boolean,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : TuyaLink by wifi {
  private class Route {
    @Volatile var away = false
    @Volatile var nearAt = 0L
    /** When to ask the account again, or null for at once. */
    @Volatile var readAt: Long? = null
    @Volatile var last: Map<String, Any>? = null
  }

  private val routes = ConcurrentHashMap<String, Route>()

  override fun away(id: String) = routes[id]?.away == true

  override fun lookAgain(id: String) {
    routes[id]?.run {
      nearAt = 0
      readAt = null
    }
  }

  override fun exchange(device: TuyaDevice, values: Map<String, Any>): Map<String, Any> {
    val route = routes.getOrPut(device.id) { Route() }
    if (route.away) {
      // A tap goes the way that is known to work, rather than wait to find out.
      val back = values.isEmpty() && clock() >= route.nearAt && near(device)
      if (!back) {
        if (clock() >= route.nearAt) route.nearAt = clock() + NEAR_EVERY_MS
        return try {
          around(route, device, values)
        } catch (e: IOException) {
          route.away = false
          throw e
        }
      }
      route.away = false
    }
    return try {
      wifi.exchange(device, values)
    } catch (e: NotUnderstood) {
      throw e // it is in reach, and has a new key
    } catch (e: IOException) {
      try {
        around(route, device, values)
      } catch (worse: IOException) {
        throw e
      }
          .also {
            route.away = true
            route.nearAt = clock() + NEAR_EVERY_MS
          }
    }
  }

  private fun around(route: Route, device: TuyaDevice, values: Map<String, Any>): Map<String, Any> {
    if (values.isNotEmpty()) {
      internet.write(device, values)
      route.readAt = clock() + CONFIRM_MS
      return (route.last.orEmpty() + values).also { route.last = it }
    }
    if (route.readAt?.let { clock() < it } != true) {
      route.readAt = clock() + READ_EVERY_MS
      route.last = null
      route.last = internet.read(device)
    }
    return route.last ?: throw IOException("Tuya could not reach it either")
  }

  private companion object {
    const val NEAR_EVERY_MS = 5 * 60_000L
    const val READ_EVERY_MS = 10 * 60_000L
    const val CONFIRM_MS = 30_000L
  }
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
  override fun exchange(device: TuyaDevice, values: Map<String, Any>): Map<String, Any> {
    if (device.ip.isBlank()) throw IOException("No address known")
    return connect(device.ip).use { first ->
      runCatching { talk(first, device, values) }
    }.getOrElse { e ->
      if (e !is IOException) throw e
      // They take one connection at a time, so a clash with the Mac or a phone is normal.
      Thread.sleep(1000)
      connect(device.ip).use {
        try {
          talk(it, device, values)
        } catch (e: IOException) {
          throw NotUnderstood(e)
        }
      }
    }
  }

  /** Whether it answers the door, without the usual patience. */
  fun near(device: TuyaDevice): Boolean =
      runCatching { Socket().use { it.connect(InetSocketAddress(device.ip, port), 1500) } }.isSuccess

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

  private fun talk(socket: Socket, device: TuyaDevice, values: Map<String, Any>): Map<String, Any> {
    val codec = TuyaCodec(device.id, device.key, device.version)
    val input = DataInputStream(socket.getInputStream().buffered())
    val output = socket.getOutputStream()
    if (codec.hasSession) {
      output.write(codec.startSession())
      output.write(codec.finishSession(codec.read(input)))
    }
    val state = HashMap<String, Any>()
    if (values.isNotEmpty()) {
      output.write(codec.control(values))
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
 *
 * [refresh] brings the whole list up to date from the Tuya account, or is null without one. It is
 * used now and then, and at once when a device stops making sense, since a plug that is set up again
 * in the phone app gets a new key. [onChoice] saves what is chosen about a device on the Portal.
 */
internal class DeviceHub(
    list: List<TuyaDevice>,
    private val link: TuyaLink,
    private val scope: CoroutineScope,
    private val refresh: (() -> List<TuyaDevice>)? = null,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val onChoice: (id: String, what: String, yes: Boolean) -> Unit = { _, _, _ -> },
    private val onMoved: (List<TuyaDevice>) -> Unit,
) {
  private class Entry(@Volatile var device: TuyaDevice) {
    val lock = Mutex()
    @Volatile var misses = 0
    @Volatile var pressed = false
    /** Deleted in the phone app. */
    @Volatile var gone = false
    /** How often the account has been asked on its behalf since it last made sense. */
    @Volatile var asked = 0
    /** Everything it has said about itself so far. */
    @Volatile var last: Map<String, Any> = emptyMap()
    /** What to do once the message being sent has been answered. Guarded by this entry. */
    var next: Change? = null
  }

  private val entries = list.map(::Entry)
  private val byId = entries.associateBy { it.device.id }
  private val searching = Mutex()
  private var searchedAt: Long? = null
  private val syncing = Mutex()
  private var syncedAt: Long? = null
  @Volatile private var syncDue: Long? = null

  private val shown =
      MutableStateFlow(
          list.map {
            HubDevice(
                it.id,
                it.shortName,
                it.icon,
                DeviceState.UNKNOWN,
                fullName = it.name,
                room = it.room,
                canDim = it.brightnessDp != null,
                canColour = it.canColour,
                home = it.home,
                hidden = it.hidden,
                staysOn = it.staysOn)
          })
  val devices: StateFlow<List<HubDevice>> = shown.asStateFlow()

  private val stale = MutableStateFlow(false)
  /** True once the account has devices this hub was not opened with, so it should be opened again. */
  val outOfDate: StateFlow<Boolean> = stale.asStateFlow()

  private val syncShown = MutableStateFlow<SyncState?>(SyncState.Ready.takeIf { refresh != null })
  /** How syncing by hand is going, or null without an account to sync with. */
  val sync: StateFlow<SyncState?> = syncShown.asStateFlow()
  private val saving = Mutex()

  /** Keeps checking until cancelled: often enough to notice changes made from elsewhere. */
  suspend fun watch() = coroutineScope {
    entries.forEach { e ->
      launch {
        while (!e.gone) {
          check(e)
          delay(if (e.misses > 0) RECHECK_MS else CHECK_MS)
        }
      }
    }
    if (refresh != null) launch {
      delay(FIRST_SYNC_MS)
      while (true) {
        if (syncDue?.let { clock() >= it } != false) sync()
        delay(CHECK_MS)
      }
    }
  }

  /** For tests, which name a device rather than give its id. */
  internal suspend fun check(name: String) = check(entries.single { it.device.name == name })

  private suspend fun check(e: Entry) {
    val failure =
        e.lock.withLock {
          if (e.pressed || e.gone) return
          try {
            val before = link.away(e.device.id)
            val reading = ask(e, Change())
            if (!e.pressed) show(e, reading)
            // Out of reach it may only have moved, so it is still worth looking for. One with no
            // address yet is looked for until it is heard: some speak up only now and then.
            if (e.device.ip.isNotBlank() && (before || !link.away(e.device.id))) return
            null
          } catch (failure: IOException) {
            e.misses++
            val unseen = now(e)?.state == DeviceState.UNKNOWN
            if (!e.pressed && (unseen || e.misses >= MISSES_ALLOWED)) offline(e, failure)
            failure
          }
        }
    // Looking for a remedy is slow, so a tap meanwhile need not wait for it.
    if (failure is NotUnderstood) sync(e)
    else if (failure == null || e.misses == 1 || e.misses == MISSES_ALLOWED) search()
  }

  private fun entry(idOrName: String) =
      byId[idOrName] ?: entries.single { it.device.name == idOrName }

  fun press(idOrName: String) {
    val e = entry(idOrName)
    synchronized(e) {
      val before = now(e) ?: return
      if (before.changing) return
      // Something unseen is looked at, not switched: nobody can say which way it would go.
      when (before.state) {
        DeviceState.ON -> power(e, false)
        DeviceState.OFF -> power(e, true)
        else -> {
          change(e) { it.copy(changing = true) }
          link.lookAgain(e.device.id)
          send(e, Change())
        }
      }
    }
  }

  fun allOff(devices: List<HubDevice>) =
      devices.forEach { d ->
        val e = byId[d.id] ?: return@forEach
        synchronized(e) { if (now(e)?.state == DeviceState.ON) power(e, false) }
      }

  private fun power(e: Entry, on: Boolean) {
    change(e) { it.copy(changing = true, state = if (on) DeviceState.ON else DeviceState.OFF) }
    send(e, Change(power = on))
  }

  /** Dims or colours a light, which turns it on. Can be called as often as a finger moves. */
  fun adjust(idOrName: String, level: Int? = null, colour: HubColour? = null) {
    val e = entry(idOrName)
    synchronized(e) {
      val before = now(e) ?: return
      if (before.state != DeviceState.ON && before.state != DeviceState.OFF) return
      change(e) {
        it.copy(
            state = DeviceState.ON,
            changing = false,
            level = level ?: it.level,
            colour = colour ?: it.colour)
      }
      val waiting = e.next?.takeIf { it.power == null }
      send(e, Change(level = level ?: waiting?.level, colour = colour ?: waiting?.colour))
    }
  }

  fun showOnHome(id: String, yes: Boolean) = choose(id, HIDDEN, { it.hidden }) { it.copy(hidden = !yes) }

  fun staysOn(id: String, yes: Boolean) = choose(id, STAYS_ON, { it.staysOn }) { it.copy(staysOn = yes) }

  private fun choose(
      id: String,
      what: String,
      chosen: (HubDevice) -> Boolean,
      how: (HubDevice) -> HubDevice,
  ) {
    val e = byId[id] ?: return
    change(e, how)
    scope.launch(Dispatchers.IO) {
      // Saves how it stands now, so that two quick changes cannot end up the wrong way round.
      saving.withLock {
        val yes = chosen(now(e) ?: return@withLock)
        runCatching { onChoice(id, what, yes) }
            .onFailure { Log.w(TAG, "a choice was not saved: ${it.javaClass.simpleName}") }
      }
    }
  }

  fun syncNow() {
    if (refresh == null || syncShown.getAndUpdate { SyncState.Busy } == SyncState.Busy) return
    scope.launch {
      var result: SyncState = SyncState.Failed
      try {
        sync { result = it }
      } finally {
        syncShown.value = result
      }
    }
  }

  /** Sends [change], or leaves it for when the device has dealt with the one before. */
  private fun send(e: Entry, change: Change) {
    e.next = change
    if (e.pressed) return
    e.pressed = true
    scope.launch {
      e.lock.withLock {
        try {
          while (true) {
            val reading = attempt(e, synchronized(e) { e.next.also { e.next = null } } ?: Change())
            synchronized(e) {
              // With more to send, what the screen shows is already ahead of this answer.
              if (e.next == null) {
                show(e, reading)
                e.pressed = false
              }
            }
            if (!e.pressed) break
            delay(ADJUST_GAP_MS)
          }
        } catch (failure: IOException) {
          synchronized(e) {
            e.next = null
            e.misses = maxOf(e.misses, 1)
            offline(e, failure)
            e.pressed = false
          }
        }
      }
    }
  }

  private suspend fun attempt(e: Entry, change: Change): Reading =
      try {
        ask(e, change)
      } catch (failure: IOException) {
        val was = e.device
        if (failure is NotUnderstood) sync(minGap = PRESS_SYNC_GAP_MS) else search()
        if (e.device.ip == was.ip && e.device.key == was.key) throw failure
        ask(e, change)
      }

  private suspend fun ask(e: Entry, change: Change): Reading =
      withContext(Dispatchers.IO) {
        val device = e.device
        val answer = link.exchange(device, device.values(change, e.last))
        if (device.powerDp !in answer) throw IOException("No on or off in the answer")
        e.last += answer
        device.reading(e.last)
      }

  private fun show(e: Entry, r: Reading) {
    e.misses = 0
    e.asked = 0
    change(e) {
      it.copy(
          state = if (r.on) DeviceState.ON else DeviceState.OFF,
          level = r.level,
          colour = r.colour,
          changing = false,
          away = link.away(e.device.id))
    }
  }

  private fun offline(e: Entry, why: IOException) {
    Log.i(TAG, "${e.device.name} is not answering: ${why.javaClass.simpleName}")
    change(e) { it.copy(state = DeviceState.OFFLINE, changing = false) }
  }

  private fun now(e: Entry) = shown.value.firstOrNull { it.id == e.device.id }

  private fun change(e: Entry, how: (HubDevice) -> HubDevice) = shown.update { all ->
    all.map { if (it.id == e.device.id) how(it) else it }
  }

  /** Looks for devices whose address changed, after a router restart say. Rationed. */
  private suspend fun search() =
      searching.withLock {
        val time = clock()
        if (searchedAt?.let { time - it < SEARCH_EVERY_MS } == true) return@withLock
        val found = withContext(Dispatchers.IO) { link.find() }
        searchedAt = clock()
        var moved = false
        for (a in found) {
          val e = byId[a.id] ?: continue
          val version = a.version.ifBlank { e.device.version }
          if (a.ip == e.device.ip && version == e.device.version) continue
          e.device = e.device.copy(ip = a.ip, version = version)
          link.lookAgain(a.id)
          moved = true
        }
        if (moved) onMoved(entries.map { it.device })
      }

  /**
   * For a device that has stopped making sense. Asks less and less often while that does not help,
   * because the account allows only so many requests a month.
   */
  private suspend fun sync(e: Entry) {
    val gap = (PRESS_SYNC_GAP_MS shl e.asked.coerceAtMost(9)).coerceAtMost(SYNC_EVERY_MS)
    if (sync(minGap = gap)) e.asked++
  }

  /** Brings names, rooms and keys up to date. Returns false if it was too soon to ask again. */
  private suspend fun sync(minGap: Long = 0, result: (SyncState) -> Unit = {}): Boolean {
    val refresh = refresh ?: return false
    return syncing.withLock {
      val time = clock()
      if (syncedAt?.let { time - it < minGap } == true) return@withLock false
      syncedAt = time
      syncDue = time + SYNC_RETRY_MS
      // Once saved it has to be used as well, even if Home is left halfway through.
      withContext(NonCancellable + Dispatchers.IO) {
        try {
          result(SyncState.Done(adopt(refresh())))
          syncDue = time + SYNC_EVERY_MS
        } catch (e: IOException) {
          Log.w(TAG, "Tuya account not checked: ${e.message}")
        }
      }
      true
    }
  }

  /** Returns how many devices turned out to be different. */
  private fun adopt(fresh: List<TuyaDevice>): Int {
    val byId = fresh.associateBy { it.id }
    var changes = 0
    for (e in entries) {
      if (e.gone) continue
      val new = byId[e.device.id]
      if (new == null) {
        e.gone = true
        changes++
        shown.update { all -> all.filter { it.id != e.device.id } }
        continue
      }
      val rekeyed = new.key != e.device.key
      if (rekeyed || new.name != e.device.name || new.room != e.device.room) changes++
      // The address is found on the network, so what is known here is at least as good.
      e.device = new.copy(ip = e.device.ip, version = e.device.version)
      change(e) {
        it.copy(name = new.shortName, fullName = new.name, icon = new.icon, room = new.room)
      }
      if (rekeyed) scope.launch { check(e) }
    }
    val added = fresh.count { it.id !in this.byId }
    if (added > 0) stale.value = true
    return changes + added
  }

  private companion object {
    const val FIRST_SYNC_MS = 20_000L
    const val SYNC_EVERY_MS = 6 * 60 * 60_000L
    const val SYNC_RETRY_MS = 15 * 60_000L
    const val PRESS_SYNC_GAP_MS = 60_000L
    const val CHECK_MS = 30_000L
    const val RECHECK_MS = 10_000L
    const val MISSES_ALLOWED = 3
    const val ADJUST_GAP_MS = 60L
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
  /** Sign-in for the Tuya account's developer project, in TinyTuya's tinytuya.json format. */
  const val ACCOUNT_FILE = "hub-cloud.json"
  private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
  @Volatile private var hub: DeviceHub? = null

  /** The hub if it is already open, to show at once. */
  val current: DeviceHub?
    get() = hub

  @Synchronized
  fun open(context: Context): DeviceHub? {
    val private = File(context.noBackupFilesDir, FILE)
    val pushed = File(context.getExternalFilesDir(null), FILE)
    val account = File(context.noBackupFilesDir, ACCOUNT_FILE)
    val newAccount =
        take(File(context.getExternalFilesDir(null), ACCOUNT_FILE), account) { parseAccount(it) }
    val before = if (private.exists()) private.readText() else "[]"
    val newDevices = take(pushed, private) { parseDevices(it) }
    if (newDevices) private.write(withChoicesFrom(before, private.readText()))
    if (newDevices || newAccount || hub?.outOfDate?.value == true) hub = null
    hub?.let { return it }
    if (!private.exists()) return null
    val all = parseDevices(private.readText())
    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    val cloud = if (account.exists()) TuyaCloud(parseAccount(account.readText())) else null
    val lan = LanLink(wifi = wifi)
    fun update(how: (String) -> String) = synchronized(this) { private.write(how(private.readText())) }
    return DeviceHub(
            all,
            if (cloud != null) BackupLink(lan, cloud, lan::near) else lan,
            scope,
            cloud?.let { { refresh(private, it) } },
            onChoice = { id, what, yes -> update { withChoice(it, id, what, yes) } },
            onMoved = { moved -> update { withAddresses(it, moved) } })
        .also { hub = it }
  }

  /** Moves a newly pushed file in, if it is there and makes sense. */
  internal fun take(pushed: File, private: File, check: (String) -> Unit): Boolean {
    if (!pushed.exists()) return false
    return runCatching {
          val json = pushed.readText()
          check(json)
          private.write(json)
          pushed.delete()
        }
        .onFailure { Log.w(TAG, "${pushed.name} could not be used: ${it.javaClass.simpleName}") }
        .isSuccess
  }

  /** Asks the account, saves anything new and returns the list as it now stands. */
  internal fun refresh(private: File, cloud: TuyaCloud): List<TuyaDevice> {
    val news = cloud.fetch(parseDevices(private.readText()).map { it.id })
    return synchronized(this) {
      val merged = mergeNews(private.readText(), news)
      if (merged.changes.isNotEmpty()) {
        private.write(merged.json)
        merged.changes.forEach { Log.i(TAG, "from Tuya: $it") }
      }
      parseDevices(merged.json)
    }
  }

  private fun File.write(text: String) {
    val part = File(path + ".part")
    part.writeText(text)
    if (!part.renameTo(this)) throw IOException("Could not save $name")
  }

  internal fun withChoice(json: String, id: String, what: String, yes: Boolean): String {
    val all = JSONArray(json)
    for (i in 0 until all.length()) {
      val d = all.getJSONObject(i)
      if (d.getString("id") == id) if (yes) d.put(what, true) else d.remove(what)
    }
    return all.toString()
  }

  /** Carries what was chosen on the Portal over to a newly sent file. */
  internal fun withChoicesFrom(old: String, new: String): String =
      parseDevices(old).fold(new) { json, d ->
        val hidden = if (d.hidden) withChoice(json, d.id, HIDDEN, true) else json
        if (d.staysOn) withChoice(hidden, d.id, STAYS_ON, true) else hidden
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
