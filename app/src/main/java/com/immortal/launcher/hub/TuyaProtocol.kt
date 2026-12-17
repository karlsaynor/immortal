/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

// Tuya's local network protocol, versions 3.1 and 3.3 to 3.5, ported from TinyTuya (MIT licence,
// github.com/jasonacox/tinytuya), which the tests compare against byte for byte. No sockets here.

private const val PREFIX = 0x000055AA
private const val SUFFIX = 0x0000AA55
private const val PREFIX_GCM = 0x00006699
private const val SUFFIX_GCM = 0x00009966
private const val MAX_LENGTH = 4096

private const val SESSION_START = 3
private const val SESSION_REPLY = 4
private const val SESSION_FINISH = 5
private const val CONTROL = 7
private const val QUERY = 10
private const val CONTROL_NEW = 13
private const val QUERY_NEW = 16

internal class TuyaMessage(val command: Int, val payload: ByteArray)

/** The messages of one connection to one device. Make a new one for each connection. */
internal class TuyaCodec(
    private val id: String,
    key: String,
    private val version: String,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
    private val random: (Int) -> ByteArray = { ByteArray(it).also(SecureRandom()::nextBytes) },
) {
  private val deviceKey = key.toByteArray(Charsets.ISO_8859_1)
  private var key = deviceKey
  private var sequence = 1
  private var nonce = ByteArray(0)
  private val header = version.toByteArray() + ByteArray(12)
  private val gcm = version == "3.5"
  /** Some devices only answer a query that names what it wants. Found out by asking. */
  private var namedQuery = false

  /** These versions agree a fresh key on every connection before anything else. */
  val hasSession = version == "3.4" || gcm

  init {
    if (version !in listOf("3.1", "3.3", "3.4", "3.5")) throw IOException("Unknown version $version")
    if (deviceKey.size != 16) throw IOException("The device's key should be 16 characters")
  }

  fun startSession(): ByteArray {
    nonce = random(16)
    return encode(SESSION_START, nonce, plain = true)
  }

  fun finishSession(reply: TuyaMessage): ByteArray {
    val body = if (gcm) reply.payload else ecb(Cipher.DECRYPT_MODE, key, reply.payload).unpad()
    if (reply.command != SESSION_REPLY || body.size < 48) throw IOException("Bad session reply")
    val theirs = body.copyOfRange(0, 16)
    if (!MessageDigest.isEqual(hmac(key, nonce), body.copyOfRange(16, 48)))
        throw IOException("Wrong key")
    val finish = encode(SESSION_FINISH, hmac(key, theirs), plain = true)
    val mixed = ByteArray(16) { (nonce[it].toInt() xor theirs[it].toInt()).toByte() }
    key =
        if (gcm) gcm(Cipher.ENCRYPT_MODE, deviceKey, nonce.copyOf(12), null, mixed).copyOf(16)
        else ecb(Cipher.ENCRYPT_MODE, deviceKey, mixed)
    return finish
  }

  /** Asks for the device's state; [dp] is named only for devices that insist on it. */
  fun query(dp: String = "1"): ByteArray =
      when {
        hasSession -> encode(QUERY_NEW, "{}".toByteArray(), plain = true)
        namedQuery ->
            encode(
                CONTROL_NEW,
                """{"devId":"$id","uid":"$id","t":"${now()}","dps":{"$dp":null}}""".toByteArray())
        else ->
            encode(
                QUERY,
                """{"gwId":"$id","devId":"$id","uid":"$id","t":"${now()}"}""".toByteArray(),
                plain = true)
      }

  /** Sets several things at once. Values are booleans, whole numbers or text. */
  fun control(values: Map<String, Any>): ByteArray {
    val dps =
        values.entries.joinToString(",", "{", "}") { (dp, v) ->
          "\"$dp\":" + if (v is String) JSONObject.quote(v) else v
        }
    return if (hasSession)
        encode(
            CONTROL_NEW, """{"protocol":5,"t":${now()},"data":{"dps":$dps}}""".toByteArray())
    else
        encode(
            CONTROL,
            """{"devId":"$id","uid":"$id","t":"${now()}","dps":$dps}""".toByteArray())
  }

  fun isQueryReply(m: TuyaMessage): Boolean =
      m.command == if (hasSession) QUERY_NEW else if (namedQuery) CONTROL_NEW else QUERY

  /** The state a message carries, or null when it carries none (an acknowledgement, say). */
  fun dps(m: TuyaMessage): Map<String, Any>? {
    if (m.payload.isEmpty()) return null
    val text = decrypt(m.payload).toString(Charsets.UTF_8).trimEnd('\u0000')
    if ("data unvalid" in text) {
      if (namedQuery) throw IOException("The device would not give its state")
      namedQuery = true
      throw NamedQueryNeeded()
    }
    val json =
        runCatching { JSONObject(text) }.getOrElse { throw IOException("Unreadable, wrong key?") }
    val dps = json.optJSONObject("dps") ?: json.optJSONObject("data")?.optJSONObject("dps")
    return dps?.let { d -> d.keys().asSequence().associateWith { d.get(it) } }
  }

  class NamedQueryNeeded : IOException("The device wants its query named")

  // --- framing ---------------------------------------------------------------

  /** [plain] messages go without the version header, as the protocol lays down for queries. */
  private fun encode(command: Int, payload: ByteArray, plain: Boolean = false): ByteArray {
    val body = if (plain) payload else header + payload
    if (gcm) {
      val head =
          ByteBuffer.allocate(18)
              .putInt(PREFIX_GCM).putShort(0).putInt(sequence++).putInt(command)
              .putInt(body.size + 12 + 16)
              .array()
      val iv = random(12)
      return head + iv + gcm(Cipher.ENCRYPT_MODE, key, iv, head.copyOfRange(4, 18), body) +
          ByteBuffer.allocate(4).putInt(SUFFIX_GCM).array()
    }
    val sealed =
        when (version) {
          "3.4" -> ecb(Cipher.ENCRYPT_MODE, key, body.pad())
          "3.3" ->
              ecb(Cipher.ENCRYPT_MODE, key, payload.pad()).let { if (plain) it else header + it }
          else -> if (plain) payload else seal31(payload)
        }
    val check = if (hasSession) 32 else 4
    val start =
        ByteBuffer.allocate(16 + sealed.size)
            .putInt(PREFIX).putInt(sequence++).putInt(command).putInt(sealed.size + check + 4)
            .put(sealed)
            .array()
    return start + checksum(start) + ByteBuffer.allocate(4).putInt(SUFFIX).array()
  }

  private fun seal31(payload: ByteArray): ByteArray {
    val sealed = Base64.getEncoder().encode(ecb(Cipher.ENCRYPT_MODE, key, payload.pad()))
    val md5 =
        MessageDigest.getInstance("MD5")
            .digest("data=".toByteArray() + sealed + "||lpv=3.1||".toByteArray() + key)
            .joinToString("") { "%02x".format(it) }
    return "3.1${md5.substring(8, 24)}".toByteArray() + sealed
  }

  private fun decrypt(payload: ByteArray): ByteArray {
    if (gcm) return payload.withoutHeader()
    if (version == "3.4") return ecb(Cipher.DECRYPT_MODE, key, payload).unpad().withoutHeader()
    if (version == "3.1") {
      if (!payload.startsWith("3.1".toByteArray())) return payload
      val sealed =
          runCatching { Base64.getDecoder().decode(payload.copyOfRange(19, payload.size)) }
              .getOrElse { throw IOException("Unreadable") }
      return ecb(Cipher.DECRYPT_MODE, key, sealed).unpad()
    }
    return ecb(Cipher.DECRYPT_MODE, key, payload.withoutHeader()).unpad()
  }

  private fun ByteArray.withoutHeader() =
      if (startsWith(version.toByteArray()) && size >= 15) copyOfRange(15, size) else this

  private fun checksum(bytes: ByteArray): ByteArray =
      if (hasSession) hmac(key, bytes)
      else
          ByteBuffer.allocate(4)
              .putInt(CRC32().apply { update(bytes) }.value.toInt())
              .array()

  /** Waits for one whole message. */
  fun read(input: DataInputStream): TuyaMessage = readFrame(input, key, ::checksum)
}

