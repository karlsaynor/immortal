/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallsTest {
  /** Stands in for Meta's Home: pages of buttons, by what they say to a screen reader. */
  private class FakeHome(vararg pages: List<String>) : CallScreen {
    var pages = pages.toList()
    var page = 0
    var opensAfter = 0
    var left = false
    val pressed = mutableListOf<String>()

    override fun buttons(): List<String>? =
        when {
          left -> null
          opensAfter-- > 0 -> null
          else -> pages[page]
        }

    override fun press(button: String) = true.also { pressed += button }

    override fun more() = (page < pages.size - 1).also { if (it) page++ }
  }

  private val first = listOf("Home", "Apps", "Ana Smith, Favourite", "Ben Smith, Favourite")
  private val second = listOf("Cat Jones, Favourite", "Add favourites, ", "Ana Smith, Recent", "Dan, Missed")

  private fun CallTask.run(home: FakeHome, looks: Int = 50): CallStep {
    repeat(looks) { step(home).let { if (it != CallStep.Wait) return it } }
    return CallStep.Wait
  }

  @Test
  fun findsFavourites_inOrder_acrossPages_andNobodyElse() {
    val task = CallTask(null)
    assertEquals(CallStep.Done, task.run(FakeHome(first, second)))
    assertEquals(listOf("Ana Smith", "Ben Smith", "Cat Jones"), task.favourites)
  }

  @Test
  fun understandsAmericanSpelling() {
    val task = CallTask(null)
    task.run(FakeHome(listOf("Ana Smith, Favorite", "Add favorites, ")))
    assertEquals(listOf("Ana Smith"), task.favourites)
  }

  @Test
  fun pressesTheRightPerson_once_whenTheScreenIsReady() {
    val home = FakeHome(first, second).apply { opensAfter = 4 }
    assertEquals(CallStep.Done, CallTask("Cat Jones").run(home))
    assertEquals(listOf("Cat Jones, Favourite"), home.pressed)
  }

  @Test
  fun neverPressesSomeoneWithASimilarName() {
    val home = FakeHome(listOf("Ana Smithson, Favourite", "Ana, Favourite", "Call Ana Smith", "Add favourites, "))
    assertEquals(CallStep.NotFound, CallTask("Ana Smith").run(home))
    assertTrue(home.pressed.isEmpty())
  }

  @Test
  fun someoneNoLongerAFavourite_isNotRungFromTheRecents() {
    val home = FakeHome(listOf("Ben Smith, Favourite", "Add favourites, ", "Ana Smith, Recent"))
    assertEquals(CallStep.NotFound, CallTask("Ana Smith").run(home))
    assertTrue(home.pressed.isEmpty())
  }

  @Test
  fun waitsForThePeopleToLoad_behindTheButtons() {
    val home = FakeHome(listOf("Home", "Add favourites, "))
    val task = CallTask("Ana Smith")
    assertEquals(CallStep.Wait, task.step(home))
    home.pages = listOf(listOf("Home", "Ana Smith, Favourite", "Add favourites, "))
    assertEquals(CallStep.Done, task.step(home))
    assertEquals(listOf("Ana Smith, Favourite"), home.pressed)
  }

  @Test
  fun givesUp_ifTheScreenNeverOpens() {
    val home = FakeHome(first).apply { opensAfter = 999 }
    assertEquals(CallStep.NotFound, CallTask("Ana Smith").run(home))
  }

  @Test
  fun leavingTheScreen_callsItOff() {
    val home = FakeHome(listOf("Home"))
    val task = CallTask("Ana Smith")
    task.step(home)
    home.left = true
    assertEquals(CallStep.Left, task.step(home))
    assertTrue(home.pressed.isEmpty())
  }

  @Test
  fun buttonsUseFirstNames_unlessTwoPeopleShareOne() {
    assertEquals(listOf("Ana", "Ben"), people(listOf("Ana Smith", "Ben Smith")).map { it.short })
    assertEquals(listOf("Ana S", "Ana J", "Ben"), people(listOf("Ana Smith", "Ana Jones", "Ben")).map { it.short })
    assertEquals("A", people(listOf("ana")).single().initial)
  }

  @Test
  fun favourites_areSavedAndReadBack() {
    val names = listOf("Ana \"Nan\" Smith", "Zoë, Ben & co")
    assertEquals(names, readNames(writeNames(names)))
    assertEquals(emptyList<String>(), readNames(null))
    assertFalse(readNames("broken").isNotEmpty())
  }
}
