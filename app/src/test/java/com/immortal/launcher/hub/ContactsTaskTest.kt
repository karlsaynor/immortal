/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactsTaskTest {
  /** Meta's Home, on its Home tab until Apps is pressed; Contacts opens its own app. */
  private class Meta(var tab: String? = "home") : CallScreen {
    val pressed = mutableListOf<String>()
    var front: String? = null

    override fun buttons(): List<String>? =
        when (tab) {
          null -> null
          "home" -> listOf("Ambient mode", "Home", "Apps", "Aaron Bell, Favourite")
          else -> listOf("Ambient mode", "Home", "Apps", "Contacts, ", "App Store, ", "Settings, ")
        }

    override fun press(button: String): Boolean {
      pressed += button
      when (button) {
        "Apps" -> tab = "apps"
        "Contacts, " -> {
          tab = null
          front = "com.facebook.alohaapps.contacts"
        }
      }
      return true
    }

    override fun more() = false
  }

  private fun ContactsTask.run(meta: Meta, times: Int = 50): CallStep {
    repeat(times) {
      val now = step(meta, meta.front)
      if (now != CallStep.Wait) return now
    }
    return CallStep.Wait
  }

  @Test
  fun fromMetasHome_itGoesToApps_thenContacts() {
    val meta = Meta()
    assertEquals(CallStep.Done, ContactsTask().run(meta))
    assertEquals(listOf("Apps", "Contacts, "), meta.pressed)
  }

  @Test
  fun whenAppsIsAlreadyShowing_straightToContacts() {
    val meta = Meta(tab = "apps")
    assertEquals(CallStep.Done, ContactsTask().run(meta))
    assertEquals(listOf("Contacts, "), meta.pressed)
  }

  @Test
  fun waitsForMetasHome_toCome() {
    val meta = Meta(tab = null)
    val task = ContactsTask()
    assertEquals(CallStep.Wait, task.step(meta, "com.immortal.launcher"))
    meta.tab = "home"
    assertEquals(CallStep.Done, task.run(meta))
  }

  @Test
  fun aButtonIsNotPressedOverAndOver_whileTheScreenCatchesUp() {
    val meta =
        object : CallScreen {
          val pressed = mutableListOf<String>()

          override fun buttons() = listOf("Home", "Apps")

          override fun press(button: String): Boolean {
            pressed += button
            return true
          }

          override fun more() = false
        }
    val task = ContactsTask()
    repeat(4) { task.step(meta, "com.facebook.alohaapps.launcher") }
    assertEquals(listOf("Apps"), meta.pressed)
  }

  @Test
  fun metasHome_showingOnlyItsClock_isWokenFirst() {
    val meta = Meta(tab = "clock")
    val idle =
        object : CallScreen by meta {
          var woken = false

          override fun buttons() = if (woken) meta.buttons() else emptyList()

          override fun wake() = true.also { woken = true }
        }
    val task = ContactsTask()
    var step = CallStep.Wait
    repeat(50) { if (step == CallStep.Wait) step = task.step(idle, meta.front) }
    assertEquals(CallStep.Done, step)
  }

  @Test
  fun withNoContactsToBeFound_itGivesUp() {
    val nothing =
        object : CallScreen {
          override fun buttons() = listOf("Home")

          override fun press(button: String) = true

          override fun more() = false
        }
    val task = ContactsTask()
    var last = CallStep.Wait
    repeat(200) { if (last == CallStep.Wait) last = task.step(nothing, "com.facebook.alohaapps.launcher") }
    assertEquals(CallStep.NotFound, last)
  }

  @Test
  fun leavingContactsForMetasHome_comesBackHome_butACallIsLeftAlone() {
    val watch = ContactsWatch()
    assertEquals(AfterStep.Watch, watch.step("com.facebook.alohaapps.contacts"))
    assertEquals(AfterStep.GoHome, watch.step("com.facebook.alohaapps.launcher"))
    assertEquals(AfterStep.Stop, ContactsWatch().step("com.facebook.aloha.app.whatsapp"))
    assertEquals(AfterStep.Stop, ContactsWatch().step("com.immortal.launcher"))
  }

  @Test
  fun backFromTheContactsList_goesStraightHome_butNotFromACardOrTheKeyboard() {
    val contacts = "com.facebook.alohaapps.contacts"
    val list = listOf("Search for people and groups", "Suggested", "Recent", "Favourites")
    assertEquals(true, ContactsWatch.backLeaves(contacts, list, keyboard = false))
    assertEquals(false, ContactsWatch.backLeaves(contacts, list, keyboard = true))
    assertEquals(false, ContactsWatch.backLeaves(contacts, listOf("Video call", "Audio call"), keyboard = false))
    assertEquals(false, ContactsWatch.backLeaves("com.android.chrome", list, keyboard = false))
  }
}
