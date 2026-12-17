/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import java.io.DataInputStream
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Byte-for-byte against messages recorded from TinyTuya, with a made-up key and a fixed clock. */
class TuyaProtocolTest {
  private val vectors =
      JSONObject(javaClass.getResource("/tuya-vectors.json")!!.readText())
  private val key = "0123456789abcdef"
  private val id = "device-id-for-tests1"
  private val nonce = ByteArray(16) { it.toByte() }

  private fun hex(version: String, name: String) = unhex(vectors.getJSONObject(version).getString(name))

  private fun unhex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

  private fun codec(version: String) =
      TuyaCodec(id, key, version, now = { 1_700_000_000 }, random = { ByteArray(it) { i -> i.toByte() } })

  private fun TuyaCodec.read(bytes: ByteArray) = read(DataInputStream(bytes.inputStream()))

  /** A codec that has got past the handshake, with as many messages sent as TinyTuya had. */
  private fun ready(version: String): TuyaCodec {
    val c = codec(version)
    if (c.hasSession) {
      assertArrayEquals(hex(version, "neg1"), c.startSession())
      assertArrayEquals(hex(version, "neg3"), c.finishSession(c.read(hex(version, "neg2"))))
    }
    return c
  }

  @Test
  fun sends_whatTinyTuyaSends_onEveryVersion() {
    for (v in listOf("3.1", "3.3", "3.4", "3.5")) {
      val c = ready(v)
      assertArrayEquals("$v query", hex(v, "query"), c.query())
      assertArrayEquals("$v control", hex(v, "control"), c.control(mapOf("1" to true)))
      assertArrayEquals(
          "$v colour",
          hex(v, "colour"),
          c.control(linkedMapOf("1" to true, "2" to "colour", "3" to 140)))
    }
  }

  @Test
  fun readsReplies_updatesAndEmptyAcknowledgements() {
    for (v in listOf("3.1", "3.3", "3.4", "3.5")) {
      val c = ready(v)
      val reply = c.read(hex(v, "reply"))
      assertTrue("$v", c.isQueryReply(reply))
      assertEquals("$v", mapOf("1" to true, "3" to 140), c.dps(reply))
      val push = c.read(hex(v, "push"))
      assertEquals("$v", mapOf("1" to false), c.dps(push))
      assertNull("$v", c.dps(c.read(hex(v, "ack"))))
    }
  }

  @Test
  fun wrongKeyOrDamage_isAnError_notAState() {
    for (v in listOf("3.1", "3.3", "3.4", "3.5")) {
      val bytes = hex(v, "reply")
      bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
      assertThrows(v, IOException::class.java) { ready(v).let { c -> c.dps(c.read(bytes)) } }
    }
    val wrong = TuyaCodec(id, "fedcba9876543210", "3.3")
    assertThrows(IOException::class.java) { wrong.dps(wrong.read(hex("3.3", "reply"))) }
    val wrong34 = TuyaCodec(id, "fedcba9876543210", "3.4", random = { nonce })
    wrong34.startSession()
    assertThrows(IOException::class.java) { wrong34.finishSession(wrong34.read(hex("3.4", "neg2"))) }
  }

  @Test
  fun anAbsurdLength_isRefused() {
    val bytes = hex("3.3", "reply")
    bytes[12] = 0x7f
    assertThrows(IOException::class.java) { codec("3.3").read(bytes) }
  }

  @Test
  fun devicesAnnouncingThemselves_areUnderstoodInAllThreeForms() {
    for (form in listOf("plain", "encrypted", "gcm")) {
      val a = parseAnnouncement(hex("udp", form))
      assertEquals(form, Announcement(id, "192.168.1.50", "3.3"), a)
    }
    assertNull(parseAnnouncement("nonsense".toByteArray()))
  }
}
