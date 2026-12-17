/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import com.immortal.launcher.hub.HubSkin

/**
 * A look for what people see all day: Home, and the layer over the photo frame. Settings, photo
 * sources, the remote and the fleet tools are the same whichever is chosen, and so is everything
 * stored, so changing skin loses nothing.
 */
abstract class Skin(val id: String, val label: String) {
  /** Puts its own controls over the photo frame. Otherwise a tap leaves it. */
  open val photoControls: Boolean = false

  /** Comes back to Immortal when a call ends, rather than staying on the stock launcher. */
  open val returnsAfterCalls: Boolean = false

  /** Home for one [HomeActivity]. [openStockHome] goes to the Portal's own launcher, for calls. */
  abstract fun home(activity: ComponentActivity, openStockHome: () -> Unit): SkinHome
}

interface SkinHome {
  /** [classic] is Immortal's own launcher, for a skin that keeps it. */
  @Composable fun Content(classic: @Composable () -> Unit)

  /** Home was pressed, possibly while already there. */
  fun onHomePressed() {}
}

/** Immortal as it has always been. */
object ClassicSkin : Skin("classic", "Classic") {
  override fun home(activity: ComponentActivity, openStockHome: () -> Unit) =
      object : SkinHome {
        @Composable override fun Content(classic: @Composable () -> Unit) = classic()
      }
}

object Skins {
  /** To add one, write a [Skin] and list it here. */
  val all: List<Skin> = listOf(HubSkin, ClassicSkin)

  /** This fork opens on the hub. */
  val default: Skin = HubSkin

  fun byId(id: String): Skin = all.firstOrNull { it.id == id } ?: default

  fun current(context: Context): Skin = byId(ImmortalSettings.skin(context))
}
