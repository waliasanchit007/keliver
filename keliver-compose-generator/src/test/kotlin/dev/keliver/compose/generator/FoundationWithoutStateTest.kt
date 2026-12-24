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
package dev.keliver.compose.generator

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** MS4-12: the foundation names that need no host state are generated, not stubs. */
class FoundationWithoutStateTest {
  private val guestRoot = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose")

  private fun generatedGuestModifiers(): String = listOf("foundation/Generated.kt", "foundation/layout/Generated.kt", "foundation/selection/Generated.kt")
    .joinToString("\n") { File(guestRoot, it).readText() }

  @Test fun theWidenedNamesAreGeneratedModifiersAndWidgets() {
    val text = generatedGuestModifiers() + File(guestRoot, "foundation/text/Generated.kt").readText()
    val generated = Regex("""@androidx\.compose\.runtime\.(?:Stable|Composable)\s+public fun (?:dev\.keliver\.compose\.ui\.Modifier\.)?(\w+)\(""")
      .findAll(text).map { it.groupValues[1] }.toSet()
    for (name in listOf(
      "wrapContentSize", "wrapContentWidth", "wrapContentHeight", "requiredSize", "requiredWidth", "requiredHeight",
      "requiredSizeIn", "requiredWidthIn", "requiredHeightIn", "sizeIn", "widthIn", "heightIn", "defaultMinSize",
      "aspectRatio", "selectable", "selectableGroup", "toggleable", "triStateToggleable", "focusable", "FlowRow", "FlowColumn", "BasicText",
    )) {
      assertTrue(name in generated, "$name is generated, not an error stub")
    }
  }

  @Test fun intrinsicSizeIsAValueNotAStub() {
    val layout = File(guestRoot, "foundation/layout/Generated.kt").readText()
    assertTrue("class IntrinsicSize" !in layout, "IntrinsicSize is the values module's mirror, not a placeholder")
    assertTrue("intrinsicSize: dev.keliver.compose.foundation.layout.IntrinsicSize" in layout, "width(IntrinsicSize) sends the mirror")
  }

  /** Compose's toggleable calls `onValueChange(!value)`, so the guest sends a bare handle and says so. */
  @Test fun toggleableSendsABareHandleAndTheGuestNegatesItsValue() {
    val selection = File(guestRoot, "foundation/selection/Generated.kt").readText()
    // `toggleable` has two overloads since design §46 (the one with `indication` too).
    assertEquals(2, Regex("""ModifierEventElement\(\{ onValueChange\(!value\) \}, identity = onValueChange\)""").findAll(selection).count())
  }

  /** The adapter lambdas are new on each call, so the user's callback is the element's identity (equality, #389). */
  @Test fun wordsEventsCarryTheUsersCallbackAsTheirIdentity() {
    val layout = File(guestRoot, "ui/layout/Generated.kt").readText()
    assertEquals(1, Regex("""identity = onSizeChanged\)""").findAll(layout).count())
    assertEquals(4, Regex("""ModifierWordsEventElement\(.*, identity = \w+\)""").findAll(layout).count())
  }

  @Test fun theIndicationOverloadsGetTheHostStateMessage() {
    val selection = File(guestRoot, "foundation/selection/Generated.kt").readText()
    for (name in listOf("selectable", "toggleable", "triStateToggleable")) {
      val stubs = Regex("""Modifier\.$name\((?:[^)]*)indication: [^)]*\)""").findAll(selection).toList()
      assertTrue(stubs.isNotEmpty(), "$name has an indication overload")
    }
    assertTrue("`selectable` (modifier in `androidx.compose.foundation.selection`) is not in the generated API" !in selection, "no generic message left for selectable")
  }

  /**
   * MS4-47 (§41, K13): the scrollable family and the draggable pair are hand-written in the guest (Scrollable.kt, Draggable.kt),
   * with Compose's own signatures, so the generator leaves their names out; scrollable's error names the alternatives.
   */
  @Test fun scrollableAndDraggableAreHandWrittenInTheGuest() {
    val gestures = File(guestRoot, "foundation/gestures/Generated.kt").readText()
    for (name in listOf("scrollable", "draggable", "rememberDraggableState", "rememberScrollableState")) {
      assertTrue(Regex("""fun (?:dev\.keliver\.compose\.ui\.Modifier\.)?$name\(""").find(gestures) == null, "$name is not a generated stub")
    }
    val hand = File(guestRoot, "foundation/gestures/Scrollable.kt").readText()
    assertTrue("Modifier.draggable" in hand && "verticalScroll" in hand && "K13" in hand, "scrollable's error names the alternatives")
  }

  @Test fun anEventArgumentIsRefusedOutsideToggleable() {
    val decl = DeclInfo(
      spec = "x.y.other(value,onChange)",
      pkg = "x.y",
      name = "other",
      owner = null,
      receiver = null,
      params = emptyList(),
      returns = TypeRef("androidx.compose.ui.Modifier"),
      isInline = false,
    )
    val bool = TypeRef("kotlin.Boolean")
    val message = negatedEventRefusal(decl, bool, hasBooleanValue = true)
    assertTrue(message != null && "androidx.compose.foundation.selection.toggleable" in message, "refusal names toggleable: $message")
    val toggleable = decl.copy(pkg = "androidx.compose.foundation.selection", name = "toggleable")
    assertEquals(null, negatedEventRefusal(toggleable, bool, hasBooleanValue = true))
    assertTrue(negatedEventRefusal(toggleable, TypeRef("kotlin.Int"), hasBooleanValue = true) != null, "toggleable's argument must be Boolean")
  }
}
