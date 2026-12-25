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

/**
 * MS4-08 (design §5, case 3): a nullable parameter whose default only the host knows. Left out, an explicit `null` and a value are three
 * things on the wire. The rule itself ([splitHostOnlyDefaults]), and the checked-in generated files (checkComposeApi keeps them fresh).
 */
class HostOnlyDefaultsTest {
  private val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  private val sources = (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
  private val defaults = DefaultsMirror(ApiReader(classpath), SourceReader(sources), classpath)

  private val slot = TypeRef("kotlin.Function0", nullable = true, args = listOf(TypeRef("kotlin.Unit")), composable = true)
  private val border = TypeRef(TypeMap.BORDER_STROKE, nullable = true)
  private val material = "androidx.compose.material3"

  private fun widget(name: String, vararg params: ParamInfo) = DeclInfo("$material.$name", material, name, null, null, params.toList(), TypeRef("kotlin.Unit"), isInline = false, isComposable = true)
    .also { it.imports = listOf("AssistChipDefaults", "BottomSheetDefaults", "ButtonDefaults").associateWith { n -> "$material.$n" } }

  @Test fun aBorderTheGuestCannotWriteGetsAStandInAndTheHostKeepsComposesText() {
    val p = ParamInfo("border", border, hasDefault = true, defaultText = "AssistChipDefaults.assistChipBorder(enabled)")
    splitHostOnlyDefaults(widget("AssistChip", p), defaults)
    assertEquals(TypeMap.BORDER_STROKE_DEFAULT, p.defaultText)
    assertEquals("AssistChipDefaults.assistChipBorder(enabled)", p.hostDefaultText)
  }

  @Test fun aSlotTheGuestCannotWriteIsLeftOutOfTheHostsCall() {
    val p = ParamInfo("dragHandle", slot, hasDefault = true, defaultText = "{ BottomSheetDefaults.DragHandle() }")
    val d = widget("ModalBottomSheet", p)
    splitHostOnlyDefaults(d, defaults)
    assertEquals(TypeMap.SLOT_DEFAULT, p.defaultText)
    assertEquals(null, p.hostDefaultText, "neither side writes the default: the host leaves the argument out")
    assertTrue(classify(d).single().hostDefaultSlot)
  }

  /** What the guest can write, what cannot be null and what is null anyway stay as they are: nothing beyond the design's case 3. */
  @Test fun everyOtherParameterIsUntouched() {
    val untouched = listOf(
      ParamInfo("border", border, hasDefault = true, defaultText = "null"),
      ParamInfo("border", border, hasDefault = true, defaultText = "ButtonDefaults.outlinedButtonBorder(enabled)"),
      ParamInfo("border", border.copy(nullable = false), hasDefault = true, defaultText = "AssistChipDefaults.assistChipBorder(enabled)"),
      ParamInfo("border", border, hasDefault = false),
      ParamInfo("title", slot, hasDefault = true, defaultText = "null"),
      ParamInfo("dragHandle", slot.copy(nullable = false), hasDefault = true, defaultText = "{ BottomSheetDefaults.DragHandle() }"),
    )
    for (p in untouched) {
      val before = p.copy()
      splitHostOnlyDefaults(widget("Any", p), defaults)
      assertEquals(before, p)
    }
  }

  /** The three states on the wire, and one host call per combination of the two slots that were passed. */
  @Test fun theDatePickersCallIsSplitOnWhatTheGuestPassed() {
    val schema = File("../keliver-compose-material3-pickers-schema/src/main/kotlin").walk().filter { it.name.startsWith("Generated") }.joinToString("\n") { it.readText() }
    val guest = File("../keliver-compose-material3-pickers-compose/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedPickers.kt").readText()
    val host = File("../keliver-compose-material3-pickers-composeui/src/commonMain/kotlin/dev/keliver/compose/material3pickers/composeui/Generated.kt").readText()
    // DatePicker and DateRangePicker.
    for (slot in listOf("title", "headline")) {
      assertEquals(2, Regex("""val ${slot}Present: kotlin\.Boolean\?,""").findAll(schema).count(), slot)
      assertEquals(2, Regex("""${slot}Present = if \($slot === dev\.keliver\.compose\.wire\.HostDefaultSlot\) null else $slot != null,""").findAll(guest).count(), slot)
    }
    val call = Regex("""      when \{\n(.*?)\n      \}""", RegexOption.DOT_MATCHES_ALL).findAll(host).map { it.groupValues[1] }.first { "material3.DatePicker(" in it }
    val branches = call.split("material3.DatePicker(").drop(1)
    assertEquals(listOf(false to false, false to true, true to false, true to true), branches.map { b -> Regex("(?m)^ +title = ").containsMatchIn(b) to Regex("(?m)^ +headline = ").containsMatchIn(b) }.sortedBy { it.toString() })
  }

  /** `AsyncImage(fallback = error)`: the guest can write the default, but its explicit null had no wire form. */
  @Test fun coilsFallbackCrossesWithItsExplicitNull() {
    val guest = File("../keliver-compose-coil-compose/src/commonMain/kotlin/dev/keliver/coil3/compose/Generated.kt").readText()
    assertTrue("fallback: dev.keliver.compose.ui.graphics.painter.Painter? = error," in guest)
    assertTrue("(fallback?.atThisPlace(here) ?: dev.keliver.compose.ui.graphics.painter.Painter.ExplicitNull)" in guest)
  }

  /**
   * `KeyboardOptions.copy(autoCorrectEnabled = this.autoCorrectEnabled)`: a Boolean has no stand-in, so there is an overload with it and one
   * without. `showKeyboardOnFocus` needs none: Compose's default is `null` itself, so leaving it out clears it, in the call and in what the
   * guest reads back.
   */
  @Test fun aCopyWithANullableBooleanHasAnOverloadWithAndWithoutIt() {
    val calls = File("../keliver-compose-calls/src/commonMain/kotlin/dev/keliver/calls/compose/foundation/text/GeneratedCalls.kt").readText()
    val overloads = Regex("""public fun copy\(\n(.*?)\n  \): dev\.keliver\.calls\.compose\.foundation\.text\.KeyboardOptions""", RegexOption.DOT_MATCHES_ALL).findAll(calls).map { it.groupValues[1] }.toList()
    assertEquals(listOf(false, true), overloads.map { "autoCorrectEnabled: kotlin.Boolean?," in it }.sorted())
    assertTrue(overloads.all { "showKeyboardOnFocus: kotlin.Boolean? = null," in it }, overloads.toString())
    assertTrue("""; put("showKeyboardOnFocus", showKeyboardOnFocus) }""" in calls, "read back as cleared")
    val replay = File("../keliver-compose-calls-composeui/src/commonMain/kotlin/dev/keliver/calls/composeui/GeneratedReplay.kt").readText()
    assertTrue("(on as androidx.compose.foundation.text.KeyboardOptions).autoCorrectEnabled" in replay)
    assertTrue("(on as androidx.compose.foundation.text.KeyboardOptions).showKeyboardOnFocus" !in replay, "the host does not keep what Compose clears")
    assertTrue("cannot be told from not passed" !in File("values.report.md").readText(), "no explicit null is lost in a recorded call")
  }
}
