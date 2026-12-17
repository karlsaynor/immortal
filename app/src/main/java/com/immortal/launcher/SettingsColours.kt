/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.immortal.launcher.hub.HubDark

/** The colours of the settings screens: Immortal's own by default, or those of the chosen look. */
internal class SettingsColours(
    val page: Color,
    val card: Color,
    val control: Color,
    val line: Color,
    val ink: Color,
    val muted: Color,
    val faint: Color,
    /** Filled buttons and the chosen part of a switch. */
    val accent: Color,
    /** Words that do something when pressed. */
    val link: Color,
) {
  /** For the few screens that have a background or button of their own in [classic]. */
  fun pageOr(classic: Color) = if (this === HubSettingsColours) page else classic

  fun accentOr(classic: Color) = if (this === HubSettingsColours) accent else classic
}

internal val LocalSettingsColours = staticCompositionLocalOf {
  SettingsColours(
      page = Color(0xFF101012),
      card = Color(0xFF1C1C1E),
      control = Color(0xFF2A2A2C),
      line = Color(0x14FFFFFF),
      ink = Color.White,
      muted = Color(0xFF9A9A9A),
      faint = Color(0xFF7C7C7C),
      accent = Color(0xFF2E6BE6),
      link = Color(0xFF8AB4F8))
}

internal val HubSettingsColours =
    SettingsColours(
        page = HubDark.surface,
        card = HubDark.surfaceRaised,
        control = HubDark.control,
        line = HubDark.line,
        ink = HubDark.ink,
        muted = HubDark.inkMuted,
        faint = HubDark.inkMuted,
        accent = HubDark.accent,
        link = HubDark.accentText)

internal val settingsColours: SettingsColours
  @Composable get() = LocalSettingsColours.current
