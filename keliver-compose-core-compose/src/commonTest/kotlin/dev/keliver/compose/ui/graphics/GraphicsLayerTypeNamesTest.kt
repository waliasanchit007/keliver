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
@file:OptIn(InternalCallApi::class)

package dev.keliver.compose.ui.graphics

import dev.keliver.calls.compose.ui.graphics.RecordingGraphicsLayerScope
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design §45.5: the types a `graphicsLayer { }` block sets are the names a screen imports (`TransformOrigin`, `CompositingStrategy`,
 * `LayerOutsets`), not error stubs beside a call record nobody could name.
 */
class GraphicsLayerTypeNamesTest {
  @Test fun theLayerScopesTypesAreComposesNames() {
    val scope = RecordingGraphicsLayerScope()
    scope.transformOrigin = TransformOrigin(0.5f, 0f)
    scope.compositingStrategy = CompositingStrategy.Offscreen
    scope.outsets = LayerOutsets(1.dp, 2.dp, 3.dp, 4.dp)
    // The setters' commands (860, 866, 867) carry the constructors' calls (451, 396, 407), the ones the host replays.
    val written = scope.stack.root.toString()
    for (tag in listOf(860, 866, 867, 451, 396, 407)) {
      assertTrue("\"c\":$tag" in written || "\"call\":$tag" in written, "tag $tag is not in $written")
    }
  }
}
