/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TuyaCloudTest {
  private val account =
      parseAccount(
          """{"apiRegion":"eu","apiKey":"made-up-access-id","apiSecret":"made-up-access-secret","apiDeviceID":"gone"}""")

  /** What TinyTuya signs for the same made-up account at the same moment. */
  private val tokenSign = "5302C6FEA785687A9C9F28F2159A8B598174056BA0ADE69EC8C1CC86CCDE8FD9"
  private val devicesSign = "E1C0BE4D607DBE9C5151D4A882B07EE023F3C0A2AF8E2FDD41C2A30AF8FCDF50"

  private val key = "fedcba9876543210"
  private val sent = mutableListOf<Pair<String, Map<String, String>>>()
  private val answers =
      mutableMapOf(
          "/v1.0/token?grant_type=1" to """{"access_token":"made-up-token"}""",
          "/v1.0/devices/a" to """{"uid":"u1"}""",
          "/v1.0/users/u1/devices" to
              """[{"id":"a","name":"Piano","local_key":"$key"},{"id":"b","name":"Lamp","local_key":"short"}]""",
          "/v1.0/users/u1/homes" to """[{"home_id":7}]""",
          "/v1.0/homes/7/rooms" to """{"rooms":[{"room_id":1,"name":"Lounge"}]}""",
          "/v1.0/homes/7/rooms/1/devices" to """[{"id":"a"}]""")

  private val cloud =
      TuyaCloud(account, { 1_700_000_000_000 }) { url, headers ->
        val path = url.removePrefix("https://openapi.tuyaeu.com")
        sent += path to headers
        answers[path]?.let { """{"success":true,"result":$it}""" }
            ?: """{"success":false,"code":1106,"msg":"permission deny"}"""
      }

  @Test
  fun signsRequests_asTinyTuyaDoes() {
    cloud.fetch(listOf("a"))
    val signs = sent.associate { (path, headers) -> path to headers["sign"] }
    assertEquals(tokenSign, signs["/v1.0/token?grant_type=1"])
    assertEquals(devicesSign, signs["/v1.0/users/u1/devices"])
    assertTrue(sent.none { (path, h) -> "made-up-access-secret" in path + h })
  }

  @Test
  fun fetchesNamesRoomsAndKeys() {
    val news = cloud.fetch(listOf("a", "b")) // the account's own device is refused, so ours is asked
    assertEquals(mapOf("a" to "Piano", "b" to "Lamp"), news.names)
    assertEquals(mapOf("a" to "Lounge"), news.rooms)
    assertEquals(mapOf("a" to key), news.keys) // a key of the wrong length is not a key
  }

  @Test
  fun withoutEveryRoom_roomsAreLeftAlone() {
    answers -= "/v1.0/homes/7/rooms/1/devices"
    assertEquals(null, cloud.fetch(listOf("a")).rooms)
  }

  @Test
  fun whenTuyaRefuses_itSaysWhy() {
    answers.clear()
    val e = assertThrows(IOException::class.java) { cloud.fetch(listOf("a")) }
    assertTrue(e.message!!.contains("permission deny"))
  }

  // --- what is done with it ------------------------------------------------------

  private fun saved(vararg ids: String) =
      ids.joinToString(",", "[", "]") {
        """{"id":"$it","name":"$it","key":"0123456789abcdef","ip":"10.0.0.1","room":"Hall","home":1,"short_name":"s"}"""
      }

  private fun news(
      names: Map<String, String>,
      rooms: Map<String, String>? = null,
      keys: Map<String, String> = emptyMap(),
  ) = CloudNews(names, rooms, keys)

  @Test
  fun merging_takesNameRoomAndKey_andNothingElse() {
    val m =
        mergeNews(
            saved("a", "b"),
            news(mapOf("a" to "New", "b" to "b"), mapOf("a" to "Loft", "b" to "Hall"), mapOf("a" to key)))
    val (a, b) = parseDevices(m.json)
    assertEquals(listOf("New", "New", "Loft", key), listOf(a.name, a.shortName, a.room, a.key))
    assertEquals(listOf("10.0.0.1", 1), listOf(a.ip, a.home))
    assertEquals(listOf("b", "s", "Hall", "0123456789abcdef"), listOf(b.name, b.shortName, b.room, b.key))
    assertEquals(3, m.changes.size)
    assertTrue(m.changes.none { key in it })
  }

  @Test
  fun merging_nothingNew_changesNothing() {
    val m = mergeNews(saved("a"), news(mapOf("a" to "a"), keys = mapOf("a" to "0123456789abcdef")))
    assertEquals(emptyList<String>(), m.changes)
  }

  @Test
  fun deletedDevices_go_butNotMostOfThem() {
    val all = saved("a", "b", "c")
    fun left(vararg listed: String) =
        parseDevices(mergeNews(all, news(listed.associateWith { it })).json).map { it.name }
    assertEquals(listOf("a", "b"), left("a", "b"))
    assertEquals(listOf("a", "b", "c"), left("a"))
    assertEquals(listOf("a", "b", "c"), left())
  }
}
