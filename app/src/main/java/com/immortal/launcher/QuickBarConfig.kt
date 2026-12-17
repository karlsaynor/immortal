/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher

import android.content.Context

/**
 * Config for the quick-button cluster ([QuickBar]) — a centered overlay button row at the top of
 * the screen (v1: an app-switcher button). Off by default. Mirrors the other prefs objects.
 */
object QuickBarConfig {
  private const val PREFS = "quick_bar"

  private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  fun isEnabled(c: Context): Boolean = prefs(c).getBoolean("enabled", false)

  fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("enabled", on).apply()

  /** True = always visible; false (default) = only while the system top bar is revealed. */
  fun alwaysShow(c: Context): Boolean = prefs(c).getBoolean("always_show", false)

  fun setAlwaysShow(c: Context, on: Boolean) =
      prefs(c).edit().putBoolean("always_show", on).apply()

  /** The Android Recents square beside the system Back/Home pair (issue #182 gate). */
  fun showSystemRecents(c: Context): Boolean = prefs(c).getBoolean("show_system_recents", true)

  fun setShowSystemRecents(c: Context, on: Boolean) =
      prefs(c).edit().putBoolean("show_system_recents", on).apply()

  /** The floating Back/Home control ([NavControl]). */
  fun floatingNav(c: Context): Boolean = prefs(c).getBoolean("floating_nav", true)

  fun setFloatingNav(c: Context, on: Boolean) =
      prefs(c).edit().putBoolean("floating_nav", on).apply()

  /**
   * Where [NavControl] rests over [app], falling back to the last place it was put anywhere.
   * Remembered drag state rather than a setting, so it has no spec in the registry.
   */
  fun navSpot(c: Context, app: String): NavSpot =
      prefs(c).run { NavSpot.decode(getString("nav_spot:$app", null) ?: getString("nav_spot", null)) }

  fun setNavSpot(c: Context, app: String, spot: NavSpot) =
      prefs(c)
          .edit()
          .putString("nav_spot:$app", spot.encode())
          .putString("nav_spot", spot.encode())
          .apply()

  /** Immutable snapshot, so the settings domain renders through the generic on-device list. */
  data class Settings(
      val enabled: Boolean = false,
      val alwaysShow: Boolean = false,
      val showSystemRecents: Boolean = true,
      val floatingNav: Boolean = true, // this fork runs on a Mini, which has no other way back
  )

  fun load(c: Context): Settings =
      Settings(
          enabled = isEnabled(c),
          alwaysShow = alwaysShow(c),
          showSystemRecents = showSystemRecents(c),
          floatingNav = floatingNav(c),
      )
}
