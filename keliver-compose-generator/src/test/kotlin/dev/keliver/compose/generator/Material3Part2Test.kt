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
      // A text field's state is replayed empty (MS4-36 slice 2c): optional, a fresh `TextFieldState` when the frame holds none.
      Regex("""handWrittenRemoteHost\(w_state\)""").containsMatchIn(host) ||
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
    assertEquals(3, Regex("""val reconciled = rememberReconciledText\(value, p_valueAnswered, onValueChange\)""").findAll(host).count())
    // U76: the three `TextFieldValue` fields reconcile the whole value (text, selection, composition) with the same class.
    assertEquals(3, Regex("""val reconciled = rememberReconciledValue\(value, p_valueAnswered, onValueChange\)""").findAll(host).count())
    assertEquals(6, Regex("""value = reconciled\.value,\s+onValueChange = reconciled\.onValueChange,""").findAll(host).count())
  }

  /** MS4-17 (M1): the text-field colours are generated (`selectionColors` dropped), not error stubs. */
  @Test fun textFieldColorsAreGeneratedWithoutSelectionColors() {
    val values = File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedDefaults.kt").readText()
    for (owner in listOf("TextFieldDefaults", "OutlinedTextFieldDefaults")) {
      val body = values.substringAfter("public object $owner {").substringBefore("\n}\n")
      // The generated overload builds a call record (`TextFieldColors(DefaultsCall(…))`); an error stub throws.
      assertTrue(Regex("""public fun colors\([^{]*\{\s*val args = LinkedHashMap""").containsMatchIn(body), "$owner.colors is generated, not an error stub")
      assertTrue("focusedContainerColor" in body, "$owner.colors takes the container colours")
    }
    assertTrue("selectionColors" !in values, "selectionColors is dropped from the guest's factories")
  }

  /** MS4-17 (N1): the three `String` fields send the guest's count of handled events with `value`, one more property on the wire. */
  @Test fun stringFieldsSendTheGuestsAcknowledgement() {
    val schema = File("../keliver-compose-core-schema/src/main/kotlin/dev/keliver/compose/core/Generated.kt").readText()
    // The three `String` fields and the three `TextFieldValue` ones (U76).
    assertEquals(6, Regex("""val valueAnswered: kotlin\.Int = 0,""").findAll(schema).count(), "six widgets carry valueAnswered")
    // Never stored (review of #496): the count is about one per keystroke, so a stored frame of a password field would reveal its length.
    assertEquals(6, Regex("""@NeverCached val valueAnswered: kotlin\.Int = 0,""").findAll(schema).count(), "valueAnswered is @NeverCached")
    assertEquals(6, Regex("""valueAnswered = valueAnswered\.intValue,""").findAll(guest + File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/foundation/text/Generated.kt").readText()).count())
    assertEquals(3, Regex("""rememberReconciledText\(value, p_valueAnswered, onValueChange\)""").findAll(host).count())
    assertEquals(3, Regex("""rememberReconciledValue\(value, p_valueAnswered, onValueChange\)""").findAll(host).count())
  }

  /** §58: a search bar's field has only a `String` overload in Compose: the reconciled text itself, and what was typed goes before `onSearch`. */
  @Test fun theSearchFieldReconcilesItsQueryAsAString() {
    val field = host.substringAfter("internal class ComposeUiGenSearchBarDefaultsInputField1 ").substringBefore("\n}\n")
    assertTrue("val reconciled = rememberReconciledString(query, p_queryAnswered, onQueryChange)" in field, field)
    assertTrue(Regex("""query = reconciled\.value,\s+onQueryChange = reconciled\.onValueChange,\s+onSearch = searches,""").containsMatchIn(field), field)
    assertTrue(Regex("""val searches: .* flushHeld\(.*\); onSearch\(text\) \}""").containsMatchIn(field), field)
    // A default that calls a function of its own object by its bare name (`inputFieldColors()`) is imported from that object.
    assertTrue("import androidx.compose.material3.SearchBarDefaults.inputFieldColors\n" in host)
  }

  // The config's own checks (MS4-17, L3 and N6): each `require` has a test.
  private fun config(extra: String, declarations: String = "\"androidx.compose.material3.Foo(value,onValueChange)\""): File =
    File.createTempFile("cfg", ".json").also {
      it.deleteOnExit()
      it.writeText("""{"group":"g","schemaPackage":"p","schemaName":"S","declarations":[$declarations],$extra "x":0}""")
    }

  private fun assertRejected(file: File, part: String) {
    val e = kotlin.test.assertFailsWith<IllegalArgumentException> { loadConfig(file) }
    assertTrue(part in e.message.orEmpty(), e.message)
  }

  @Test fun dropParamsMustNameADeclaredParameter() {
    assertRejected(config("\"dropParams\":[\"androidx.compose.material3.Bar(a,b)#a\"],"), "dropParams: not in declarations")
    assertRejected(config("\"dropParams\":[\"androidx.compose.material3.Foo(value,onValueChange)#nope\"],"), "'nope' is not a parameter")
  }

  @Test fun reconcileStringValueMustNameADeclarationWithValueAndOnValueChange() {
    assertRejected(config("\"reconcileStringValue\":[\"androidx.compose.material3.Bar(value,onValueChange)\"],"), "reconcileStringValue: not in declarations")
    assertRejected(
      config("\"reconcileStringValue\":[\"androidx.compose.material3.Foo(a,b)\"],", "\"androidx.compose.material3.Foo(a,b)\""),
      "needs value and onValueChange",
    )
  }

  @Test fun handWrittenRemoteObjectsMustHaveABranchAndNoBase() {
    assertRejected(config("\"handWrittenRemoteObjects\":[\"androidx.compose.foundation.Nope\"],"), "no handWrittenRemoteHost branch")
    assertRejected(
      config("\"base\":\"core\",\"handWrittenRemoteObjects\":[\"androidx.compose.foundation.text.input.TextFieldState\"],"),
      "a group with a base has widgets only",
    )
  }

  /** Review N-b: the whole generation of core with a typo in a factory-form entry fails (not only the helper). */
  @Test fun aTypoInAFactoryDropParamsEntryFailsTheGeneration() {
    val typo = File.createTempFile("core-typo", ".json").also {
      it.deleteOnExit()
      it.writeText(
        File("core.json").readText().replace(
          "\"dropParams\": [",
          "\"dropParams\": [\n    \"androidx.compose.material3.TextFieldDefaults.colours#selectionColors\",",
        ),
      )
    }
    val classpath = System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")
    val sources = System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")
    val lock = lockJson.decodeFromString(Lock.serializer(), File("core.lock.json").readText())
    val failure = runCatching {
      generate(
        loadConfig(typo),
        lock,
        classpath.split(File.pathSeparator).map(::File),
        sources.split(File.pathSeparator).map(::File),
        callsRoots = listOf(File("../keliver-compose-calls/src/commonMain/kotlin")),
      )
    }.exceptionOrNull()?.message.orEmpty()
    assertTrue("no defaulted, non-crossing factory parameter matches" in failure && "colours#selectionColors" in failure, failure)
  }

  @Test fun aFactoryDropParamsEntryThatDroppedNothingIsReported() {
    val entries = listOf("androidx.compose.material3.TextFieldDefaults.colors#selectionColors", "androidx.compose.material3.TextFieldDefaults.colours#selectionColors", "androidx.compose.material3.Foo(a)#a")
    assertEquals(
      listOf("androidx.compose.material3.TextFieldDefaults.colours#selectionColors"),
      unmatchedFactoryDrops(entries, setOf("androidx.compose.material3.TextFieldDefaults.colors#selectionColors")),
    )
  }

  /**
   * `labelPosition` is left to Compose's default (the config's `dropParams`). `contentPadding` is not any more (MS4-17f, §30.3: the
   * three `PaddingValues` factories are computed in the guest, so the parameter crosses).
   */
  @Test fun droppedParametersAreNotInTheGuestFunction() {
    for (name in listOf("TextField", "OutlinedTextField", "SecureTextField", "OutlinedSecureTextField")) {
      val widget = Regex("""public fun $name\(\n  state: [^\n]*\n(.*?)\n\) \{""", RegexOption.DOT_MATCHES_ALL).find(guest)
      assertTrue(widget != null, "$name(state) is generated")
      assertTrue("labelPosition" !in widget.groupValues[1], "$name leaves labelPosition to the host")
      assertTrue("  contentPadding: dev.keliver.compose.foundation.layout.PaddingValues = " in widget.groupValues[1], "$name takes contentPadding")
    }
  }

  /** MS4-17f (§30.3): a `defaultOverrides` entry's `;host:` and `;import:` parts, in either order, apart from the guest's text. */
  @Test fun aDefaultOverrideSplitsGuestHostAndImportsInAnyOrder() {
    val a = parseDefaultOverride("if (label == null) { X() } else { Y() };host:if (p_labelPresent != true) { X() } else { Y() };import:a.b.C;import:d.E")
    assertEquals("if (label == null) { X() } else { Y() }", a.guest)
    assertEquals("if (p_labelPresent != true) { X() } else { Y() }", a.host)
    assertEquals(listOf("a.b.C", "d.E"), a.imports)
    val b = parseDefaultOverride("g();import:a.b.C;host:h();import:d.E")
    assertEquals(DefaultOverride("g()", "h()", listOf("a.b.C", "d.E")), b)
    assertEquals(DefaultOverride("g()", null, listOf("a.b.C")), parseDefaultOverride("g();import:a.b.C"))
    assertEquals(DefaultOverride("g()", null, emptyList()), parseDefaultOverride("g()"))
    // U86: Compose's default is internal: the host leaves the argument out.
    assertEquals(DefaultOverride("G", null, listOf("a.b.G"), hostOmits = true), parseDefaultOverride("G;host:omit;import:a.b.G"))
  }

  /** The host's renderer uses the `;host:` text (`p_labelPresent`, it has no `label` local); the guest keeps `label == null`. */
  @Test fun theHostRendererUsesTheHostTextOfADefaultOverride() {
    assertEquals(2, Regex("""if \(p_labelPresent != true\) \{ TextFieldDefaults\.contentPaddingWithoutLabel\(\) \} else \{ TextFieldDefaults\.contentPaddingWithLabel\(\) \}""").findAll(host).count(), "TextField(state) and SecureTextField")
    assertTrue("if (label == null) { TextFieldDefaults.contentPaddingWithoutLabel() }" in guest, "the guest's default names its own `label`")
    assertTrue("p_labelPresent" !in guest, "the guest never names the host's flag")
  }

  /** MS4-17f (§30.3): an `unspecifiedDefaults` colour is `Color.Unspecified` in the guest and sent only when the screen gives another. */
  @Test fun unspecifiedDefaultsAreNotPassedByTheGuest() {
    val values = File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedDefaults.kt").readText()
    val blends = Regex("""disabled(?:Checked|Unchecked)(?:Thumb|Track|Border|Icon)Color""").findAll(values).map { it.value }.toSet()
    val config = File("core.json").readText()
    val listed = Regex(""""androidx\.compose\.material3\.SwitchDefaults\.colors#(disabled\w+)"""").findAll(config.substringAfter("\"unspecifiedDefaults\"").substringBefore("]")).map { it.groupValues[1] }.toSet()
    assertEquals(7, listed.size)
    for (name in listed) {
      assertTrue(name in blends, name)
      assertTrue("    $name: dev.keliver.compose.ui.graphics.Color = dev.keliver.compose.ui.graphics.Color.Unspecified," in values, "$name defaults to Unspecified in the guest")
      assertTrue(Regex("""if \($name != \(dev\.keliver\.compose\.ui\.graphics\.Color\.Unspecified\)\) args\[\d+\]""").containsMatchIn(values), "$name is sent only when it is given")
    }
    // The colours not listed keep the guest's own default (a theme reference), so they are not Unspecified.
    assertTrue("    checkedThumbColor: dev.keliver.compose.ui.graphics.Color = dev.keliver.compose.ui.graphics.Color.Unspecified," !in values)
  }

  /** An `unspecifiedDefaults` entry that matches no defaulted factory parameter is the config's mistake (it would keep an uncomputable blend). */
  @Test fun anUnmatchedUnspecifiedDefaultIsRefused() {
    val entries = listOf("a.O.f#x", "a.O.f#y")
    assertEquals(listOf("a.O.f#y"), unmatchedUnspecifiedDefaults(entries, setOf("a.O.f#x")))
    assertEquals(emptyList(), unmatchedUnspecifiedDefaults(entries, entries.toSet()))
  }

  /**
   * `RangeSlider` and `Slider(state)` stay curated stubs that name the follow-up. The segmented rows and buttons were curated
   * stubs too until MS4-17b generated them (design §31, ScopeReceiverTest).
   */
  @Test fun rangeSliderAndSliderStateAreCuratedStubs() {
    for (name in listOf("SingleChoiceSegmentedButtonRow", "MultiChoiceSegmentedButtonRow")) {
      assertTrue(name in generated, "$name is generated since MS4-17b")
    }
    // MS4-17c: RangeSlider(value, onValueChange, valueRange, …) is generated; the state and slot overloads stay error stubs.
    val rangeStubs = Regex("""@Deprecated\("([^"\n]*(?:\\"[^"\n]*)*)", level = DeprecationLevel\.ERROR\)\s+@dev\.keliver\.compose\.KeliverErrorStub\s+public fun (?:[\w.]+\.)?RangeSlider\(""")
      .findAll(guest).toList()
    assertTrue(rangeStubs.isNotEmpty(), "the RangeSlider overloads with state or slots are error stubs")
    for (s in rangeStubs) assertTrue("by design" in s.groupValues[1] && "Use " in s.groupValues[1], "RangeSlider's stub says it is by design and names the alternative: ${s.groupValues[1]}")
    assertTrue(
      Regex("""public fun RangeSlider\(\n  value: kotlin\.ranges\.ClosedFloatingPointRange<kotlin\.Float>,\n  onValueChange: \(kotlin\.ranges\.ClosedFloatingPointRange<kotlin\.Float>\) -> kotlin\.Unit""").containsMatchIn(guest),
      "RangeSlider(value, onValueChange) is generated with Kotlin's own range type",
    )
    assertTrue("valueRange: kotlin.ranges.ClosedFloatingPointRange<kotlin.Float> = 0f..1f" in guest, "Slider's valueRange keeps Compose's default expression")
    assertTrue("floatRangeWire(valueRange)" in guest, "the stub sends the range as its wire")
    assertEquals(true, Regex("""@dev\.keliver\.compose\.KeliverErrorStub\s+public fun Slider\(state""").containsMatchIn(guest), "Slider(state) is an error stub")
  }
}
