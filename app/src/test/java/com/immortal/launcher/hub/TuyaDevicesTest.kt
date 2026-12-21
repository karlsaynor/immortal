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
import org.junit.Assert.assertFalse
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
         "3":{"code":"bright_value","values":{"min":25,"max":255}},
         "4":{"code":"temp_value","values":{"min":0,"max":255}},"5":{"code":"colour_data"}"""

  private fun one(json: String) = parseDevices("[$json]").single()

  // --- the file --------------------------------------------------------------

  @Test
  fun readsTheSameFileTheMacUses() {
    val d = one(entry("Radio"))
    assertEquals("Radio", d.name)
    assertEquals("Lounge", d.room)
    assertEquals("3.3", d.version)
    assertEquals("1", d.powerDp)
    assertEquals(HubIcon.Plug, d.icon)
  }

  @Test
  fun icons_followTheName_unlessTheFileSays() {
    assertEquals(HubIcon.Lamp, one(entry("Desk lamps")).icon)
    assertEquals(HubIcon.TreeLights, one(entry("Small tree & Shelf lamp")).icon)
    assertEquals(HubIcon.TreeLights, one(entry("Garden Christmas lights")).icon)
    assertEquals(HubIcon.Bulb, one(entry("Sewing lights")).icon)
    assertEquals(HubIcon.Coffee, one(entry("Plug 4", ""","icon":"coffee"""")).icon)
  }

  @Test
  fun homeShowsTheChosenDevicesFirst_thenTheRest_exceptHiddenOnes() {
    val all =
        parseDevices(
            "[${entry("a")},${entry("b", ""","home":2""")},${entry("c", ""","home":1""")}," +
                "${entry("d", ""","home":3,"hidden":true""")}]")
    val hub = DeviceHub(all, link, scope) {}
    assertEquals(listOf("c", "b", "a"), onHome(hub.devices.value).map { it.name })
  }

  @Test
  fun choicesMadeOnThePortal_areSaved_andSurviveANewFile() {
    val json = "[${entry("a", ""","home":3""")},${entry("b")}]"
    val changed = HubDevices.withChoice(HubDevices.withChoice(json, "id-a", "hidden", true), "id-b", "stays_on", true)
    val (a, b) = parseDevices(changed)
    assertEquals(listOf(true, false, 3), listOf(a.hidden, a.staysOn, a.home))
    assertEquals(listOf(false, true), listOf(b.hidden, b.staysOn))
    val pushed = parseDevices(HubDevices.withChoicesFrom(changed, "[${entry("b")},${entry("a")},${entry("new")}]"))
    assertEquals(listOf(false, true, false), pushed.map { it.hidden })
    assertEquals(listOf(true, false, false), pushed.map { it.staysOn })
    val back = parseDevices(HubDevices.withChoice(changed, "id-a", "hidden", false))
    assertEquals(listOf(false, 3), listOf(back[0].hidden, back[0].home))
  }

  @Test
  fun aFileWithoutWhatIsNeeded_isRefused() {
    assertThrows(Exception::class.java) { parseDevices("not json") }
    assertThrows(Exception::class.java) { parseDevices("""[{"name":"a"}]""") }
  }

  @Test
  fun theKey_neverAppearsInPrintedForm() {
    assertTrue("0123456789abcdef" !in one(entry("Radio")).toString())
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
    val d = one(entry("Radio"))
    assertEquals(Reading(true, null), d.reading(mapOf("1" to true)))
    assertEquals(Reading(false, null), d.reading(mapOf("1" to false, "9" to 0)))
    assertThrows(IOException::class.java) { d.reading(mapOf("9" to 0)) }
  }

  @Test
  fun brightness_usesTheBulbsOwnRange() {
    val d = one(entry("Corner lamp", mapping = bulb))
    assertEquals(Reading(true, 100), d.reading(mapOf("1" to true, "2" to "white", "3" to 255)))
    assertEquals(Reading(true, 50), d.reading(mapOf("1" to true, "2" to "white", "3" to 140)))
  }

  @Test
  fun brightness_ofAColour_isTheColoursOwn() {
    val d = one(entry("Corner lamp", mapping = bulb))
    fun level(colour: String) =
        d.reading(mapOf("1" to true, "2" to "colour", "3" to 255, "5" to colour)).level
    assertEquals(50, level("80000000" + "00ff80")) // older bulbs: rrggbb hhhh ss vv
    assertEquals(50, level("0000" + "03e8" + "01f4")) // newer: hhhh ssss vvvv, out of 1000
    assertEquals(null, level("rubbish"))
  }

  private val white = mapOf("1" to true, "2" to "white", "3" to 140, "4" to 0, "5" to "ff00000000ffff")

  @Test
  fun settingBrightness_turnsItOn_andKeepsToTheBulbsRange() {
    val d = one(entry("Corner lamp", mapping = bulb))
    assertEquals(mapOf("1" to true, "3" to 255), d.values(Change(level = 100), white))
    assertEquals(mapOf("1" to true, "3" to 27), d.values(Change(level = 1), white))
    assertEquals(mapOf("1" to true, "3" to 27), d.values(Change(level = 0), white))
  }

  @Test
  fun dimmingAColour_dimsTheColour_notTheWhite() {
    val d = one(entry("Corner lamp", mapping = bulb))
    val blue = white + ("2" to "colour") + ("5" to "0000ff00f0ffff")
    assertEquals(mapOf("1" to true, "5" to "00008000f0ff80"), d.values(Change(level = 50), blue))
    val newer = white + ("2" to "colour") + ("5" to "00f003e803e8")
    assertEquals(mapOf("1" to true, "5" to "00f003e801f4"), d.values(Change(level = 50), newer))
  }

  @Test
  fun colours_useTheBulbsRealWhites_andKeepTheBrightness() {
    val d = one(entry("Corner lamp", mapping = bulb))
    assertEquals(
        mapOf("1" to true, "2" to "white", "4" to 255, "3" to 140),
        d.values(Change(colour = HubColour.Daylight), white))
    val blue = d.values(Change(colour = HubColour.Blue), white)
    assertEquals(listOf(true, "colour"), listOf(blue["1"], blue["2"]))
    assertEquals(Reading(true, 50, HubColour.Blue), d.reading(white + blue))
  }

  @Test
  fun everyColour_isRecognisedWhenReadBack_atAnyBrightness() {
    val noWhites = bulb.replace("temp_value", "other")
    for (mapping in listOf(bulb, noWhites, noWhites.replace("colour_data", "colour_data_v2"))) {
      val d = one(entry("Corner lamp", mapping = mapping))
      for (c in HubColour.entries) for (level in listOf(5, 50, 100)) {
        val after = white + d.values(Change(level = level, colour = c), white)
        assertEquals("$c at $level", c, d.reading(after).colour)
        assertEquals("$c at $level", level, d.reading(after).level)
      }
    }
  }

  @Test
  fun aPlug_cannotBeDimmedOrColoured() {
    val d = one(entry("Radio"))
    assertEquals(mapOf("1" to true), d.values(Change(level = 50, colour = HubColour.Pink), mapOf("1" to false)))
    val shown = DeviceHub(listOf(d), link, scope) {}.devices.value.single()
    assertEquals(listOf(false, false), listOf(shown.canDim, shown.canColour))
  }

  @Test
  fun home_usesTheShortName_whenThereIsOne() {
    val d = one(entry("Small tree & Shelf lamp", ""","short_name":"Small tree""""))
    val hub = DeviceHub(listOf(d), link, scope) {}
    assertEquals("Small tree", hub.devices.value.single().name)
    assertEquals("Small tree & Shelf lamp", hub.devices.value.single().fullName)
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
    val sent = mutableListOf<Map<String, Any>>()
    val bulbs = mutableMapOf<String, Map<String, Any>>()

    override fun exchange(device: TuyaDevice, values: Map<String, Any>): Map<String, Any> {
      val power = values["1"] as Boolean?
      synchronized(asked) {
        asked += "${device.name} $power"
        if (values.isNotEmpty()) sent += values
      }
      Thread.sleep(slow)
      if (device.key in oldKeys) throw NotUnderstood(IOException("wrong key?"))
      if (device.name in down && device.ip == "10.0.0.1") throw IOException("no answer")
      power?.let { on[device.name] = it }
      bulbs[device.name]?.let { now -> return (now + values).also { bulbs[device.name] = it } }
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
          override fun exchange(device: TuyaDevice, values: Map<String, Any>): Map<String, Any> {
            if (device.name == "a") Thread.sleep(3000)
            return link.exchange(device, values)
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

  private fun bulbHub() =
      DeviceHub(listOf(one(entry("a", mapping = bulb))), link, scope, onMoved = {}).also {
        link.bulbs["a"] = white
        runBlocking { it.check("a") }
        link.sent.clear()
      }

  @Test
  fun slidingBrightness_showsAtOnce_andOnlySendsWhatTheBulbCanKeepUpWith() {
    val hub = bulbHub()
    link.slow = 100
    for (level in 10..90) {
      hub.adjust("a", level = level)
      assertEquals("On, $level%", hub.label("a"))
      Thread.sleep(2)
    }
    Thread.sleep(50)
    assertEquals("On, 90%", hub.label("a")) // an answer to an earlier step does not pull it back
    eventually { link.bulbs["a"]!!["3"] == 232 }
    assertTrue("${link.sent.size} messages", link.sent.size in 2..6)
    Thread.sleep(150)
    assertEquals("On, 90%", hub.label("a"))
  }

  @Test
  fun choosingAColour_keepsTheBrightnessJustSet() {
    val hub = bulbHub()
    link.slow = 50
    hub.adjust("a", level = 30)
    hub.adjust("a", colour = HubColour.Pink)
    eventually { link.bulbs["a"]!!["2"] == "colour" }
    Thread.sleep(150)
    val now = hub.devices.value.single()
    assertEquals(listOf(30, HubColour.Pink), listOf(now.level, now.colour))
  }

  @Test
  fun switchingOff_straightAfterDimming_isNotLost() {
    val hub = bulbHub()
    link.slow = 100
    hub.adjust("a", level = 30)
    hub.press("a")
    eventually { hub.label("a") == "Off" }
    assertEquals(false, link.bulbs["a"]!!["1"])
  }

  @Test
  fun somethingOffline_isNotAdjusted() {
    val hub = hub("a")
    hub.adjust("a", level = 30) // not heard from yet
    assertEquals("Checking…", hub.label("a"))
    assertTrue(link.asked.isEmpty())
  }

  @Test
  fun allOff_leavesOffOnesAndStayOnOnesAlone_andDoesNotWaitForTheOffline() {
    val list = listOf(entry("a"), entry("b"), entry("c", ""","stays_on":true"""), entry("d")).map(::one)
    link.on += mapOf("a" to true, "c" to true, "d" to true)
    val hub = DeviceHub(list, link, scope, onMoved = {})
    runBlocking { listOf("a", "b", "c", "d").forEach { hub.check(it) } }
    assertEquals(listOf("a", "d"), turnsOff(hub.devices.value).map { it.name })
    link.down += "d"
    link.asked.clear()
    hub.allOff(turnsOff(hub.devices.value))
    eventually { hub.label("a") == "Off" && hub.label("d") == "Offline" }
    assertEquals("On", hub.label("c"))
    assertEquals(0, link.asked.count { it.startsWith("b") || it.startsWith("c") })
  }

  @Test
  fun choices_showAtOnce_andAreHandedOver() {
    val saved = mutableListOf<String>()
    val hub = DeviceHub(listOf(one(entry("a"))), link, scope, onChoice = { id, what, yes -> saved += "$id $what $yes" }) {}
    hub.showOnHome("id-a", false)
    hub.staysOn("id-a", true)
    assertEquals(listOf(true, true), hub.devices.value.single().let { listOf(it.hidden, it.staysOn) })
    eventually { saved.toSet() == setOf("id-a hidden true", "id-a stays_on true") }
  }

  // --- when only the internet can reach it ------------------------------------------

  private class FakeInternet : Internet {
    var on = true
    var down = false
    var reads = 0

    override fun read(device: TuyaDevice): Map<String, Any> {
      reads++
      if (down) throw IOException("offline there too")
      return mapOf("1" to on)
    }

    override fun write(device: TuyaDevice, values: Map<String, Any>) {
      if (down) throw IOException("offline there too")
      on = values["1"] as Boolean
    }
  }

  private val internet = FakeInternet()
  private var moment = 0L
  private var near = false
  private val backed = BackupLink(link, internet, { near }, { moment })
  private val lamp = one(entry("a"))

  @Test
  fun withTheDeviceInReach_theInternetIsNeverUsed() {
    link.on["a"] = true
    assertEquals(mapOf("1" to true), backed.exchange(lamp, emptyMap()))
    backed.exchange(lamp, mapOf("1" to false))
    assertEquals(0, internet.reads)
    assertFalse(backed.away(lamp.id))
    assertTrue(internet.on)
  }

  @Test
  fun outOfReach_itIsReadAndSwitchedThroughTheInternet() {
    link.down += "a"
    assertEquals(mapOf("1" to true), backed.exchange(lamp, emptyMap()))
    assertTrue(backed.away(lamp.id))
    assertEquals(mapOf("1" to false), backed.exchange(lamp, mapOf("1" to false)))
    assertFalse(internet.on)
    assertEquals("the Wi-Fi is not tried again for every tap", 1, link.asked.size)
  }

  @Test
  fun theInternetIsAskedSparingly_becauseTuyaLimitsIt() {
    link.down += "a"
    repeat(20) {
      backed.exchange(lamp, emptyMap())
      moment += 30_000
    }
    assertEquals(1, internet.reads)
    moment += 60_000
    backed.exchange(lamp, emptyMap())
    assertEquals(2, internet.reads)
  }

  @Test
  fun afterSwitching_itSoonChecksThatItHappened() {
    link.down += "a"
    backed.exchange(lamp, mapOf("1" to false))
    internet.on = true // it did not
    assertEquals(mapOf("1" to false), backed.exchange(lamp, emptyMap()))
    moment += 30_000
    assertEquals(mapOf("1" to true), backed.exchange(lamp, emptyMap()))
  }

  @Test
  fun backInReach_itReturnsToTheWiFi() {
    link.down += "a"
    backed.exchange(lamp, emptyMap())
    link.down.clear()
    near = true
    moment += 5 * 60_000
    link.on["a"] = false
    assertEquals(mapOf("1" to false), backed.exchange(lamp, emptyMap()))
    assertFalse(backed.away(lamp.id))
  }

  @Test
  fun offlineEverywhere_isOffline_andTuyaIsNotPestered_untilSomeoneTaps() {
    link.down += "a"
    internet.down = true
    repeat(5) {
      assertThrows(IOException::class.java) { backed.exchange(lamp, emptyMap()) }
      moment += 10_000
    }
    assertEquals(1, internet.reads)
    assertFalse(backed.away(lamp.id))
    internet.down = false
    backed.lookAgain(lamp.id)
    assertEquals(mapOf("1" to true), backed.exchange(lamp, emptyMap()))
  }

  @Test
  fun aWrongKey_isSortedOut_ratherThanWorkedAround() {
    link.oldKeys += lamp.key
    assertThrows(NotUnderstood::class.java) { backed.exchange(lamp, emptyMap()) }
    assertEquals(0, internet.reads)
  }

  @Test
  fun home_showsADeviceOnTheInternet_asOn_andStillLooksForItNearby() {
    link.down += "a"
    val hub = DeviceHub(listOf(lamp), backed, scope) {}
    runBlocking { hub.check("a") }
    val shown = hub.devices.value.single()
    assertEquals("On", shown.label)
    assertTrue(shown.away)
    assertEquals(1, link.searches)
    hub.press("a")
    eventually { !internet.on && hub.label("a") == "Off" }
  }

  @Test
  fun searching_isRationed() {
    link.down += "a"
    val hub = hub("a")
    runBlocking { repeat(4) { hub.check("a") } }
    assertEquals(1, link.searches)
  }

  /** Some announce themselves only every quarter of a minute, so one listen can miss them. */
  @Test
  fun aNewDevice_isLookedForUntilItsAddressIsFound_evenWhileTuyaReachesIt() {
    link.down += "a"
    var moment = 0L
    val saved = mutableListOf<TuyaDevice>()
    val away =
        object : TuyaLink by link {
          override fun away(id: String) = true
          override fun exchange(device: TuyaDevice, values: Map<String, Any>) = mapOf<String, Any>("1" to true)
        }
    val hub = DeviceHub(listOf(one(entry("a")).copy(ip = "")), away, scope, clock = { moment }) { saved += it }
    fun checkLater() = runBlocking { hub.check("a") }.also { moment += 60_000 }
    checkLater()
    checkLater()
    assertEquals(2, link.searches)
    link.found = listOf(Announcement("id-a", "10.0.0.9", "3.1"))
    checkLater()
    assertEquals(listOf("10.0.0.9", "3.1"), saved.single().let { listOf(it.ip, it.version) })
    checkLater()
    assertEquals(3, link.searches) // found, so there is nothing left to look for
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

  @Test
  fun syncingByHand_saysWhatHappened() {
    val before = listOf(one(entry("a")), one(entry("b")))
    var fresh: () -> List<TuyaDevice> = { before }
    val hub = syncedHub { fresh() }
    fun sync(): SyncState {
      hub.syncNow()
      assertEquals(SyncState.Busy, hub.sync.value)
      eventually { hub.sync.value != SyncState.Busy }
      return hub.sync.value!!
    }
    assertEquals(SyncState.Done(0), sync())
    fresh = { listOf(before[0].copy(room = "Hall"), before[1].copy(key = newKey)) }
    assertEquals(SyncState.Done(2), sync())
    assertEquals("Hall", hub.devices.value[0].room)
    fresh = { throw IOException("expired") }
    assertEquals(SyncState.Failed, sync())
    assertEquals(null, hub("a").sync.value) // without an account there is nothing to offer
  }

  @Test
  fun aDeviceAddedInTheAccount_asksForTheListToBeOpenedAgain() {
    val before = listOf(one(entry("a")), one(entry("b")))
    var fresh: () -> List<TuyaDevice> = { before }
    val hub = syncedHub { fresh() }
    hub.syncNow()
    eventually { hub.sync.value != SyncState.Busy }
    assertEquals(false, hub.outOfDate.value)
    fresh = { before + one(entry("c")) }
    hub.syncNow()
    eventually { hub.sync.value != SyncState.Busy }
    assertEquals(SyncState.Done(1), hub.sync.value)
    assertEquals(true, hub.outOfDate.value)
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
        assertEquals(true, lan.exchange(d, mapOf("1" to true))["1"])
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
        LanLink(server.localPort, patienceMs = 500).exchange(d, emptyMap())
      }
    }
  }

  @Test
  fun overTheNetwork_nothingThere_givesUpInGoodTime() {
    val port = ServerSocket(0).use { it.localPort }
    val began = System.currentTimeMillis()
    assertThrows(IOException::class.java) {
      LanLink(port, patienceMs = 500).exchange(one(entry("a")).copy(ip = "127.0.0.1"), emptyMap())
    }
    assertTrue(System.currentTimeMillis() - began < 4000)
  }
}
