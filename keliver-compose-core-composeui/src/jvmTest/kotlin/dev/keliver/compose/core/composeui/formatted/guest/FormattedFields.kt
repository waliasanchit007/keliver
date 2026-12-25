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
package dev.keliver.compose.core.composeui.formatted.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.input.OffsetMapping
import dev.keliver.compose.ui.text.input.TextFieldValue
import dev.keliver.compose.ui.text.input.TransformedText
import dev.keliver.compose.ui.text.input.VisualTransformation
import dev.keliver.compose.ui.text.withStyle

// The fields of VisualTransformationTest, as an app writes them. The two copies, formatted/native and formatted/guest, are one source with the imports of each
// (VisualTransformationTest.theTwoCopiesAreOneSource).

/** A card number in groups of four: `4242 4242 4242 4242`. */
class CardNumber : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText {
    val shown = buildString {
      text.text.forEachIndexed { index, c ->
        append(c)
        if (index % 4 == 3 && index < 15) append(' ')
      }
    }
    return TransformedText(
      AnnotatedString(shown),
      object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int = offset + minOf(offset / 4, 3)
        override fun transformedToOriginal(offset: Int): Int = offset - minOf(offset / 5, 3)
      },
    )
  }
}

/** Digits of a date in `DD/MM/YYYY`, what is not typed yet in grey. */
object DateDigits : VisualTransformation {
  private const val PATTERN = "DD/MM/YYYY"

  override fun filter(text: AnnotatedString): TransformedText {
    val digits = text.text
    val separators = { offset: Int ->
      if (offset < 2) {
        0
      } else if (offset < 4) {
        1
      } else {
        2
      }
    }
    val typed = buildString {
      digits.forEachIndexed { index, c ->
        if (index == 2 || index == 4) append('/')
        append(c)
      }
    }
    val shown = buildAnnotatedString {
      append(typed)
      withStyle(SpanStyle(color = Color.Gray)) { append(PATTERN.drop(typed.length)) }
    }
    return TransformedText(
      shown,
      object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int = (offset + separators(offset)).coerceAtMost(shown.length)
        override fun transformedToOriginal(offset: Int): Int {
          val before = if (offset < 3) {
            0
          } else if (offset < 6) {
            1
          } else {
            2
          }
          return (offset - before).coerceIn(0, digits.length)
        }
      },
    )
  }
}

/** `1234567.5` as `$1,234,567.5`: every digit typed moves the separators. */
private fun amount() = VisualTransformation { text ->
  val whole = text.text.substringBefore('.').length

  // The separators before the original offset.
  fun separators(offset: Int) = (0 until minOf(offset, whole)).count { it > 0 && (whole - it) % 3 == 0 }
  val shown = buildString {
    append('$')
    text.text.forEachIndexed { index, c ->
      if (index in 1 until whole && (whole - index) % 3 == 0) append(',')
      append(c)
    }
  }
  val toTransformed = IntArray(text.length + 1) { it + 1 + separators(it) }
  TransformedText(
    AnnotatedString(shown),
    object : OffsetMapping {
      override fun originalToTransformed(offset: Int): Int = toTransformed[offset]
      override fun transformedToOriginal(offset: Int): Int = toTransformed.indexOfLast { it <= offset }.coerceAtLeast(0)
    },
  )
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun FormattedFields() {
  var card by remember { mutableStateOf("") }
  var sum by remember { mutableStateOf("") }
  var date by remember { mutableStateOf(TextFieldValue("")) }
  val amount = remember { amount() }
  Column {
    BasicTextField(value = card, onValueChange = { card = it.filter(Char::isDigit).take(16) }, visualTransformation = CardNumber())
    TextField(value = sum, onValueChange = { new -> sum = new.filter { it.isDigit() || it == '.' } }, visualTransformation = amount)
    OutlinedTextField(value = date, onValueChange = { if (it.text.length <= 8) date = it }, visualTransformation = DateDigits)
  }
}
