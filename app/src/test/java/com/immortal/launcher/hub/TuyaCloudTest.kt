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

  private val commandSign = "AB42B15C33CEB9609841F2599226916C649AF070FB60E6B362D213DDCDE4711B"

  private val key = "fedcba9876543210"
  private val sent = mutableListOf<Pair<String, Map<String, String>>>()
  private val bodies = mutableListOf<String>()
  private var time = 1_700_000_000_000
  private val answers =
      mutableMapOf(
          "/v1.0/token?grant_type=1" to """{"access_token":"made-up-token"}""",
          "/v1.0/devices/a" to """{"uid":"u1"}""",
          "/v1.0/users/u1/devices" to
              """[{"id":"a","name":"Radio","local_key":"$key"},{"id":"b","name":"Lamp","local_key":"short"}]""",
          "/v1.0/users/u1/homes" to """[{"home_id":7}]""",
          "/v1.0/homes/7/rooms" to """{"rooms":[{"room_id":1,"name":"Lounge"}]}""",
          "/v1.0/homes/7/rooms/1/devices" to """[{"id":"a"}]""")

  private val cloud =
      TuyaCloud(account, { time }) { url, headers, body ->
        val path = url.removePrefix("https://openapi.tuyaeu.com")
        sent += path to headers
        if (body != null) bodies += body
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
    assertEquals(mapOf("a" to "Radio", "b" to "Lamp"), news.names)
    assertEquals(mapOf("a" to "Lounge"), news.rooms)
    assertEquals(mapOf("a" to key), news.keys) // a key of the wrong length is not a key
  }

  private val plugSpec =
      """{"category":"cz","status":[{"code":"switch","dp_id":1,"type":"Boolean","values":"{}"},""" +
          """{"code":"cur_power","dp_id":5,"type":"Integer","values":"{\"min\":0,\"max\":50000}"}],""" +
          """"functions":[{"code":"switch","dp_id":1,"type":"Boolean","values":"{}"}]}"""

  private fun withANewPlug() {
    answers["/v1.0/users/u1/devices"] =
        """[{"id":"a","name":"Radio","local_key":"$key"},""" +
            """{"id":"c","name":"Fairy lights","local_key":"$key","category":"cz"}]"""
    answers["/v1.1/devices/c/specifications"] = plugSpec
  }

  @Test
  fun aDeviceNewToUs_isDescribedInFull() {
    withANewPlug()
    val added = cloud.fetch(listOf("a")).added.values.single()
    assertEquals(listOf("c", "Fairy lights", key, "cz"), listOf(added.id, added.name, added.key, added.category))
    assertEquals("switch", added.mapping.getJSONObject("1").getString("code"))
    assertEquals(50000, added.mapping.getJSONObject("5").getJSONObject("values").getInt("max"))
  }

  @Test
  fun aNewDeviceTuyaWillNotDescribe_waitsForNextTime() {
    withANewPlug()
    answers -= "/v1.1/devices/c/specifications"
    val news = cloud.fetch(listOf("a"))
    assertEquals(emptyMap<String, NewDevice>(), news.added)
    assertEquals("Fairy lights", news.names["c"])
  }

  @Test
  fun devicesAlreadyKnown_areNotDescribedAgain() {
    withANewPlug()
    cloud.fetch(listOf("a", "c"))
    assertTrue(sent.none { "specifications" in it.first })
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

  // --- controlling a device through it ---------------------------------------------

  private val plug =
      parseDevices("""[{"id":"a","name":"Radio","key":"$key","mapping":{"1":{"code":"switch_1"},"18":{"code":"cur_current"}}}]""")
          .single()
  private val bulb =
      parseDevices(
              """[{"id":"a","name":"Lamp","key":"$key","mapping":{"1":{"code":"switch_led"},"2":{"code":"work_mode"},
              "3":{"code":"bright_value","values":{"min":25,"max":255}},"5":{"code":"colour_data"}}}]""")
          .single()

  @Test
  fun readsADevice_inItsOwnNumbering() {
    answers["/v1.0/devices/a"] =
        """{"online":true,"status":[{"code":"switch_1","value":true},{"code":"cur_current","value":65},{"code":"new","value":1}]}"""
    assertEquals(mapOf("1" to true, "18" to 65), cloud.read(plug))
  }

  @Test
  fun readsColours_asTheBulbWouldSayThem() {
    answers["/v1.0/devices/a"] =
        """{"online":true,"status":[{"code":"switch_led","value":true},{"code":"work_mode","value":"colour"},
        {"code":"colour_data","value":"{\"h\":220.0,\"s\":155.0,\"v\":128.0}"}]}"""
    assertEquals(Reading(true, 50, HubColour.Blue), bulb.reading(cloud.read(bulb)))
  }

  @Test
  fun aDeviceTuyaCannotSeeEither_isAnError() {
    answers["/v1.0/devices/a"] = """{"online":false,"status":[{"code":"switch_1","value":true}]}"""
    assertThrows(IOException::class.java) { cloud.read(plug) }
  }

  @Test
  fun switches_andSignsWhatItSends() {
    answers["/v1.0/devices/a/commands"] = "true"
    cloud.write(plug, mapOf("1" to false))
    assertEquals("""{"commands":[{"code":"switch_1","value":false}]}""", bodies.single())
    assertEquals(commandSign, sent.last().second["sign"])
  }

  @Test
  fun sendsColours_theWayTuyaWantsThem() {
    answers["/v1.0/devices/a/commands"] = "true"
    cloud.write(bulb, bulb.values(Change(level = 50, colour = HubColour.Blue), emptyMap()))
    val sent = org.json.JSONObject(bodies.single()).getJSONArray("commands")
    val colour = (0 until sent.length()).map { sent.getJSONObject(it) }.single { it["code"] == "colour_data" }
    assertEquals(setOf("h", "s", "v"), colour.getJSONObject("value").keys().asSequence().toSet())
    assertEquals(128, colour.getJSONObject("value").getInt("v"))
  }

  @Test
  fun whenTuyaWillNotSwitchIt_itIsAnError() {
    answers["/v1.0/devices/a/commands"] = "false"
    assertThrows(IOException::class.java) { cloud.write(plug, mapOf("1" to false)) }
  }

  @Test
  fun signsInOnce_andAgainWhenThatRunsOut() {
    answers["/v1.0/token?grant_type=1"] = """{"access_token":"made-up-token","expire_time":7200}"""
    answers["/v1.0/devices/a"] = """{"online":true,"status":[{"code":"switch_1","value":true}]}"""
    fun signIns() = sent.count { "token" in it.first }
    repeat(3) { cloud.read(plug) }
    assertEquals(1, signIns())
    time += 7_200_000
    cloud.read(plug)
    assertEquals(2, signIns())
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

  private fun newPlug(id: String = "c") =
      NewDevice(
          id,
          "Fairy tree",
          key,
          "cz",
          org.json.JSONObject(
              """{"1":{"code":"switch","type":"Boolean","values":{}},""" +
                  """"5":{"code":"cur_power","type":"Integer","values":{"min":0,"max":50000}}}"""))

  @Test
  fun newDevices_areAdded_readyToUse() {
    val m =
        mergeNews(
            saved("a"),
            CloudNews(
                mapOf("a" to "a", "c" to "Fairy tree"),
                mapOf("a" to "Hall", "c" to "Lounge"),
                emptyMap(),
                mapOf("c" to newPlug())))
    val (a, c) = parseDevices(m.json)
    assertEquals("a", a.name)
    assertEquals(listOf("c", "Fairy tree", key, "Lounge"), listOf(c.id, c.name, c.key, c.room))
    assertEquals(listOf("1", 0, false, HubIcon.TreeLights), listOf(c.powerDp, c.home, c.hidden, c.icon))
    assertEquals(mapOf("1" to "switch"), c.codes) // only what is used to switch and dim
    assertEquals(listOf("Fairy tree was added"), m.changes)
    assertTrue(m.changes.none { key in it })
  }

  @Test
  fun aNewDeviceAlreadySaved_isNotAddedTwice() {
    val m = mergeNews(saved("c"), CloudNews(mapOf("c" to "c"), null, emptyMap(), mapOf("c" to newPlug())))
    assertEquals(listOf("c"), parseDevices(m.json).map { it.id })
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
