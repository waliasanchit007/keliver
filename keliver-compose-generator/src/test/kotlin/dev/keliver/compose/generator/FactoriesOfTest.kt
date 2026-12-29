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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MS4-18, design §29: how an optional group's widget reaches its `*Defaults` members. The values owner (core) lists the
 * group's widget in `factoriesOf`; core then writes the factories (lock entries, guest stubs, host replay, a public
 * converter) and the references (the guest's members, the host's by-name `when`), and the group only names them.
 */
class FactoriesOfTest {
  private val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  private val sources = (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
  private val api = ApiReader(classpath)

  /** `DatePicker(state, …, colors, …)`: its `colors` default is the factory `DatePickerDefaults.colors()`. */
  private val picker: String by lazy { api.overloadSpecs("androidx.compose.material3", null, "DatePicker").first { ",colors," in it } }

  /** `AlertDialog`'s plain overload: its shape and colours default to `AlertDialogDefaults` references (not factories). */
  private val dialog: String by lazy {
    api.overloadSpecs("androidx.compose.material3", null, "AlertDialog").first { it.startsWith("androidx.compose.material3.AlertDialog(onDismissRequest,confirmButton,") }
  }

  private val pickerState = "androidx.compose.material3.DatePickerState|initialSelectedDateMillis=selectedDateMillis"

  private fun config(text: String): Config = loadConfig(
    File.createTempFile("factories-of", ".json").apply {
      deleteOnExit()
      writeText(text)
    },
  )

  private val head = """"schemaPackage": "p", "schemaName": "S""""
  private val reason = "sampled in group g's corpus, with DatePicker (design §29)"

  // `DatePicker`'s `dateFormatter` default is a factory too (`remember { DatePickerDefaults.dateFormatter() }`).
  private val exempt = listOf("colors", "dateFormatter").joinToString { """{"spec": "androidx.compose.material3.DatePickerDefaults.$it", "reason": "$reason"}""" }

  private fun owner(vararg factoriesOf: String, exempted: Boolean = true): Config {
    val list = factoriesOf.joinToString { "\"$it\"" }
    return config("""{"group": "o", $head, "declarations": [], "factoriesOf": [$list], "corpus": {"exempt": [${if (exempted) exempt else ""}]}}""")
  }

  // The checked-in pickers group writes this factory by hand; a generated one lacks these four of its arguments.
  private val dropped = listOf("initialDisplayedMonthMillis", "yearRange", "initialDisplayMode", "selectableDates")
    .joinToString { """"androidx.compose.material3.rememberDatePickerState#$it": "not this test's"""" }

  private fun group(widget: String, remote: String): Config = config(
    """{"group": "g", $head, "base": "dev.keliver.compose.core", "guestFileSuffix": "G", "declarations": ["$widget"],
      "remoteObjects": ["$remote"], "droppedArguments": {$dropped}}""",
  )

  @Test fun theOwnerWritesTheFactoriesAnotherGroupsWidgetNames() {
    val without = generate(owner(), Lock("o"), classpath, sources)
    assertTrue(without.lock.factories.keys.none { "DatePickerDefaults" in it }, without.lock.factories.keys.toString())

    val withIt = owner(picker)
    val out = generate(withIt, Lock("o"), classpath, sources)
    val made = out.lock.factories.keys.filter { "DatePickerDefaults#colors(" in it }
    assertTrue(made.isNotEmpty(), "core's lock gets DatePickerDefaults.colors: ${out.lock.factories.keys}")
    // The guest stub (keliver-compose-values) and the host replay are the owner's.
    val values = out.values.values.joinToString("\n")
    assertTrue(Regex("""public object DatePickerDefaults \{[\s\S]*?public fun colors\(""").containsMatchIn(values), "the guest's DatePickerDefaults.colors is the owner's")
    val host = out.host.values.single()
    assertTrue("androidx.compose.material3.DatePickerDefaults.colors(" in host, "the owner's host replays the factory")
    // The type the group's renderer takes has a public converter; the widget itself is not the owner's.
    assertTrue("androidx.compose.material3.DatePickerColors" in withIt.publicConverterTypes, withIt.publicConverterTypes.toString())
    assertTrue("@dev.keliver.RedwoodCodegenApi\npublic fun dev.keliver.compose.material3.DatePickerColors.toCompose()" in host, "public behind @RedwoodCodegenApi")
    assertTrue(out.lock.widgets.keys.none { "DatePicker" in it }, out.lock.widgets.keys.toString())
  }

  @Test fun theOwnerWritesTheReferencesAnotherGroupsWidgetNames() {
    val without = generate(owner(), Lock("o"), classpath, sources)
    assertFalse("AlertDialogDefaults" in without.values.values.joinToString("\n"))
    val out = generate(owner(dialog), Lock("o"), classpath, sources)
    assertTrue("public object AlertDialogDefaults" in out.values.values.joinToString("\n"), "the guest's AlertDialogDefaults is the owner's")
    // The host resolves the guest's reference by name in the owner's `when` (core-composeui), which the group's renderer reaches.
    assertTrue("\"AlertDialogDefaults.containerColor\" -> androidx.compose.material3.AlertDialogDefaults.containerColor" in out.host.values.single())
  }

  @Test fun theOwnersCorpusExemptsTheFactoryWithItsReason() {
    val out = generate(owner(picker), Lock("o"), classpath, sources)
    val rows = out.corpus!!.rows.filter { it.kind == "factory" && it.api.startsWith("DatePickerDefaults.colors") }
    assertTrue(rows.isNotEmpty() && rows.all { it.exempt && it.notes == reason }, rows.map { it.notes }.toString())
  }

  @Test fun aFactoryOnlyAnotherGroupTakesWithoutAnExemptEntryFailsTheOwnersGeneration() {
    val e = runCatching { generate(owner(picker, exempted = false), Lock("o"), classpath, sources) }.exceptionOrNull()
    assertTrue("add a corpus.exempt entry" in e?.message.orEmpty() && "DatePickerDefaults.colors" in e?.message.orEmpty(), e?.message)
  }

  @Test fun theGroupNamesTheOwnersFactoriesAndIsRefusedWithoutThem() {
    val lacking = generate(owner(), Lock("o"), classpath, sources).lock
    val refused = runCatching { generate(group(picker, pickerState), Lock("g"), classpath, sources, factoryOwner = lacking) }.exceptionOrNull()
    // Refused when the group's lock asks the owner's for the factory's tag (or, for one already planned, by the base check).
    assertTrue("factoriesOf" in refused?.message.orEmpty() && "DatePickerDefaults" in refused?.message.orEmpty(), refused?.message)

    val owning = generate(owner(picker), Lock("o"), classpath, sources).lock
    val out = generate(group(picker, pickerState), Lock("g"), classpath, sources, factoryOwner = owning)
    assertEquals(1, out.lock.widgets.keys.count { "DatePicker(" in it }, out.lock.widgets.keys.toString())
    // The group names the owner's factory (its renderer calls the owner's public converter) and writes none of its own.
    assertTrue("DatePickerColors" in out.host.values.single())
    // (Its `values` are computed but never written: only the owner's run has `--out-values`, which `runGroup` refuses here.)
    assertEquals(emptyMap(), out.lock.factories)
  }

  @Test fun theConfigsChecksRefuseMisuse() {
    fun refused(text: String): String = runCatching { config(text) }.exceptionOrNull()?.message.orEmpty()
    assertTrue("factoriesOf is the values owner's" in refused("""{"group": "g", $head, "base": "dev.keliver.compose.core", "factoriesOf": ["a.B(x)"]}"""))
    assertTrue("lists its own or a moved widget" in refused("""{"group": "o", $head, "declarations": ["a.B(x)"], "factoriesOf": ["a.B(x)"]}"""))
    assertTrue("lists its own or a moved widget" in refused("""{"group": "o", $head, "moved": [{"widget": "a.B(x)", "to": "g"}], "factoriesOf": ["a.B(x)"]}"""))
    assertTrue("lists a widget twice" in refused("""{"group": "o", $head, "factoriesOf": ["a.B(x)", "a.B(x)"]}"""))
  }

  /** The checked-in configs: every `factoriesOf` widget is declared by exactly one optional group, and none is core's own. */
  @Test fun everyCheckedInFactoriesOfWidgetIsAGroupsWidget() {
    val core = loadConfig(File("core.json"))
    val groups = listOf("material3-pickers", "material3-overlays").map { loadConfig(File("$it.json")) }
    for (spec in core.factoriesOf) {
      val owners = groups.filter { spec in it.declarations }.map { it.group }
      assertEquals(1, owners.size, "$spec is declared by exactly one optional group: $owners")
    }
  }
}
