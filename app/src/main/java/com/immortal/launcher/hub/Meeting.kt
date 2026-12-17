/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.content.Intent
import com.immortal.launcher.FleetRoutes
import java.io.File
import java.net.URI
import java.net.URLDecoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// Teams and Google Meet have no app for the Portal, but both run in its web engine. A link arrives
// from a computer or phone on the home network (the /remote/meeting route) and opens in
// [MeetingActivity]. Nothing but a meeting link is ever accepted.

/** A meeting to join. [url] goes straight to joining in the browser. */
data class MeetingLink(val service: String, val url: String)

private const val MEET = "meet.google.com"
private val TEAMS = setOf("teams.microsoft.com", "teams.live.com")
private val LINK = Regex("""(?:https://|\b(?=meet\.google\.com/|teams\.(?:microsoft|live)\.com/))[^\s<>"']+""")
private val MEET_CODE = Regex("/([a-z]{3}-[a-z]{4}-[a-z]{3})")
private val TEAMS_PATH = Regex("/(?:l/meetup-join/.+|meet/[0-9]+)")

/** The first meeting link in [text], which can be a whole invitation. */
fun meetingLink(text: String): MeetingLink? =
    LINK.findAll(text).firstNotNullOfOrNull { found ->
      val link = found.value.trimEnd('.', ',', ')', ';', ']')
      meeting(unwrapped(if (link.startsWith("https://")) link else "https://$link"))
    }

private fun parsed(link: String): URI? = runCatching { URI(link) }.getOrNull()?.takeIf { it.scheme == "https" }

private fun meeting(link: String): MeetingLink? {
  val at = parsed(link) ?: return null
  val path = at.rawPath ?: return null
  if (at.rawAuthority == MEET) {
    val code = MEET_CODE.matchEntire(path)?.groupValues?.get(1) ?: return null
    return MeetingLink("Meet", "https://$MEET/$code")
  }
  if (at.rawAuthority !in TEAMS || !TEAMS_PATH.matches(path)) return null
  // The address the link's own page leads to after "Continue on this browser".
  val query = at.rawQuery?.let { "?$it&" } ?: "?"
  return MeetingLink("Teams", "https://${at.rawAuthority}/v2/?meetingjoin=true#$path${query}anon=true")
}

/** Outlook and Google send links by way of themselves. */
private fun unwrapped(link: String): String {
  val at = parsed(link) ?: return link
  val host = at.rawAuthority ?: return link
  val inside =
      when {
        host.endsWith(".safelinks.protection.outlook.com") -> "url="
        host == "www.google.com" && at.rawPath == "/url" -> "q="
        else -> return link
      }
  return at.rawQuery?.split('&')?.firstOrNull { it.startsWith(inside) }
      ?.let { runCatching { URLDecoder.decode(it.removePrefix(inside), "UTF-8") }.getOrNull() } ?: link
}

/** Whether [origin] may use the camera and microphone. */
internal fun isMeetingSite(origin: String): Boolean =
    parsed(origin)?.rawAuthority.let { it == MEET || it in TEAMS }

/** Web pages only: no handing over to an app that is not there. */
internal fun staysInMeeting(url: String) = url.startsWith("https://") || url == "about:blank"

/**
 * The web engine under the name Chrome gives itself on a desktop. To anything on Android, Meet offers
 * only its app.
 */
internal fun browserName(own: String): String {
  val version = Regex("Chrome/([0-9]+)").find(own)?.groupValues?.get(1) ?: return own
  return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version.0.0.0 Safari/537.36"
}

/**
 * The key a computer sends meetings with. It comes over USB and can do nothing else, unlike the fleet
 * token, so a computer that has it cannot control the rest of the Portal.
 */
internal object MeetingKey {
  private const val PREFS = "hub_meeting_key"
  private const val SHORTEST = 32

  fun accepts(context: Context, offered: String?): Boolean {
    moveIn(context)
    val key = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("key", null)
    return offered != null && key != null && FleetRoutes.constantTimeEquals(offered, key)
  }

  /** Into private storage, replacing any key from before. */
  private fun moveIn(context: Context) {
    val sent = File(context.getExternalFilesDir(null) ?: return, "hub-meeting-key")
    if (!sent.exists()) return
    val key = runCatching { sent.readText().trim() }.getOrDefault("")
    if (key.length >= SHORTEST) {
      context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("key", key).apply()
    }
    sent.delete()
  }
}

/** The last meeting sent here, kept for the rest of the day so that it can be joined again. */
internal object Meetings {
  private const val PREFS = "hub_meeting"
  private const val KEEP_MS = 12 * 3_600_000L
  private val latest = MutableStateFlow<MeetingLink?>(null)

  fun last(context: Context, now: Long = System.currentTimeMillis()): MeetingLink? {
    val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val url = saved.getString("url", null) ?: return null
    val age = now - saved.getLong("at", 0)
    return if (age in 0 until KEEP_MS) MeetingLink(saved.getString("service", "").orEmpty(), url) else null
  }

  fun latest(context: Context): StateFlow<MeetingLink?> {
    latest.value = last(context)
    return latest
  }

  fun keep(context: Context, link: MeetingLink, now: Long = System.currentTimeMillis()) {
    context
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString("service", link.service)
        .putString("url", link.url)
        .putLong("at", now)
        .apply()
    latest.value = link
  }

  fun open(context: Context) =
      context.startActivity(
          Intent(context, MeetingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
