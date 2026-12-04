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

/** MS4-17: Material 3 part 2 (inputs) is generated; `TextFieldState` binds through the hand-written remote host. */
class Material3Part2Test {
  private val guest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/Generated.kt").readText()
  private val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()

  private val generated: Set<String> = Regex("""@androidx\.compose\.runtime\.Composable\s+public fun (\w+)\(""").findAll(guest).map { it.groupValues[1] }.toSet()

  @Test fun everyInputHasAGeneratedWidget() {
    for (name in listOf("Checkbox", "TriStateCheckbox", "Switch", "RadioButton", "Slider", "TextField", "OutlinedTextField")) {
      assertTrue(name in generated, "$name is generated, not only an error stub")
    }
  }

  /** The renderer takes a `TextFieldState` from the hand-written remote host, not the shared `when` in `GeneratedRemoteObjects.host`. */
  @Test fun textFieldStateBindsThroughTheHandWrittenHost() {
    assertTrue("handWrittenRemoteHost(" in host, "a renderer calls handWrittenRemoteHost")
    assertTrue(
      Regex("""handWrittenRemoteHost\(p_state as dev\.keliver\.compose\.remote\.RemoteObjectWire\)""").containsMatchIn(host),
      "the renderers' `state` comes from handWrittenRemoteHost",
    )
    val shared = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/GeneratedRemote.kt")
    if (shared.exists()) {
      assertTrue("TextFieldState" !in shared.readText(), "TextFieldState is not in the shared `when` (SIZE_OPTIONS)")
    }
  }

  /** MS4-17 (H1): the three `String` fields call the `TextFieldValue` overload with the host's reconciled text. */
  @Test fun stringFieldsReconcileTheirTextOnTheHost() {
    assertEquals(3, Regex("""val reconciled = rememberReconciledText\(value, onValueChange\)""").findAll(host).count())
    assertEquals(3, Regex("""value = reconciled\.value,\s+onValueChange = reconciled\.onValueChange,""").findAll(host).count())
  }

  /** MS4-17 (M1): the text-field colours are generated (`selectionColors` dropped), not error stubs. */
  @Test fun textFieldColorsAreGeneratedWithoutSelectionColors() {
    val values = File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedDefaults.kt").readText()
    for (owner in listOf("TextFieldDefaults", "OutlinedTextFieldDefaults")) {
      val body = values.substringAfter("public object $owner {").substringBefore("\n}\n")
      val colors = body.substringAfter("public fun colors(").substringBefore("): TextFieldColors")
      assertTrue("focusedContainerColor" in colors && "selectionColors" !in colors, "$owner.colors is generated without selectionColors")
    }
  }

  /** `labelPosition` and `contentPadding` are left to Compose's defaults (the config's `dropParams`). */
  @Test fun droppedParametersAreNotInTheGuestFunction() {
    for (name in listOf("TextField", "OutlinedTextField")) {
      val widget = Regex("""public fun $name\(\n  state: [^\n]*\n(.*?)\n\) \{""", RegexOption.DOT_MATCHES_ALL).find(guest)
      assertTrue(widget != null, "$name(state) is generated")
      assertTrue("labelPosition" !in widget.groupValues[1] && "contentPadding" !in widget.groupValues[1], "$name leaves labelPosition and contentPadding to the host")
    }
  }

  /**
   * The segmented rows and `Slider(state)` stay curated stubs that name the follow-up. `SegmentedButton` itself is an
   * extension of the row's scope, which has no guest type, so it has no stub of its own: the row's stub is the first error.
   */
  @Test fun segmentedButtonsAndSliderStateAreCuratedStubs() {
    for (name in listOf("SingleChoiceSegmentedButtonRow", "MultiChoiceSegmentedButtonRow", "RangeSlider")) {
      val stubs = Regex("""@Deprecated\("([^"\n]*(?:\\"[^"\n]*)*)", level = DeprecationLevel\.ERROR\)\s+@dev\.keliver\.compose\.KeliverErrorStub\s+public fun (?:[\w.]+\.)?$name\(""")
        .findAll(guest).toList()
      assertTrue(stubs.isNotEmpty(), "$name is an error stub")
      for (s in stubs) assertTrue("not yet" in s.groupValues[1], "$name names a follow-up: ${s.groupValues[1]}")
    }
    assertEquals(true, Regex("""@dev\.keliver\.compose\.KeliverErrorStub\s+public fun Slider\(state""").containsMatchIn(guest), "Slider(state) is an error stub")
  }
}
