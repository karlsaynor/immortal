/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

// The Tuya account: names, rooms and keys, and a way round to any device the Portal cannot reach over
// Wi-Fi. Strictly optional: everything in reach is controlled over the local network without it.

/** Sign-in for a Tuya developer project, as TinyTuya's tinytuya.json has it. */
internal class TuyaAccount(val host: String, val id: String, val secret: String, val device: String)

internal fun parseAccount(json: String): TuyaAccount =
    JSONObject(json).let {
      TuyaAccount(
          host(it.getString("apiRegion")),
          it.getString("apiKey"),
          it.getString("apiSecret"),
          it.optString("apiDeviceID"))
    }

private fun host(region: String): String =
    when (region.lowercase()) {
      "eu" -> "openapi.tuyaeu.com"
      "eu-w", "we" -> "openapi-weaz.tuyaeu.com"
      "us", "az" -> "openapi.tuyaus.com"
      "us-e", "ue" -> "openapi-ueaz.tuyaus.com"
      "in" -> "openapi.tuyain.com"
      "sg" -> "openapi-sg.iotbing.com"
      "cn" -> "openapi.tuyacn.com"
      else -> throw IOException("Unknown Tuya region $region")
    }

/** What the account says, by device id. [rooms] is null when it would not say. */
internal class CloudNews(
    val names: Map<String, String>,
    val rooms: Map<String, String>?,
    val keys: Map<String, String>,
    /** Devices set up in the phone app since, with all it takes to use them. */
    val added: Map<String, NewDevice> = emptyMap(),
)

/** A device the account has that the devices file does not. Its address is found on the network. */
internal class NewDevice(
    val id: String,
    val name: String,
    val key: String,
    val category: String,
    /** By number, what each of its values is called, as TinyTuya's devices.json has it. */
    val mapping: JSONObject,
) {
  override fun toString() = "NewDevice($name)"
}

