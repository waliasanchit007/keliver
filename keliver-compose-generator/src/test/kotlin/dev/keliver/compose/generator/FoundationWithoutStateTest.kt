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
    assertEquals(1, Regex("""ModifierEventElement\(\{ onValueChange\(!value\) \}\)""").findAll(selection).count())
  }
}
