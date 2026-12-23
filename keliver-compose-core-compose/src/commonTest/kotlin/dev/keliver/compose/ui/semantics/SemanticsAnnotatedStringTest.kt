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
package dev.keliver.compose.ui.semantics

import dev.keliver.compose.core.compose.ExtraSemanticsImpl
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.withStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * Design §45.5: ONE guest `AnnotatedString`. A screen written with Compose's imports sets a semantics text with the class it gets from
 * `AnnotatedString(…)` and `buildAnnotatedString { … }`; the setters, and the actions that hand one back, take that class. A plain text
 * crosses as the call the host replays (lock tag 495); annotated text is refused, loudly, where no call carries it.
 */
class SemanticsAnnotatedStringTest {
  private fun block(modifier: Modifier): String {
    var block = ""
    modifier.forEach { if (it is ExtraSemanticsImpl) block = it.block }
    return block
  }

  @Test fun aSemanticsTextTakesTheClassAScreenGetsAndCrossesAsTheHostsOwnCall() {
    val written = block(Modifier.semantics { text = AnnotatedString("hello") })
    // 941 is the text property's command; its value is call 495 `AnnotatedString(text)`, as the call-record class sent.
    val commands = Json.parseToJsonElement(written).toString()
    assertTrue("941" in commands && "495" in commands && "hello" in commands, commands)
    val built = block(Modifier.semantics { text = buildAnnotatedString { append("built") } })
    assertTrue("495" in built && "built" in built, built)
    // Every property that takes it takes the same class.
    block(
      Modifier.semantics {
        editableText = AnnotatedString("a")
        inputText = AnnotatedString("b")
        textSubstitution = AnnotatedString("c")
      },
    )
  }

  @Test fun theOtherTypesASemanticsBlockSetsAreTheNamesAScreenImports() {
    // Each of these was an error stub in `dev.keliver.compose.ui.semantics` beside a call record nobody could name (§45.5).
    val written = block(
      Modifier.semantics {
        liveRegion = LiveRegionMode.Polite
        collectionInfo = CollectionInfo(rowCount = 3, columnCount = 2)
        collectionItemInfo = CollectionItemInfo(rowIndex = 1, rowSpan = 1, columnIndex = 0, columnSpan = 1)
        inputTextSuggestionState = InputTextSuggestionState(isCommittedByInputMethodEditor = true)
      },
    )
    assertTrue("rowCount" in written && "columnSpan" in written, written)
  }

  @Test fun theActionsThatHandBackATextHandItTheScreensClass() {
    val seen = mutableListOf<AnnotatedString>()
    Modifier.semantics {
      setText {
        seen += it
        true
      }
      insertTextAtCursor {
        seen += it
        true
      }
      onAutofillText {
        seen += it
        true
      }
      setTextSubstitution {
        seen += it
        true
      }
    }
    assertEquals(emptyList(), seen)
  }

  @Test fun annotatedTextIsRefusedLoudlyWhereNoCallCarriesIt() {
    val styled = buildAnnotatedString { withStyle(SpanStyle()) { append("styled") } }
    val e = assertFailsWith<IllegalArgumentException> { Modifier.semantics { text = styled } }
    assertTrue("annotations" in e.message.orEmpty(), e.message)
  }
}
