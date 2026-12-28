/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import com.immortal.launcher.Skin
import com.immortal.launcher.SkinHome

object HubSkin : Skin("hub", "Hub") {
  override val photoControls = true
  override val returnsAfterCalls = true

  override fun home(activity: ComponentActivity, openStockHome: () -> Unit) =
      object : SkinHome {
        private val apps = mutableStateOf<AppsView?>(null)
        private val house = mutableStateOf<HouseView?>(null)
        private val forecast = mutableStateOf(false)
        private val month = mutableStateOf(false)
        private val globe = mutableStateOf(false)
        private val fireworks = mutableStateOf(false)
        private val calling = mutableStateOf<HubPerson?>(null)
        private val caller = MetaCalls(activity, openStockHome).takeIf { it.possible }

        @Composable
        override fun Content(classic: @Composable () -> Unit) =
            HubHome(apps, house, forecast, month, calling, openStockHome, caller, globe, fireworks)

        override fun onHomePressed() {
          apps.value = null
          house.value = null
          forecast.value = false
          month.value = false
          globe.value = false
          fireworks.value = false
          calling.value = null
        }
      }
}
