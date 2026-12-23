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
package dev.keliver.compose.foundation.interaction

import dev.keliver.compose.KeliverErrorStub

/**
 * The guest's `androidx.compose.foundation.interaction.MutableInteractionSource` (docs/COMPOSE_GENERATOR_DESIGN.md §46).
 *
 * **What a guest can do with one: make it (`remember { MutableInteractionSource() }`) and hand it to a click**
 * (`Modifier.clickable(interactionSource = …, indication = null) { }`, `selectable`, `toggleable`, `triStateToggleable`,
 * `combinedClickable`). The guest's object is inert: the press state lives on the host, which owns the real source of every
 * click (the same press, the same ripple), so passing it on changes nothing the host draws. **What a guest cannot do is read
 * it**: `interactions`, `emit`, `tryEmit` and the `collectIs…AsState` helpers would need the host's press events a message
 * away on every frame, so they are not members, and the helpers are `@Deprecated(level = ERROR)` with the reason. A source
 * handed to a widget's `interactionSource` parameter is a different, still refused, case (the widget's overload names it).
 */
public sealed interface MutableInteractionSource

private class InertInteractionSource : MutableInteractionSource

/** Compose's `MutableInteractionSource()`: a new, inert source (see [MutableInteractionSource]). */
public fun MutableInteractionSource(): MutableInteractionSource = InertInteractionSource()

private const val READ_MESSAGE: String =
  "Keliver: an interaction source cannot be read in the guest: the press state lives on the host, a message away. A source can be made " +
    "and handed to `Modifier.clickable`/`selectable`/`toggleable`; to react to a click, change a state in `onClick`."

@KeliverErrorStub
@Deprecated(READ_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.collectIsPressedAsState(): Nothing = error(READ_MESSAGE)

@KeliverErrorStub
@Deprecated(READ_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.collectIsFocusedAsState(): Nothing = error(READ_MESSAGE)

@KeliverErrorStub
@Deprecated(READ_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.collectIsHoveredAsState(): Nothing = error(READ_MESSAGE)

@KeliverErrorStub
@Deprecated(READ_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.collectIsDraggedAsState(): Nothing = error(READ_MESSAGE)
