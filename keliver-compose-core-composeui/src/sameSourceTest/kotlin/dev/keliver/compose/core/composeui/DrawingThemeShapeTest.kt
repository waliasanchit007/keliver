/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
@file:OptIn(ExperimentalTestApi::class, InternalCallApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.calls.compose.ui.graphics.RecordingGraphicsLayerScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.shape.RoundedCornerShape as GuestRoundedCornerShape
import dev.keliver.compose.material3.MaterialTheme as GuestTheme
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.ui.ShapeSnapshot
import dev.keliver.ui.ThemeSnapshot
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Review of #573, A: `shape = MaterialTheme.shapes.medium` in a recorded layer block becomes the rounded shape with the corner sizes of
 * the host's theme snapshot, and is recorded again when the theme changes (the conversion reads the snapshot's state in the block).
 */
class DrawingThemeShapeTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.textOf(tag: String): String =
    onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].single().text

  @Test fun aThemeShapeIsTheRoundedShapeOfTheSnapshotAndFollowsTheTheme() = runComposeUiTest {
    // The host binds the guest with its snapshot (the first frame reads it); a guest composed before any snapshot refuses a theme shape.
    val flow = MutableStateFlow(UiConfiguration(theme = ThemeSnapshot(shapes = mapOf("shapes.medium" to ShapeSnapshot(12f, 12f, 12f, 12f)))))
    val host = guestOnHost(uiConfigurations = flow) {
      Column {
        val theme = RecordingGraphicsLayerScope(CommandStack(Size(10f, 10f)))
        theme.shape = GuestTheme.shapes.medium
        Text(theme.recorded.toString(), modifier = Modifier.guestTestTag("theme"))
        val twelve = RecordingGraphicsLayerScope(CommandStack(Size(10f, 10f)))
        twelve.shape = GuestRoundedCornerShape(12.guestDp)
        Text(twelve.recorded.toString(), modifier = Modifier.guestTestTag("twelve"))
        val four = RecordingGraphicsLayerScope(CommandStack(Size(10f, 10f)))
        four.shape = GuestRoundedCornerShape(4.guestDp)
        Text(four.recorded.toString(), modifier = Modifier.guestTestTag("four"))
      }
    }.also { hosts += it }
    var medium by mutableStateOf(12.dp)
    setContent {
      MaterialTheme(shapes = Shapes(medium = RoundedCornerShape(medium))) {
        val snapshot = themeSnapshot()
        SideEffect { flow.value = UiConfiguration(theme = snapshot) }
        host.root.Render(null)
      }
    }
    settle(host)
    assertEquals(textOf("twelve"), textOf("theme"), "the theme's medium shape (12 dp) is the rounded shape of 12 dp")
    assertNotEquals(textOf("four"), textOf("theme"))

    medium = 4.dp
    settle(host)
    assertEquals(textOf("four"), textOf("theme"), "the theme changed: the block is recorded again with the new corners")
  }
}
