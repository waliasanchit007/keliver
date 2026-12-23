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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.drawBehind
import dev.keliver.compose.ui.draw.drawWithContent
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.semantics.contentDescription
import dev.keliver.compose.ui.semantics.onClick
import dev.keliver.compose.ui.semantics.semantics
import dev.keliver.compose.ui.semantics.testTag
import dev.keliver.compose.ui.text.drawText
import dev.keliver.compose.ui.unit.dp

/** The words the sample's guest draws and describes: `Shell` must not keep any of them (`drawnTextSecrets`). */
internal val drawnTextSecrets = listOf("SECRETDRAWN", "SECRETDESC", "SECRETTAG", "SECRETACTION")

/**
 * MS4-36 (8): the three recorded draw scopes and `Modifier.semantics {}` in a `Shell` frame
 * (`ProductCorpusFrameGateTest.theDrawScopesAndSemanticsReplayAndShellKeepsNoGuestText`). One box draws a rectangle and a text
 * behind its content, one is a `graphicsLayer` (translation and alpha), one a `drawWithContent` that draws over its content, and
 * one carries a content description, a test tag and a click action. Not in `samples/guest`: that directory holds exactly the files
 * the portal's ingest test checks.
 */
@OptIn(dev.keliver.compose.KeliverExperimentalApi::class) // `drawText` without a TextMeasurer is Keliver's own (design §45.6)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DrawnAndDescribedBoxes(withText: Boolean = true) {
  Column {
    Box(
      Modifier.size(160.dp, 60.dp).background(Color.Yellow)
        .drawBehind {
          drawRect(Color.Red, topLeft = Offset(10f, 10f), size = Size(40f, 20f))
          if (withText) drawText("SECRETDRAWN", topLeft = Offset(60f, 10f))
        }
        .semantics {
          if (withText) {
            contentDescription = "SECRETDESC"
            testTag = "SECRETTAG"
          }
        },
    ) {}
    Box(Modifier.size(100.dp, 40.dp).background(Color.Blue).graphicsLayer { alpha = 0.5f }) {}
    Box(
      Modifier.size(100.dp, 40.dp).background(Color.Magenta)
        .drawWithContent {
          drawContent()
          drawRect(Color.Green, size = Size(20f, 20f))
        },
    ) {}
    Box(
      Modifier.size(100.dp, 40.dp).background(Color.Cyan)
        .semantics { if (withText) onClick("SECRETACTION") { true } },
    ) {}
  }
}
