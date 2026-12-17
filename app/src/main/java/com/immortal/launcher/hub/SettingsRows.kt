/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.immortal.launcher.settings.BoolSpec
import com.immortal.launcher.settings.Entry
import com.immortal.launcher.settings.EnumSpec
import com.immortal.launcher.settings.IntSpec
import com.immortal.launcher.settings.NavSpec
import com.immortal.launcher.settings.SettingSpec
import com.immortal.launcher.settings.SettingsDomain
import com.immortal.launcher.settings.StringSpec
import org.json.JSONObject

// Settings in the hub's design. [SpecRows] draws any list of settings the rest of Immortal keeps, so
// that a new one added there turns up here by itself.

/** A question asked over a settings page. [key] tells one from another. */
internal class SettingsSheet(val key: String, val title: String, val content: @Composable () -> Unit)

private class SheetHost {
  var sheet by mutableStateOf<SettingsSheet?>(null)
}

private val LocalSheets = compositionLocalOf { SheetHost() }

/**
 * A page of settings, with the way back at the top. [content] is told whether the screen lies wide.
 * Rows inside can open a sheet of their own; [sheet] is for a page that decides on it instead.
 */
@Composable
internal fun SettingsPage(
    light: Boolean,
    title: String,
    onBack: () -> Unit,
    onHome: () -> Unit,
    sheet: SettingsSheet? = null,
    onCloseSheet: () -> Unit = {},
    button: @Composable () -> Unit = {},
    tabs: (@Composable (Boolean) -> Unit)? = null,
    content: @Composable (Boolean) -> Unit,
) {
  val colours = if (light) HubLight else HubDark
  val host = remember { SheetHost() }
  val open = sheet ?: host.sheet
  val close = {
    host.sheet = null
    onCloseSheet()
  }
  BackHandler(open != null, close)
  BoxWithConstraints(Modifier.fillMaxSize().background(colours.surface)) {
    val wide = constraints.maxWidth > constraints.maxHeight
    val margin = if (wide) 56.dp else 52.dp
    val scale = designScale(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    CompositionLocalProvider(
        LocalDensity provides Density(scale, fontScale = 1f),
        LocalHubColours provides colours,
        LocalSheets provides host) {
          Column(Modifier.fillMaxSize().padding(start = margin, top = 32.dp, end = margin)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically) {
                  Navigation(onBack, onHome)
                  Label(
                      title, 48, 1.15f, spacing = -0.02f, clip = true,
                      modifier = Modifier.weight(1f).semantics { heading() })
                  button()
                }
            tabs?.invoke(wide)
            val scroll = rememberScrollState()
            Column(
                Modifier.bleed(margin)
                    .fillMaxSize()
                    .fadingTop(scroll, 40.dp)
                    .springy(Orientation.Vertical)
                    .verticalScroll(scroll)
                    .padding(start = margin, top = 28.dp, end = margin, bottom = 40.dp)) {
                  content(wide)
                }
          }
          AnimatedContent(
              open,
              Modifier.fillMaxSize(),
              transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) using null },
              label = "sheet",
              contentKey = { it?.key }) { now ->
                if (now == null) Box(Modifier.fillMaxSize())
                else
                    Sheet(side = wide, onClose = close) {
                      Column(
                          Modifier.verticalScroll(rememberScrollState()),
                          verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                  Words(
                                      now.title,
                                      30,
                                      colours.ink,
                                      Modifier.weight(1f).semantics { heading() },
                                      FontWeight.SemiBold)
                                  IconButton("Close", HubIcon.Close, 72.dp, close)
                                }
                            now.content()
                          }
                    }
              }
        }
  }
}

/** Two to a line on a wide screen, one on an upright one. */
@Composable
internal fun Rows(wide: Boolean, rows: List<@Composable () -> Unit>) {
  val columns = if (wide) 2 else 1
  rows.chunked(columns).forEach { line ->
    Row(horizontalArrangement = Arrangement.spacedBy(56.dp)) {
      line.forEach { Box(Modifier.weight(1f)) { it() } }
      repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
    }
  }
}

/** A setting and what it is now, leading to where it is changed. */
@Composable
internal fun ValueRow(title: String, value: String, icon: HubIcon? = null, onPress: () -> Unit) {
  val c = LocalHubColours.current
  Column(
      Modifier.press(RoundedCornerShape(12.dp), onPress = onPress).semantics(mergeDescendants = true) {}) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 104.dp).padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically) {
              icon?.let { HubGlyph(it, 40.dp, 1.5f, c.ink) }
              Column(Modifier.weight(1f)) {
                Words(title, 26, c.ink, weight = FontWeight.Medium)
                if (value.isNotBlank()) Words(value, 24, c.inkMuted, lines = 1)
              }
              HubGlyph(HubIcon.Forward, 32.dp, 1.6f, c.inkMuted)
            }
        Line()
      }
}

/** One answer of several, in a sheet. */
@Composable
internal fun Pick(text: String, chosen: Boolean, onPress: () -> Unit) {
  val c = LocalHubColours.current
  Column(
      Modifier.press(RoundedCornerShape(12.dp), Role.RadioButton, onPress = onPress).semantics(
          mergeDescendants = true) {
            selected = chosen
          }) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 84.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically) {
              Words(
                  text,
                  26,
                  c.ink,
                  Modifier.weight(1f),
                  if (chosen) FontWeight.SemiBold else FontWeight.Normal)
              if (chosen) HubGlyph(HubIcon.Check, 36.dp, 2f, c.accentText)
              else Spacer(Modifier.size(36.dp))
            }
        Line()
      }
}

