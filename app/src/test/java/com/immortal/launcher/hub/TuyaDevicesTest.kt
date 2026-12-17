/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import java.io.DataInputStream
import java.io.IOException
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TuyaDevicesTest {
  private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

  @After fun stop() = scope.cancel()

  private fun entry(name: String, extra: String = "", mapping: String = """"1":{"code":"switch_1"}""") =
      """{"name":"$name","id":"id-$name","key":"0123456789abcdef","ip":"10.0.0.1",
         "version":"3.3","category":"cz","room":"Lounge","mapping":{$mapping}$extra}"""

  private val bulb =
      """"1":{"code":"switch_led"},"2":{"code":"work_mode"},
         "3":{"code":"bright_value","values":{"min":25,"max":255}},"5":{"code":"colour_data"}"""

  private fun one(json: String) = parseDevices("[$json]").single()

  // --- the file --------------------------------------------------------------

  @Test
  fun readsTheSameFileTheMacUses() {
    val d = one(entry("Piano"))
    assertEquals("Piano", d.name)
    assertEquals("Lounge", d.room)
    assertEquals("3.3", d.version)
    assertEquals("1", d.powerDp)
    assertEquals(HubIcon.Plug, d.icon)
  }

  @Test
  fun icons_followTheName_unlessTheFileSays() {
    assertEquals(HubIcon.Lamp, one(entry("Office lamps")).icon)
    assertEquals(HubIcon.TreeLights, one(entry("Christmas tree & Silver lamp")).icon)
    assertEquals(HubIcon.TreeLights, one(entry("Outside Christmas lights")).icon)
    assertEquals(HubIcon.Bulb, one(entry("Olivia’s lights")).icon)
    assertEquals(HubIcon.Coffee, one(entry("Plug 4", ""","icon":"coffee"""")).icon)
  }

  @Test
  fun homeShowsTheChosenDevices_inTheirOrder_orElseTheFirstSix() {
    val all = ('a'..'h').map { it.toString() }
    val plain = parseDevices(all.joinToString(",", "[", "]") { entry(it) })
    assertEquals(all.take(6), homeDevices(plain).map { it.name })
    val chosen =
        parseDevices(
            "[${entry("a")},${entry("b", ""","home":2""")},${entry("c", ""","home":1""")}]")
    assertEquals(listOf("c", "b"), homeDevices(chosen).map { it.name })
  }

  @Test
  fun aFileWithoutWhatIsNeeded_isRefused() {
    assertThrows(Exception::class.java) { parseDevices("not json") }
    assertThrows(Exception::class.java) { parseDevices("""[{"name":"a"}]""") }
  }

  @Test
  fun theKey_neverAppearsInPrintedForm() {
    assertTrue("0123456789abcdef" !in one(entry("Piano")).toString())
  }

  @Test
  fun aPushedFile_movesIntoPrivateStorage_unlessItIsBroken() {
    val dir = kotlin.io.path.createTempDirectory().toFile()
    val pushed = java.io.File(dir, "pushed")
    val private = java.io.File(dir, "private")
    assertEquals(false, HubDevices.take(pushed, private, ::parseDevices))
    pushed.writeText("[${entry("a")}]")
    assertEquals(true, HubDevices.take(pushed, private, ::parseDevices))
    assertEquals(false, pushed.exists())
    pushed.writeText("half a fi")
    assertEquals(false, HubDevices.take(pushed, private, ::parseDevices))
    assertEquals("a", parseDevices(private.readText()).single().name)
    dir.deleteRecursively()
  }

  @Test
  fun newAddresses_areSaved_leavingTheRestAlone() {
    val json = "[${entry("a", ""","home":3,"other":"kept"""")},${entry("b")}]"
    val moved = parseDevices(json).map { if (it.name == "a") it.copy(ip = "10.0.0.7") else it }
    val after = HubDevices.withAddresses(json, moved)
    assertEquals(listOf("10.0.0.7", "10.0.0.1"), parseDevices(after).map { it.ip })
    assertEquals(3, parseDevices(after)[0].home)
    assertTrue("kept" in after)
  }

  // --- what its answers mean --------------------------------------------------

  @Test
  fun readings_onAndOff() {
    val d = one(entry("Piano"))
    assertEquals(Reading(true, null), d.reading(mapOf("1" to true)))
    assertEquals(Reading(false, null), d.reading(mapOf("1" to false, "9" to 0)))
    assertThrows(IOException::class.java) { d.reading(mapOf("9" to 0)) }
  }

  @Test
  fun brightness_usesTheBulbsOwnRange() {
    val d = one(entry("Table lamp", mapping = bulb))
    assertEquals(Reading(true, 100), d.reading(mapOf("1" to true, "2" to "white", "3" to 255)))
    assertEquals(Reading(true, 50), d.reading(mapOf("1" to true, "2" to "white", "3" to 140)))
  }

  @Test
  fun brightness_ofAColour_isTheColoursOwn() {
    val d = one(entry("Table lamp", mapping = bulb))
    fun level(colour: String) =
        d.reading(mapOf("1" to true, "2" to "colour", "3" to 255, "5" to colour)).level
    assertEquals(50, level("80000000" + "00ff80")) // older bulbs: rrggbb hhhh ss vv
    assertEquals(50, level("0000" + "03e8" + "01f4")) // newer: hhhh ssss vvvv, out of 1000
    assertEquals(null, level("rubbish"))
  }

  @Test
  fun home_usesTheShortName_whenThereIsOne() {
    val d = one(entry("Christmas tree & Silver lamp", ""","short_name":"Christmas tree""""))
    val hub = DeviceHub(listOf(d), link, scope) {}
    assertEquals("Christmas tree", hub.devices.value.single().name)
    assertEquals("a", one(entry("a")).shortName)
  }

  // --- the manager ------------------------------------------------------------

  private class FakeLink : TuyaLink {
    val on = mutableMapOf<String, Boolean>()
    val down = mutableSetOf<String>()
    val oldKeys = mutableSetOf<String>()
    val asked = mutableListOf<String>()
    var slow = 0L
    var found = listOf<Announcement>()
    var searches = 0

    override fun exchange(device: TuyaDevice, power: Boolean?): Map<String, Any> {
      synchronized(asked) { asked += "${device.name} $power" }
      Thread.sleep(slow)
      if (device.key in oldKeys) throw NotUnderstood(IOException("wrong key?"))
      if (device.name in down && device.ip == "10.0.0.1") throw IOException("no answer")
      power?.let { on[device.name] = it }
      return mapOf("1" to (on[device.name] ?: false))
    }

    override fun find(): List<Announcement> = found.also { searches++ }
  }

  private val link = FakeLink()

  private fun hub(vararg names: String, saved: (List<TuyaDevice>) -> Unit = {}) =
      DeviceHub(names.map { one(entry(it)) }, link, scope, onMoved = saved)

  private fun DeviceHub.label(name: String) = devices.value.single { it.name == name }.label

  private fun eventually(check: () -> Boolean) = runBlocking {
    withTimeout(5000) { while (!check()) delay(5) }
  }

  @Test
  fun startsAsChecking_thenShowsTheTruth() {
    link.on["a"] = true
    val hub = hub("a", "b")
    assertEquals("Checking…", hub.label("a"))
    scope.launch { hub.watch() }
    eventually { hub.label("a") == "On" && hub.label("b") == "Off" }
  }

  @Test
  fun tapping_saysSoAtOnce_thenConfirms() {
    val hub = hub("a")
    runBlocking { hub.check("a") }
    link.slow = 150
    hub.press("a")
    assertEquals("Turning on…", hub.label("a"))
    hub.press("a") // an impatient second tap does nothing
    eventually { hub.label("a") == "On" }
    assertEquals(listOf("a null", "a true"), link.asked)
    hub.press("a")
    assertEquals("Turning off…", hub.label("a"))
    eventually { hub.label("a") == "Off" }
  }

  @Test
  fun aBackgroundCheck_doesNotUndoWhatATapIsShowing() {
    val hub = hub("a")
    runBlocking { hub.check("a") }
    link.slow = 150
    scope.launch { hub.check("a") }
    eventually { link.asked.size == 2 }
    hub.press("a")
    Thread.sleep(200)
    assertEquals("Turning on…", hub.label("a"))
    eventually { hub.label("a") == "On" }
  }

  @Test
  fun oneMissedCheck_isForgiven_butThreeAreNot() {
    val hub = hub("a")
    runBlocking {
      hub.check("a")
      link.down += "a"
      hub.check("a")
      hub.check("a")
      assertEquals("Off", hub.label("a"))
      hub.check("a")
      assertEquals("Offline", hub.label("a"))
      link.down.clear()
      hub.check("a")
      assertEquals("Off", hub.label("a"))
    }
  }

  @Test
  fun aFailedTap_isOfflineAtOnce_andTappingThatTriesAgain() {
    val hub = hub("a")
    runBlocking { hub.check("a") }
    link.down += "a"
    hub.press("a")
    eventually { hub.label("a") == "Offline" }
    link.down.clear()
    link.slow = 100
    hub.press("a")
    assertEquals("Trying…", hub.label("a"))
    eventually { hub.label("a") == "Off" } // looks again; never switches something unseen
    assertEquals("a null", link.asked.last())
  }

  @Test
  fun anUnreachableDevice_neverHoldsUpTheOthers() {
    val stuck =
        object : TuyaLink by link {
          override fun exchange(device: TuyaDevice, power: Boolean?): Map<String, Any> {
            if (device.name == "a") Thread.sleep(3000)
            return link.exchange(device, power)
          }
        }
    val hub = DeviceHub(listOf(one(entry("a")), one(entry("b"))), stuck, scope, onMoved = {})
    scope.launch { hub.watch() }
    runBlocking { withTimeout(1000) { while (hub.label("b") != "Off") delay(5) } }
    hub.press("b")
    runBlocking { withTimeout(1000) { while (hub.label("b") != "On") delay(5) } }
    assertEquals("Checking…", hub.label("a"))
  }

  @Test
  fun aDeviceThatMoved_isFoundAndRemembered() {
    var saved = emptyList<TuyaDevice>()
    link.down += "a"
    link.found = listOf(Announcement("id-a", "10.0.0.9", "3.4"), Announcement("else", "1.1.1.1", ""))
    val hub = hub("a", "b") { saved = it }
    hub.press("a")
    eventually { hub.label("a") == "Off" }
    assertEquals(listOf("10.0.0.9", "10.0.0.1"), saved.map { it.ip })
    assertEquals("3.4", saved[0].version)
  }

  @Test
  fun searching_isRationed() {
    link.down += "a"
    val hub = hub("a")
    runBlocking { repeat(4) { hub.check("a") } }
    assertEquals(1, link.searches)
  }

  // --- with the Tuya account ------------------------------------------------------

  private val oldKey = "0123456789abcdef"
  private val newKey = "fedcba9876543210"
  private var time = 0L
  private var syncs = 0

  private fun syncedHub(fresh: () -> List<TuyaDevice>) =
      DeviceHub(
          listOf(one(entry("a")), one(entry("b"))),
          link,
          scope,
          { syncs++; fresh() },
          { time }) {}

  private fun rekeyed() = listOf(one(entry("a")).copy(key = newKey), one(entry("b")))

  @Test
  fun aChangedKey_isFetchedAndUsed_withoutAsking() {
    link.oldKeys += oldKey
    link.on["a"] = true
    val hub = syncedHub { rekeyed() }
    runBlocking { hub.check("a") }
    eventually { hub.label("a") == "On" }
    assertEquals(1, syncs)
    assertEquals(0, link.searches) // it answered, so there is no need to look for it
  }

  @Test
  fun tappingADeviceWhoseKeyChanged_stillSwitchesIt() {
    val hub = syncedHub { rekeyed() }
    runBlocking { hub.check("a") }
    link.oldKeys += oldKey
    hub.press("a")
    eventually { hub.label("a") == "On" }
    assertTrue("a true" in link.asked)
  }

  @Test
  fun whenTheAccountIsNoHelp_itIsAskedLessAndLess() {
    link.oldKeys += oldKey
    val hub = syncedHub { throw IOException("expired") }
    runBlocking {
      repeat(6 * 60 * 24) { // a day, checking every ten seconds
        hub.check("a")
        time += 10_000
      }
    }
    assertTrue("$syncs syncs in a day", syncs in 8..13)
    assertEquals("Offline", hub.label("a"))
  }

  @Test
  fun namesAreUpdated_andDeletedDevicesLeave() {
    link.oldKeys += oldKey
    val hub = syncedHub { listOf(rekeyed()[0].copy(shortName = "Hall")) }
    runBlocking { hub.check("a") }
    eventually { hub.devices.value.map { it.label to it.name } == listOf("Off" to "Hall") }
    hub.press("id-b") // a tap that was already on its way does no harm
    runBlocking { hub.check("b") }
    assertEquals(1, hub.devices.value.size)
  }

  // --- over a real socket -------------------------------------------------------

  private val vectors =
      JSONObject(javaClass.getResource("/tuya-vectors.json")!!.readText()).getJSONObject("3.3")

  private fun bytes(name: String) =
      vectors.getString(name).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

  /** A device that answers each message it gets with the next of [replies]. */
  private fun device(vararg replies: List<String>, use: (LanLink, TuyaDevice) -> Unit) {
    ServerSocket(0).use { server ->
      thread(isDaemon = true) {
        runCatching {
          server.accept().use { s ->
            val codec = TuyaCodec("x", "0123456789abcdef", "3.3")
            val input = DataInputStream(s.getInputStream())
            for (r in replies) {
              codec.read(input)
              r.forEach { s.getOutputStream().write(bytes(it)) }
            }
            input.read()
          }
        }
      }
      use(LanLink(port = server.localPort, patienceMs = 500), one(entry("a")).copy(ip = "127.0.0.1"))
    }
  }

  @Test
  fun overTheNetwork_switchesThenReadsBack_pastAnyUpdates() =
      device(listOf("ack", "push"), listOf("reply")) { lan, d ->
        assertEquals(true, lan.exchange(d, true)["1"])
      }

  @Test
  fun overTheNetwork_aWrongKey_isToldApartFromNothingThere() {
    ServerSocket(0).use { server ->
      thread(isDaemon = true) {
        runCatching {
          while (true) server.accept().use { s ->
            TuyaCodec("x", "0123456789abcdef", "3.3").read(DataInputStream(s.getInputStream()))
            s.getOutputStream().write(bytes("reply"))
            Thread.sleep(50)
          }
        }
      }
      val d = one(entry("a")).copy(ip = "127.0.0.1", key = newKey)
      assertThrows(NotUnderstood::class.java) {
        LanLink(server.localPort, patienceMs = 500).exchange(d, null)
      }
    }
  }

  @Test
  fun overTheNetwork_nothingThere_givesUpInGoodTime() {
    val port = ServerSocket(0).use { it.localPort }
    val began = System.currentTimeMillis()
    assertThrows(IOException::class.java) {
      LanLink(port, patienceMs = 500).exchange(one(entry("a")).copy(ip = "127.0.0.1"), null)
    }
    assertTrue(System.currentTimeMillis() - began < 4000)
  }
}
