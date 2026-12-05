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
package dev.keliver.compose.ui.text.input

private const val MASK_MESSAGE =
  "Keliver: 'mask': a custom password mask (a Char) does not cross to the host yet (docs/COMPOSE_GENERATOR_DESIGN.md §30). " +
    "Use PasswordVisualTransformation() with its default bullet."

/**
 * MS4-17d (§30): `PasswordVisualTransformation(mask)`. A `Char` does not travel in a call record yet, so a mask
 * says why it is not available instead of "too many arguments".
 */
@Deprecated(MASK_MESSAGE, level = DeprecationLevel.ERROR)
@Suppress("UNUSED_PARAMETER")
public fun PasswordVisualTransformation(mask: Char): PasswordVisualTransformation = throw UnsupportedOperationException(MASK_MESSAGE)