private fun readFrame(
    input: DataInputStream,
    key: ByteArray,
    checksum: (ByteArray) -> ByteArray,
): TuyaMessage {
  val prefix = ByteArray(4).also(input::readFully)
  val kind = ByteBuffer.wrap(prefix).int
  if (kind != PREFIX && kind != PREFIX_GCM) throw IOException("Not a Tuya message")
  val head = prefix + ByteArray(if (kind == PREFIX) 12 else 14).also(input::readFully)
  val length = ByteBuffer.wrap(head).getInt(head.size - 4)
  val command = ByteBuffer.wrap(head).getInt(head.size - 8)
  if (length !in 8..MAX_LENGTH) throw IOException("Message of $length bytes")
  if (kind == PREFIX_GCM) {
    val body = ByteArray(length + 4).also(input::readFully)
    if (length < 28) throw IOException("Message cut short")
    val payload =
        gcm(
            Cipher.DECRYPT_MODE,
            key,
            body.copyOfRange(0, 12),
            head.copyOfRange(4, 18),
            body.copyOfRange(12, length))
    return TuyaMessage(command, payload.withoutReturnCode())
  }
  val body = ByteArray(length).also(input::readFully)
  val check = checksum(head).size
  if (length < check + 4) throw IOException("Message cut short")
  val payload = body.copyOfRange(0, length - check - 4)
  if (!MessageDigest.isEqual(
      checksum(head + payload), body.copyOfRange(length - check - 4, length - 4)))
      throw IOException("Checksum wrong, wrong key?")
  return TuyaMessage(command, payload.withoutReturnCode())
}

