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
@file:OptIn(KeliverGeneratedApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.calls.runtime.CallRecord
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.input.PasswordVisualTransformation
import dev.keliver.compose.ui.text.input.TextFieldValue
import dev.keliver.compose.ui.text.input.TransformedTextQuestions
import dev.keliver.compose.ui.text.input.VisualTransformation
import dev.keliver.compose.wire.CallRecordWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.TransformedTextWire
import dev.keliver.compose.wire.currentPlace
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * A text field's `visualTransformation` that the host's own Compose runs on every keystroke (docs/COMPOSE_GENERATOR_DESIGN.md §59): the call of a
 * [PasswordVisualTransformation]. Null for `None`, and for an app's own, whose results cross instead ([rememberTransformedText]). The
 * generated stubs call this.
 */
public fun visualTransformationWire(value: VisualTransformation): CallRecordWire? {
  if (value !is PasswordVisualTransformation) return null
  return CallRecordWire(
    CallRecord(
      PASSWORD_CALL,
      buildJsonObject { if (value.mask != DEFAULT_MASK) put("mask", JsonPrimitive(value.mask.toString())) },
    ).toJson(),
  )
}

/** What [transformation], an app's own, shows for a `String` field's [value] and the texts likely to come next; null for Compose's own. The generated stubs call this. */
@Composable
public fun rememberTransformedText(value: String, transformation: VisualTransformation): TransformedTextWire? {
  if (transformation.runsOnHost()) return null
  return rememberTransformed(AnnotatedString(value), UNKNOWN, UNKNOWN, transformation)
}

/** [rememberTransformedText] for a `TextFieldValue` field, whose guest knows the caret. */
@Composable
public fun rememberTransformedText(value: TextFieldValue, transformation: VisualTransformation): TransformedTextWire? {
  if (transformation.runsOnHost()) return null
  return rememberTransformed(value.annotatedString, value.selection.start, value.selection.end, transformation)
}

private fun VisualTransformation.runsOnHost() = this === VisualTransformation.None || this is PasswordVisualTransformation

@Composable
private fun rememberTransformed(text: AnnotatedString, start: Int, end: Int, transformation: VisualTransformation): TransformedTextWire {
  val questions = remember { TransformedTextQuestions() }
  // The likely next texts are asked once the field is on the screen: opening one costs one `filter`, as in Compose.
  var opened by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) { opened = true }
  val debugHost = KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current
  return questions.wire(text, start, end, transformation, opened, currentPlace()) { message ->
    check(!debugHost) { message }
    AnimationMismatches.report(WRONG_MAPPING)
  }
}

/** The caret of a `String` field. */
private const val UNKNOWN = -1

private const val WRONG_MAPPING =
  "Keliver: a VisualTransformation's OffsetMapping gave an offset outside the text; it is moved to the text's end (native Compose throws)"

// The values lock's tag (append-only) of `PasswordVisualTransformation(mask)`; pinned by VisualTransformationTest, which replays it through the host's own replay.
private const val PASSWORD_CALL = 641
private const val DEFAULT_MASK = '\u2022'
