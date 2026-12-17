/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule

/** Lays a screen out, checks it all fits and can be touched, and saves a picture of it. */
abstract class HubPictures {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  protected fun check(name: String, content: @Composable () -> Unit) {
    compose.setContent { content() }
    compose.waitForIdle()
    val view = compose.activity.window.decorView.findViewById<View>(android.R.id.content)
    val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(picture))
    File("build/hub-screens").apply { mkdirs() }.resolve("$name.png").outputStream().use {
      picture.compress(Bitmap.CompressFormat.PNG, 100, it)
    }
    val nodes = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true)
    nodes.fetchSemanticsNodes().forEach { n ->
      if (SemanticsActions.OnClick in n.config) {
        assertTrue("$name: ${n.config} is too small", n.size.width >= 72 && n.size.height >= 72)
      }
      // What scrolls may be off the screen.
      if (generateSequence(n) { it.parent }.any { SemanticsActions.ScrollBy in it.config }) return@forEach
      val at = n.positionInRoot
      // Through any shrinking, which the node's own size does not include.
      val end =
          n.layoutInfo.coordinates.localToRoot(
              Offset(n.size.width.toFloat(), n.size.height.toFloat()))
      assertTrue("$name: ${n.config} runs off the side", at.x >= 0 && end.x <= view.width + 1)
      // A line of text reports the font's own box, a sixth of which is blank above and below.
      val blank = if (SemanticsProperties.Text in n.config) n.size.height / 6f else 0f
      assertTrue(
          "$name: ${n.config} runs off the end",
          at.y + blank >= 0 && end.y - blank <= view.height)
    }
  }
}
