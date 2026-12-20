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
package dev.keliver.compose.ui.autofill

/**
 * Compose's `FillableData`, as the guest sees it (MS4-45 slice 2, docs/COMPOSE_GENERATOR_DESIGN.md §34): the data a
 * semantics block offers an autofill service (`fillableData = FillableData.createFromText(text)`) and the data the
 * service hands `onFillData { data -> … }`. Text data only: [textValue] is the text, or null for any other kind
 * (booleans, list indexes and dates have no guest mirror yet; KNOWN_BUGS U54).
 */
public class FillableData internal constructor(public val textValue: CharSequence?) {
  override fun equals(other: Any?): Boolean = other is FillableData && other.textValue?.toString() == textValue?.toString()
  override fun hashCode(): Int = textValue?.toString().hashCode()
  override fun toString(): String = "FillableData(textValue=$textValue)"

  public companion object
}

/** `FillableData.createFromText(value)`. */
public fun FillableData.Companion.createFromText(value: CharSequence): FillableData? = FillableData(value)

internal fun fillableDataOf(text: String?): FillableData = FillableData(text)
