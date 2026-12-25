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
@file:Suppress("FunctionName", "UNUSED_PARAMETER", "UnusedReceiverParameter")

package dev.keliver.compose.foundation.text.input

import dev.keliver.compose.KeliverErrorStub

/*
 * Design §30 and §58: the two transformations do not cross, so the guest has the types (the text fields' stubs name them) and no way to
 * make one. Every way Compose has of making one is an error that says what to write instead.
 */

private const val INPUT =
  "Keliver: an InputTransformation runs on every keystroke, inside the host's edit, and the guest answers a message later. Leave it out and filter in the guest: `onValueChange = { text = it.filter(Char::isDigit).take(4) }`; for a TextFieldState, read state.text and correct it with state.setTextAndPlaceCursorAtEnd."
private const val OUTPUT =
  "Keliver: an OutputTransformation runs every time the host draws the text, and the guest answers a message later. Leave it out and format the text in the guest: in a String field's onValueChange, or with state.setTextAndPlaceCursorAtEnd."

/** Compose's `InputTransformation`, which a guest cannot make (docs/COMPOSE_GENERATOR_DESIGN.md §30). */
public class InputTransformation private constructor() {
  /** What Compose's `InputTransformation.maxLength(…)` and its like are called on. */
  @KeliverErrorStub
  public companion object
}

/** Compose's `OutputTransformation`, which a guest cannot make (docs/COMPOSE_GENERATOR_DESIGN.md §30). */
public class OutputTransformation private constructor()

@KeliverErrorStub
@Deprecated(INPUT, level = DeprecationLevel.ERROR)
public fun InputTransformation(transformInput: Any?): Nothing = throw UnsupportedOperationException()

@KeliverErrorStub
@Deprecated(INPUT, level = DeprecationLevel.ERROR)
public fun InputTransformation.Companion.maxLength(maxLength: Any?): Nothing = throw UnsupportedOperationException()

@KeliverErrorStub
@Deprecated(INPUT, level = DeprecationLevel.ERROR)
public fun InputTransformation.Companion.allCaps(locale: Any?): Nothing = throw UnsupportedOperationException()

@KeliverErrorStub
@Deprecated(INPUT, level = DeprecationLevel.ERROR)
public fun InputTransformation.Companion.byValue(transformation: Any?): Nothing = throw UnsupportedOperationException()

@KeliverErrorStub
@Deprecated(OUTPUT, level = DeprecationLevel.ERROR)
public fun OutputTransformation(transformOutput: Any?): Nothing = throw UnsupportedOperationException()
