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
package dev.keliver.compose.core.composeui.themedraw.guest

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.LocalContentColor
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.TopAppBar
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.unit.dp

/**
 * `LocalContentColor.current` in a recorded draw is the colour where the widget is (review of #576, blocking 1): a Button's `onPrimary`,
 * a Surface's `onSurface`, a Card's, a top bar's, and at the root the host's. The colour is read where the canvas is composed, as Compose
 * does, and drawn plain, copied with alpha, in a gradient and as a tint. The guest copy differs from the native one in its imports only
 * (`ContentColorDrawTest`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ContentColorPanel() {
  Column {
    Dot()
    Button(onClick = {}) { Dot() }
    Surface(color = MaterialTheme.colorScheme.primary) { Dot() }
    Card { Dot() }
    TopAppBar(title = { Dot() })
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) { Gradient() }
  }
}

@Composable
private fun Dot() {
  val content = LocalContentColor.current
  Canvas(Modifier.size(24.dp)) {
    drawCircle(content, radius = 8f, center = Offset(12f, 12f))
    drawCircle(content.copy(alpha = 0.4f), radius = 5f, center = Offset(36f, 12f))
  }
}

@Composable
private fun Gradient() {
  val content = LocalContentColor.current
  Canvas(Modifier.size(48.dp, 24.dp)) {
    drawRect(Brush.horizontalGradient(listOf(content, content.copy(alpha = 0.2f))), size = size.copy(width = 60f))
    drawRect(content, topLeft = Offset(70f, 0f), size = size.copy(width = 20f), colorFilter = ColorFilter.tint(content, BlendMode.SrcIn))
  }
}
