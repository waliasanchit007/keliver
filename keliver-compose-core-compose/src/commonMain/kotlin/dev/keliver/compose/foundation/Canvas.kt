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
package dev.keliver.compose.foundation

import androidx.compose.runtime.Composable
import dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.drawBehindAt

/**
 * MS4-22 (G3): Compose's `Canvas`, which is `Spacer(modifier.drawBehind(onDraw))` in Compose too. The
 * overload with a `contentDescription` (semantics) is not here: the group has no semantics modifier yet.
 */
// Compose's own signature but for a default modifier (a superset): the draw block is last, as there.
@Suppress("ktlint:compose:lambda-param-event-trailing")
@Composable
public fun Canvas(modifier: Modifier = Modifier, onDraw: DrawScope.() -> Unit) {
  Spacer(modifier.drawBehindAt("Canvas { … }", onDraw))
}