/** Replies begin with a small number, 0 for success; updates a device volunteers may not. */
private fun ByteArray.withoutReturnCode() =
    if (size >= 4 && this[0].toInt() == 0 && this[1].toInt() == 0 && this[2].toInt() == 0)
        copyOfRange(4, size)
    else this

// --- announcements -------------------------------------------------------------

/** What a device broadcasts every few seconds: who it is and where. */
internal data class Announcement(val id: String, val ip: String, val version: String)

private val udpKey = MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".toByteArray())

internal fun parseAnnouncement(packet: ByteArray): Announcement? =
    runCatching {
          val crc = { b: ByteArray ->
            ByteBuffer.allocate(4).putInt(CRC32().apply { update(b) }.value.toInt()).array()
          }
          val payload = readFrame(DataInputStream(packet.inputStream()), udpKey, crc).payload
          val text =
              if (payload.firstOrNull() == '{'.code.toByte()) payload
              else ecb(Cipher.DECRYPT_MODE, udpKey, payload).unpad()
          val json = JSONObject(text.toString(Charsets.UTF_8).trimEnd('\u0000'))
          Announcement(json.getString("gwId"), json.getString("ip"), json.optString("version"))
        }
        .getOrNull()

// --- encryption ----------------------------------------------------------------

private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").run {
      init(SecretKeySpec(key, "HmacSHA256"))
      doFinal(data)
    }

private fun ecb(mode: Int, key: ByteArray, data: ByteArray): ByteArray =
    try {
      Cipher.getInstance("AES/ECB/NoPadding").run {
        init(mode, SecretKeySpec(key, "AES"))
        doFinal(data)
      }
    } catch (e: java.security.GeneralSecurityException) {
      throw IOException("Unreadable, wrong key?", e)
    }

private fun gcm(mode: Int, key: ByteArray, iv: ByteArray, aad: ByteArray?, data: ByteArray) =
    try {
      Cipher.getInstance("AES/GCM/NoPadding").run {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        aad?.let(::updateAAD)
        doFinal(data)
      }
    } catch (e: java.security.GeneralSecurityException) {
      throw IOException("Unreadable, wrong key?", e)
    }

private fun ByteArray.pad(): ByteArray = (16 - size % 16).let { n -> this + ByteArray(n) { n.toByte() } }

private fun ByteArray.unpad(): ByteArray {
  val n = lastOrNull()?.toInt() ?: 0
  if (n !in 1..16 || n > size) throw IOException("Unreadable, wrong key?")
  return copyOf(size - n)
}

private fun ByteArray.startsWith(other: ByteArray) =
    size >= other.size && other.indices.all { this[it] == other[it] }
