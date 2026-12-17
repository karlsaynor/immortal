/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MeetingTest {
  private fun url(text: String) = meetingLink(text)?.url

  @Test
  fun meet_isFoundInAnything_andLeftPlain() {
    val plain = "https://meet.google.com/abc-defg-hij"
    assertEquals(plain, url(plain))
    assertEquals(plain, url("meet.google.com/abc-defg-hij"))
    assertEquals(plain, url("Join us:\n$plain?authuser=0&hs=122.\nSee you there"))
    assertEquals(plain, url("https://www.google.com/url?q=https%3A%2F%2Fmeet.google.com%2Fabc-defg-hij&sa=D"))
    assertEquals("Meet", meetingLink(plain)!!.service)
  }

  private val long =
      "https://teams.microsoft.com/l/meetup-join/19%3ameeting_QUJD%40thread.v2/0?context=%7b%22Tid%22%3a%22t%22%2c%22Oid%22%3a%22o%22%7d"
  private val opened =
      "https://teams.microsoft.com/v2/?meetingjoin=true#/l/meetup-join/19%3ameeting_QUJD%40thread.v2/0?context=%7b%22Tid%22%3a%22t%22%2c%22Oid%22%3a%22o%22%7d&anon=true"

  @Test
  fun teams_goesStraightToTheWebMeeting() {
    assertEquals(opened, url(long))
    assertEquals(opened, url("Microsoft Teams meeting\nJoin: <$long>\nMeeting ID: 123"))
    assertEquals("Teams", meetingLink(long)!!.service)
    assertEquals(
        "https://teams.microsoft.com/v2/?meetingjoin=true#/meet/3456789?p=AbCd&anon=true",
        url("https://teams.microsoft.com/meet/3456789?p=AbCd"))
    assertEquals(
        "https://teams.live.com/v2/?meetingjoin=true#/meet/9345?p=xY&anon=true",
        url("Join https://teams.live.com/meet/9345?p=xY"))
  }

  @Test
  fun outlooksWrappedLinks_areUnwrapped() {
    val wrapped =
        "https://eur01.safelinks.protection.outlook.com/ap/t-1/?url=" +
            java.net.URLEncoder.encode(long, "UTF-8") + "&data=05%7C02&reserved=0"
    assertEquals(opened, url("Click here $wrapped to join"))
  }

  @Test
  fun anythingElse_isTurnedAway() {
    for (no in
        listOf(
            "", "hello", "https://example.com/", "http://meet.google.com.evil.com/abc-defg-hij",
            "https://evil.com/?x=https://example.com", "https://teams.microsoft.com/", "https://meet.google.com/",
            "https://teams.microsoft.com.evil.com/l/meetup-join/1/0", "javascript:alert(1)",
            "https://user@evil.com/meet.google.com", "https://meet.google.com/settings")) {
      assertNull(no, meetingLink(no))
    }
  }

  @Test
  fun onlyTheMeetingItself_getsTheCameraAndMicrophone() {
    assertTrue(isMeetingSite("https://teams.microsoft.com/"))
    assertTrue(isMeetingSite("https://meet.google.com"))
    assertTrue(isMeetingSite("https://teams.live.com/"))
    for (no in listOf("http://meet.google.com", "https://google.com", "https://meet.google.com.evil.com", "", "null")) {
      assertFalse(no, isMeetingSite(no))
    }
  }

  @Test
  fun appLinks_areNotFollowed_butWebPagesAre() {
    assertTrue(staysInMeeting("https://teams.microsoft.com/light-meetings/launch"))
    assertTrue(staysInMeeting("https://login.microsoftonline.com/common"))
    assertTrue(staysInMeeting("about:blank"))
    for (no in listOf("msteams:/l/x", "intent://x#Intent;end", "market://details?id=x", "http://a.com", "file:///sdcard/x")) {
      assertFalse(no, staysInMeeting(no))
    }
  }

  @Test
  fun theBrowserNameGiven_isThatOfADesktop() {
    assertEquals(
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36",
        browserName(
            "Mozilla/5.0 (Linux; Android 10; Portal Build/QKQ1; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/138.0.7204.180 Mobile Safari/537.36"))
  }

  @Test
  fun aComputersKey_isTakenInFromUsb_andOnlyThatOneWorks() {
    val app = org.robolectric.RuntimeEnvironment.getApplication()
    val sent = java.io.File(app.getExternalFilesDir(null), "hub-meeting-key")
    val key = "a1".repeat(32)
    assertFalse(MeetingKey.accepts(app, key))
    sent.writeText("$key\n")
    assertTrue(MeetingKey.accepts(app, key))
    assertFalse(sent.exists())
    assertTrue(MeetingKey.accepts(app, key))
    for (no in listOf(null, "", "b2".repeat(32), key.dropLast(1))) assertFalse(MeetingKey.accepts(app, no))
    sent.writeText("short")
    assertFalse(MeetingKey.accepts(app, "short"))
    assertTrue(MeetingKey.accepts(app, key))
  }

  @Test
  fun theRoute_needsTheKey_andAMeetingLink() {
    val app = org.robolectric.RuntimeEnvironment.getApplication()
    val key = "c3".repeat(32)
    java.io.File(app.getExternalFilesDir(null), "hub-meeting-key").writeText(key)
    val routes = com.immortal.launcher.RemoteRoutes(app)
    fun ask(text: String, key: String?, path: String = "/remote/meeting"): Int {
      val body = org.json.JSONObject().put("text", text).put("later", true).toString().toByteArray()
      return routes
          .handle(
              com.immortal.launcher.FleetHttpServer.Request(
                  "POST", path, "",
                  key?.let { mapOf("authorization" to "Bearer $it") } ?: emptyMap(),
                  body.inputStream(), body.size))
          .status
    }
    assertEquals(401, ask("https://meet.google.com/abc-defg-hij", null))
    assertEquals(401, ask("https://meet.google.com/abc-defg-hij", "wrong"))
    assertEquals(400, ask("https://example.com", key))
    assertEquals(200, ask("https://meet.google.com/abc-defg-hij", key))
    assertEquals("Meet", Meetings.last(app)?.service)
    assertEquals(401, ask("x", key, "/remote/launch")) // and nothing else
  }

  @Test
  fun theLastMeeting_isKeptForTheDay() {
    val app = org.robolectric.RuntimeEnvironment.getApplication()
    Meetings.keep(app, meetingLink(long)!!, now = 1_000)
    assertEquals("Teams", Meetings.last(app, now = 2_000)?.service)
    assertEquals(opened, Meetings.last(app, now = 2_000)?.url)
    assertNull(Meetings.last(app, now = 1_000 + 13 * 3_600_000L))
  }
}