/** A number or a time between two round buttons. */
@Composable
internal fun Steps(value: String, less: String, more: String, onLess: () -> Unit, onMore: () -> Unit) {
  Row(
      Modifier.fillMaxWidth(),
      Arrangement.SpaceBetween,
      Alignment.CenterVertically) {
        Step(less, HubIcon.Minus, onLess)
        Words(
            value,
            48,
            LocalHubColours.current.ink,
            Modifier.weight(1f),
            FontWeight.Light,
            TextAlign.Center,
            lines = 1)
        Step(more, HubIcon.Plus, onMore)
      }
}

@Composable
private fun Step(label: String, icon: HubIcon, onPress: () -> Unit) {
  val c = LocalHubColours.current
  Box(
      Modifier.size(84.dp)
          .border(2.dp, c.outline, CircleShape)
          .press(CircleShape, onPress = onPress)
          .semantics { contentDescription = label },
      contentAlignment = Alignment.Center) {
        HubGlyph(icon, 38.dp, 1.6f, c.ink)
      }
}

/** Runs [onBack] each time the page is come back to, as another screen may have changed things. */
@Composable
internal fun WhenBack(onBack: () -> Unit) {
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  DisposableEffect(lifecycle) {
    val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) onBack() }
    lifecycle.addObserver(observer)
    onDispose { lifecycle.removeObserver(observer) }
  }
}

/** Every setting in [domain] but those in [leaveOut], in its own groups. */
@Composable
internal fun <S> SpecRows(
    domain: SettingsDomain<S>,
    wide: Boolean,
    leaveOut: Set<String> = emptySet(),
    heading: String? = null,
    onChange: () -> Unit = {},
) {
  val context = LocalContext.current
  // Read again after every change. Some settings are read live, so the count is what is watched.
  var changes by remember { mutableStateOf(0) }
  WhenBack { changes++ }
  val now = remember(changes) { domain.load(context) }
  val set = { key: String, value: Any ->
    domain.apply(context, JSONObject().put(key, value))
    changes++
    onChange()
  }
  domain.specs
      .filter { it.key !in leaveOut && it.visibleWhen(context, now) && it.hasRow() }
      .groupBy { domain.sections[it.key] ?: heading }
      .forEach { (section, specs) ->
        section?.let {
          Label(
              it,
              30,
              1.2f,
              FontWeight.SemiBold,
              modifier = Modifier.padding(top = 28.dp, bottom = 4.dp).semantics { heading() })
        }
        Rows(wide, specs.map { spec -> { SpecRow(domain, spec, now, set) } })
      }
}

/** Those only worth a value on the remote have none, and a typed one has a screen of its own. */
private fun SettingSpec<*>.hasRow() =
    this is BoolSpec || this is EnumSpec || this is IntSpec || this is NavSpec ||
        this is StringSpec && entry is Entry.Nav

@Composable
private fun <S> SpecRow(
    domain: SettingsDomain<S>,
    spec: SettingSpec<S>,
    now: S,
    set: (String, Any) -> Unit,
) {
  val context = LocalContext.current
  val sheets = LocalSheets.current
  fun go(screen: Class<*>) = context.startActivity(Intent(context, screen))
  when (spec) {
    is BoolSpec<S> -> {
      val on = spec.get(now)
      Choice(spec.title, null, on, spec.help) { set(spec.key, !on) }
    }
    is EnumSpec<S> -> {
      val value = spec.get(now)
      ValueRow(spec.title, spec.options.firstOrNull { it.first == value }?.second ?: value) {
        sheets.sheet =
            SettingsSheet(spec.key, spec.title) {
              val c = LocalHubColours.current
              spec.help?.let { Words(it, 24, c.inkMuted) }
              Column {
                spec.options.forEach { (option, label) ->
                  Pick(label, option == value) {
                    sheets.sheet = null
                    set(spec.key, option)
                  }
                }
              }
            }
      }
    }
    is IntSpec<S> ->
        ValueRow(spec.title, spec.format(spec.get(now))) {
          sheets.sheet =
              SettingsSheet(spec.key, spec.title) {
                var n by remember { mutableStateOf(spec.get(domain.load(context))) }
                fun step(by: Int) {
                  val next = n + by
                  n =
                      if (spec.wrap) Math.floorMod(next - spec.min, spec.max - spec.min + 1) + spec.min
                      else next.coerceIn(spec.min, spec.max)
                  set(spec.key, n)
                }
                spec.help?.let { Words(it, 24, LocalHubColours.current.inkMuted) }
                Steps(spec.format(n), "Less", "More", { step(-spec.step) }, { step(spec.step) })
              }
        }
    is NavSpec<S> -> ValueRow(spec.title, spec.value(context, now)) { go(spec.activity) }
    is StringSpec<S> ->
        ValueRow(spec.title, if (spec.get(now).isBlank()) "Not set" else "Set") {
          go((spec.entry as Entry.Nav).activity)
        }
    else -> {}
  }
}
