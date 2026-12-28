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

  /** Freshly started, Meta's Home shows only a clock until it is touched. */
  private class IdleHome(private val people: List<String>) : CallScreen {
    var woken = 0
    val pressed = mutableListOf<String>()

    override fun buttons() = if (woken > 0) people else emptyList()

    override fun press(button: String) = true.also { pressed += button }

    override fun more() = false

    override fun wake() = (woken == 0).also { if (it) woken++ }
  }

  @Test
  fun metasHome_showingOnlyItsClock_isWokenFirst() {
    val home = IdleHome(first)
    val task = CallTask("Ben Smith")
    var step = CallStep.Wait
    repeat(50) { if (step == CallStep.Wait) step = task.step(home) }
    assertEquals(CallStep.Done, step)
    assertEquals(1, home.woken)
    assertEquals(listOf("Ben Smith, Favourite"), home.pressed)
  }

  @Test
  fun peopleSlowToLoad_areWaitedFor_whenThereSeemToBeNone() {
    val home = FakeHome(listOf("Home", "Add favourites, "))
    val task = CallTask("Ana Smith")
    repeat(8) { assertEquals(CallStep.Wait, task.step(home)) }
    home.pages = listOf(first)
    assertEquals(CallStep.Done, task.step(home))
  }

  @Test
  fun favouritesAllGoneAtOnce_areNotForgotten_butOneRemovedIs() {
    assertEquals(null, peopleToKeep(listOf("Ana", "Ben"), emptyList()))
    assertEquals(listOf("Ana"), peopleToKeep(listOf("Ana", "Ben"), listOf("Ana")))
    assertEquals(emptyList<String>(), peopleToKeep(emptyList(), emptyList()))
    assertEquals(emptyList<String>(), peopleToKeep(null, emptyList()))
  }

  @Test
  fun someoneMissing_isPutDownToTheRightThing() {
    val all = RingTask("Ana Smith", CallWay.Video)
    all.run(FakeHome(listOf("Home", "Add favourites, ")), FakeCard())
    assertTrue(all.nobodyThere)
    val one = RingTask("Ana Smith", CallWay.Video)
    one.run(FakeHome(listOf("Ben Smith, Favourite", "Add favourites, ")), FakeCard())
    assertFalse(one.nobodyThere)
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

  // --- video or audio ---------------------------------------------------------------

  /** Stands in for the person's card, which opens after their button on Meta's Home is pressed. */
  private class FakeCard(vararg buttons: List<String>) : CardScreen {
    var buttons: List<List<String>>? = buttons.toList()
    var opensAfter = 0
    override var front: String? = "com.facebook.alohaapps.contacts"
    override var inCall = false
    val pressed = mutableListOf<Int>()

    override fun buttons() = if (opensAfter-- > 0) null else buttons

    override fun press(button: Int) = true.also { pressed += button }
  }

  private val card = arrayOf(listOf("Close"), listOf("Start voice call", "Audio"), listOf("Video"))

  private fun RingTask.run(home: FakeHome, card: FakeCard, looks: Int = 100): CallStep {
    repeat(looks) { step(home, card).let { if (it != CallStep.Wait) return it } }
    return CallStep.Wait
  }

  @Test
  fun videoAndAudio_eachPressTheirOwnButton_once() {
    for ((way, button) in listOf(CallWay.Audio to 1, CallWay.Video to 2)) {
      val screen = FakeCard(*card).apply { opensAfter = 3 }
      val home = FakeHome(first)
      RingTask("Ana Smith", way).run(home, screen)
      assertEquals(listOf("Ana Smith, Favourite"), home.pressed)
      assertEquals(listOf(button), screen.pressed)
    }
  }

  @Test
  fun theCoverStays_untilTheCallScreenIsThere_andConnecting() {
    val screen = FakeCard(*card)
    val task = RingTask("Ana Smith", CallWay.Video)
    assertEquals(CallStep.Wait, task.run(FakeHome(first), screen, 4))
    assertEquals(1, screen.pressed.size)
    screen.inCall = true // the sound can start while the card is still in front
    assertEquals(CallStep.Wait, task.run(FakeHome(first), screen, 6))
    screen.front = "com.facebook.aloha.app.whatsapp"
    assertEquals(CallStep.Wait, task.step(FakeHome(first), screen))
    assertEquals(CallStep.Done, task.run(FakeHome(first), screen, 3))
  }

  @Test
  fun aCallScreenAskingForSomething_isShownAfterAMoment() {
    // Such as to turn the camera back on, when no call has begun.
    val screen = FakeCard(*card)
    val task = RingTask("Ana Smith", CallWay.Video)
    task.run(FakeHome(first), screen, 4)
    screen.front = "com.facebook.aloha.app.whatsapp"
    assertEquals(CallStep.Wait, task.step(FakeHome(first), screen))
    assertEquals(CallStep.Done, task.run(FakeHome(first), screen, 12))
  }

  @Test
  fun aCardItCannotRead_isHandedOver_withNothingPressed() {
    for (buttons in
        listOf(
            arrayOf(listOf("Close"), listOf("Video message")),
            arrayOf(listOf("Video"), listOf("Start video call")))) {
      val screen = FakeCard(*buttons)
      assertEquals(CallStep.Choose, RingTask("Ana Smith", CallWay.Video).run(FakeHome(first), screen))
      assertTrue(screen.pressed.isEmpty())
    }
  }

  @Test
  fun aCallThatNeverStarts_isHandedOver_andNotPressedAgain() {
    val screen = FakeCard(*card)
    assertEquals(CallStep.Choose, RingTask("Ana Smith", CallWay.Audio).run(FakeHome(first), screen))
    assertEquals(1, screen.pressed.size)
  }

  @Test
  fun cancel_isTakenAway_onceTheCallIsPlaced() {
    var placed = 0
    val task = RingTask("Ana Smith", CallWay.Video) { placed++ }
    val screen = FakeCard(*card).apply { opensAfter = 2 }
    task.step(FakeHome(first), screen)
    assertEquals(0, placed)
    task.run(FakeHome(first), screen, 5)
    assertEquals(1, placed)
  }

  @Test
  fun someoneNotFound_neverGetsAsFarAsACard() {
    val screen = FakeCard(*card)
    assertEquals(CallStep.NotFound, RingTask("Zed", CallWay.Video).run(FakeHome(first, second), screen))
    assertTrue(screen.pressed.isEmpty())
  }

  // --- after a call -----------------------------------------------------------------

  private val whatsapp = "com.facebook.aloha.app.whatsapp"
  private val metaHome = "com.facebook.alohaapps.launcher"
  private val ours = "com.immortal.launcher"

  private fun AfterCall.looks(n: Int, front: String?, inCall: Boolean) = List(n) { step(inCall) { front } }

  @Test
  fun whenACallEnds_itGoesHomeAtOnce() {
    for (left in listOf(whatsapp, metaHome)) {
      val after = AfterCall()
      assertTrue(after.looks(60, whatsapp, true).all { it == AfterStep.Watch })
      assertEquals(AfterStep.GoHome, after.looks(2, left, false).last())
    }
  }

  @Test
  fun duringACall_whatIsInFrontIsNotAskedFor() {
    val after = AfterCall()
    after.looks(1, whatsapp, false)
    repeat(20) { after.step(true) { error("not needed") } }
  }

  @Test
  fun theCoverLifts_onceHomeHasSettled() {
    val after = AfterCall()
    after.looks(3, whatsapp, true)
    after.looks(2, metaHome, false)
    val steps = after.looks(12, ours, false)
    assertEquals(AfterStep.Watch, steps.first())
    assertEquals(1, steps.count { it == AfterStep.Settled })
  }

  @Test
  fun metaPuttingItsOwnHomeUpAfterwards_isSentHomeToo() {
    val after = AfterCall()
    after.looks(3, whatsapp, true)
    after.looks(2, whatsapp, false)
    after.looks(2, ours, false)
    assertEquals(AfterStep.GoHome, after.step(false) { metaHome })
    assertTrue(AfterStep.Settled in after.looks(12, ours, false))
    assertEquals(AfterStep.Stop, after.looks(120, ours, false).last())
  }

  @Test
  fun itAsksAgain_ifHomeDoesNotCome() {
    val after = AfterCall()
    after.looks(3, whatsapp, true)
    assertTrue(after.looks(14, metaHome, false).count { it == AfterStep.GoHome } in 2..4)
  }

  @Test
  fun lookingAtAnotherAppWhenItEnds_isLeftAlone() {
    val after = AfterCall()
    after.looks(3, whatsapp, true)
    after.looks(3, "com.spotify.music", true)
    val steps = after.looks(120, "com.spotify.music", false)
    assertFalse(AfterStep.GoHome in steps)
    assertEquals(AfterStep.Stop, steps.last())
  }

  @Test
  fun aBriefDropInTheSound_isNotTheEnd() {
    val after = AfterCall()
    after.looks(3, whatsapp, true)
    assertEquals(AfterStep.Watch, after.step(false) { whatsapp })
    after.looks(3, whatsapp, true)
    assertEquals(AfterStep.Watch, after.step(false) { whatsapp })
  }

  @Test
  fun aCallThatWasNotOverAfterAll_isUncovered() {
    val after = AfterCall()
    after.looks(3, whatsapp, true)
    after.looks(2, whatsapp, false)
    assertEquals(AfterStep.Settled, after.step(true) { whatsapp })
    assertEquals(AfterStep.Watch, after.step(true) { whatsapp })
  }

  @Test
  fun aCallingAppOpenedWithoutACall_isNotWatchedOnceLeft() {
    val after = AfterCall()
    assertTrue(after.looks(20, whatsapp, false).all { it == AfterStep.Watch })
    assertEquals(AfterStep.Stop, after.step(false) { metaHome })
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
