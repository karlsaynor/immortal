/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.immortal.launcher.HubSettingsColours
import com.immortal.launcher.LocalSettingsColours
import com.immortal.launcher.Skins
import com.immortal.launcher.hub.HubDark
import com.immortal.launcher.hub.HubSkin

private val LightColorScheme =
    lightColorScheme(
        primary = MetaBlue,
        onPrimary = OnMetaBlue,
        primaryContainer = MetaBlueLight,
        onPrimaryContainer = OnMetaBlueLight,
        secondary = NeutralGrey,
        onSecondary = OnMetaBlue,
        background = BackgroundLight,
        surface = SurfaceLight,
        onBackground = ContentOnLight,
        onSurface = ContentOnLight,
    )

private val DarkColorScheme =
    darkColorScheme(
        primary = MetaBlue,
        onPrimary = OnMetaBlue,
        primaryContainer = MetaBlueDarkCont,
        onPrimaryContainer = OnMetaBlueDarkC,
        secondary = NeutralGreyDark,
        onSecondary = OnMetaBlue,
        background = BackgroundDark,
        surface = SurfaceDark,
        onBackground = ContentOnDark,
        onSurface = ContentOnDark,
    )

private val HubColorScheme =
    darkColorScheme(
        primary = HubDark.accent,
        onPrimary = HubDark.onAccent,
        primaryContainer = HubDark.control,
        onPrimaryContainer = HubDark.ink,
        secondary = HubDark.inkMuted,
        onSecondary = HubDark.surface,
        background = HubDark.surface,
        surface = HubDark.surfaceRaised,
        surfaceVariant = HubDark.control,
        surfaceContainerLowest = HubDark.surface,
        surfaceContainerLow = HubDark.surfaceRaised,
        surfaceContainer = HubDark.surfaceRaised,
        surfaceContainerHigh = HubDark.control,
        surfaceContainerHighest = HubDark.surfaceRaised,
        outlineVariant = HubDark.line,
        onBackground = HubDark.ink,
        onSurface = HubDark.ink,
        onSurfaceVariant = HubDark.inkMuted,
        outline = HubDark.outline,
    )

@Composable
fun SampleAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Disabled: dynamic color overrides all custom colors and appears over-saturated in MR headsets
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
  val colorScheme =
      when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
          val context = LocalContext.current
          if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
      }

  // The hub's own look reaches the screens it opens; Classic keeps Immortal's.
  val context = LocalContext.current
  val hub = remember { Skins.current(context) === HubSkin }
  if (hub && darkTheme) {
    CompositionLocalProvider(LocalSettingsColours provides HubSettingsColours) {
      MaterialTheme(colorScheme = HubColorScheme, typography = HubTypography, content = content)
    }
    return
  }
  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
