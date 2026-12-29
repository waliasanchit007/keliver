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
package dev.keliver.compose.core

import dev.keliver.schema.DrawingLayers
import dev.keliver.schema.Property
import dev.keliver.schema.Replayable
import dev.keliver.schema.StyleToken
import dev.keliver.schema.Widget

/**
 * Where a slot that places a composable puts it (MS4-09, K8): the guest's `decorationBox` composes
 * this where it calls `innerTextField()`, and the host renders the real composable it was given
 * ([slot] names which). Structure only; screens never name it. Tag 504 (extras: 500 up).
 *
 * NF5 frame rules (MS4-36 slice 2c): replayable. A replayed `BasicTextField(value, decorationBox)` needs it, and the replay draws
 * the real composable its parent gave the host. [slot] is a code (the slot's name, `innerTextField`), not guest text: `@StyleToken`.
 */
@Replayable
// 0: host SlotPlaceholder.kt ComposeUiExtraSlotPlaceholder invokes the slot; innerTextField's clip + stretch count in the parent's (core.json GenBasicTextField*)
@DrawingLayers(0)
@Widget(504)
public data class ExtraSlotPlaceholder(
  @Property(1) @StyleToken val slot: String,
)