internal class TuyaCloud(
    private val account: TuyaAccount,
    private val now: () -> Long = System::currentTimeMillis,
    private val send: (url: String, headers: Map<String, String>, body: String?) -> String = ::http,
) : Internet {
  private var token = ""
  private var tokenEnds = 0L

  override fun read(device: TuyaDevice): Map<String, Any> {
    val said = ask("/v1.0/devices/${device.id}") as JSONObject
    if (!said.optBoolean("online")) throw IOException("Tuya cannot reach it either")
    val status = said.optJSONArray("status")?.objects().orEmpty()
    return device.fromCodes(status.associate { it.getString("code") to it.get("value") })
  }

  override fun write(device: TuyaDevice, values: Map<String, Any>) {
    val commands =
        device.toCodes(values).map { (code, value) -> JSONObject().put("code", code).put("value", value) }
    val done = ask("/v1.0/devices/${device.id}/commands", JSONObject().put("commands", JSONArray(commands)))
    if (done != true) throw IOException("Tuya did not pass it on")
  }

  /** Blocks. [known] are devices of ours, any of which can tell us whose account this is. */
  fun fetch(known: List<String>): CloudNews {
    signIn()
    val user =
        (listOf(account.device) + known)
            .filter { it.isNotBlank() }
            .firstNotNullOfOrNull { id ->
              runCatching { (ask("/v1.0/devices/$id") as JSONObject).getString("uid") }.getOrNull()
            } ?: throw IOException("the account would not describe any of the devices")
    val devices = (ask("/v1.0/users/$user/devices") as JSONArray).objects()
    fun all(field: String) =
        devices
            .filter { it.optString("id").isNotEmpty() && it.optString(field).isNotEmpty() }
            .associate { it.getString("id") to it.getString(field) }
    // Anything but a 16 character key could not be right, and would replace one that might be.
    val keys = all("local_key").filterValues { it.length == 16 }
    val names = all("name")
    val added =
        devices
            .filter { val id = it.optString("id"); id !in known && id in keys && id in names }
            .mapNotNull { d ->
              val id = d.getString("id")
              // One Tuya will not describe yet is simply tried again next time.
              runCatching { NewDevice(id, names.getValue(id), keys.getValue(id), d.optString("category"), mapping(id)) }
                  .getOrNull()
            }
            .associateBy { it.id }
    return CloudNews(names, runCatching { rooms(user) }.getOrNull(), keys, added)
  }

  /** What each of a device's numbered values is called, the way TinyTuya's wizard finds out. */
  private fun mapping(id: String): JSONObject {
    val spec = ask("/v1.1/devices/$id/specifications") as JSONObject
    val out = JSONObject()
    for (list in listOf("status", "functions")) {
      for (v in spec.optJSONArray(list)?.objects().orEmpty()) {
        val dp = v.opt("dp_id")?.toString() ?: continue
        if (out.has(dp)) continue
        val values = v.optString("values").let { runCatching { JSONObject(it) }.getOrElse { JSONObject() } }
        out.put(dp, JSONObject().put("code", v.getString("code")).put("type", v.optString("type")).put("values", values))
      }
    }
    return out
  }

  private fun rooms(user: String): Map<String, String> {
    val found = HashMap<String, String>()
    for (home in (ask("/v1.0/users/$user/homes") as JSONArray).objects()) {
      val path = "/v1.0/homes/${home.get("home_id")}/rooms"
      val rooms = ask(path).let { if (it is JSONObject) it.optJSONArray("rooms") else it as JSONArray }
      for (room in rooms?.objects().orEmpty()) {
        for (d in (ask("$path/${room.get("room_id")}/devices") as JSONArray).objects()) {
          found[d.optString("id").ifEmpty { d.optString("device_id") }] = room.getString("name")
        }
      }
    }
    return found
  }

  /** GETs [path], or POSTs [body] to it, signed in. */
  @Synchronized
  private fun ask(path: String, body: JSONObject? = null): Any {
    signIn()
    return try {
      exchange(path, body?.toString())
    } catch (e: IOException) {
      tokenEnds = 0 // it may be the sign-in that was refused
      throw e
    }
  }

  @Synchronized
  private fun signIn() {
    val start = now()
    if (start < tokenEnds) return
    token = ""
    val given = exchange("/v1.0/token?grant_type=1", null) as JSONObject
    token = given.getString("access_token")
    // A little early, so that it does not run out on the way.
    tokenEnds = start + (given.optLong("expire_time") - 60) * 1000
  }

  private fun exchange(path: String, body: String?): Any {
    val reply =
        try {
          JSONObject(send("https://${account.host}$path", headers(path, body), body))
        } catch (e: org.json.JSONException) {
          throw IOException("Tuya's answer was unreadable")
        }
    if (!reply.optBoolean("success"))
        throw IOException("Tuya refused: ${reply.optString("code")} ${reply.optString("msg")}")
    return reply.opt("result") ?: throw IOException("Tuya's answer was empty")
  }

  private fun headers(path: String, body: String?): Map<String, String> {
    val time = now().toString()
    val method = if (body == null) "GET" else "POST"
    val hash = MessageDigest.getInstance("SHA-256").digest(body.orEmpty().toByteArray()).hex()
    val sign =
        Mac.getInstance("HmacSHA256").run {
          init(SecretKeySpec(account.secret.toByteArray(), "HmacSHA256"))
          doFinal("${account.id}$token$time$method\n$hash\n\n$path".toByteArray()).hex().uppercase()
        }
    val signed =
        mapOf("client_id" to account.id, "t" to time, "sign_method" to "HMAC-SHA256", "sign" to sign)
    return if (token.isEmpty()) signed else signed + ("access_token" to token)
  }
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun http(url: String, headers: Map<String, String>, body: String?): String {
  val c = URL(url).openConnection() as HttpURLConnection
  try {
    c.connectTimeout = 10_000
    c.readTimeout = 10_000
    headers.forEach(c::setRequestProperty)
    if (body != null) {
      c.doOutput = true
      c.setRequestProperty("Content-Type", "application/json")
      c.outputStream.use { it.write(body.toByteArray()) }
    }
    return (if (c.responseCode < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText()
        ?: throw IOException("Tuya answered ${c.responseCode}")
  } finally {
    c.disconnect()
  }
}

/** The devices file brought up to date, and what changed in words that never include a key. */
internal class Merged(val json: String, val changes: List<String>)

/**
 * Only a device's name, room and key are ever taken from the account. Devices it no longer lists are
 * dropped, unless that would be more than half of them, which looks more like a bad answer.
 */
internal fun mergeNews(json: String, news: CloudNews): Merged {
  val changes = mutableListOf<String>()
  val devices = JSONArray(json).objects()
  for (d in devices) {
    val id = d.getString("id")
    val name = d.getString("name")
    news.names[id]?.takeIf { it != name }?.let {
      d.put("name", it)
      d.remove("short_name") // it was short for the old name
      changes += "$name is now called $it"
    }
    news.keys[id]?.takeIf { it != d.getString("key") }?.let {
      d.put("key", it)
      changes += "new key for $name"
    }
    news.rooms?.let { rooms ->
      val room = rooms[id].orEmpty()
      if (room != d.optString("room")) {
        d.put("room", room)
        changes += "$name is now in ${room.ifEmpty { "no room" }}"
      }
    }
  }
  val saved = devices.map { it.getString("id") }.toSet()
  val added =
      news.added.values
          .filter { it.id !in saved }
          .map { n ->
            changes += "${n.name} was added"
            JSONObject()
                .put("id", n.id)
                .put("name", n.name)
                .put("key", n.key)
                .put("room", news.rooms?.get(n.id).orEmpty())
                .put("category", n.category)
                .put("mapping", used(n.mapping))
          }
  val (kept, gone) = devices.partition { it.getString("id") in news.names }
  if (gone.isEmpty() || gone.size * 2 > devices.size) return Merged(JSONArray(devices + added).toString(), changes)
  return Merged(JSONArray(kept + added).toString(), changes + gone.map { "${it.getString("name")} was deleted" })
}

/** The values Home switches, dims and colours with, as push_devices.py keeps them. */
private val USED =
    setOf(
        "switch", "switch_1", "switch_led", "work_mode", "bright_value", "bright_value_v2", "temp_value",
        "temp_value_v2", "colour_data", "colour_data_v2")

private fun used(mapping: JSONObject) =
    JSONObject().also { out ->
      mapping.keys().forEach { dp ->
        val m = mapping.getJSONObject(dp)
        if (m.optString("code") in USED) out.put(dp, m)
      }
    }
