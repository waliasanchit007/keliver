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
package dev.keliver.pictures

import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.filled.Add
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.unit.dp
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-31 remainder (1), docs/MIGRATION_TOOL.md "The picture comparison": every `convert` entry's legacy widget, drawn
 * by the real legacy host widgets, beside the tool's conversion of it, drawn by the generated host, in one JVM window;
 * and the reference app's two screens as a whole. Each pair is measured (size, the bounds of every text and clickable,
 * the colour of every text, the picture's difference) and held to `known-differences.tsv` and the document's table.
 */
private typealias GuestModifier = dev.keliver.compose.ui.Modifier
private typealias GuestColor = dev.keliver.compose.ui.graphics.Color

class PictureComparisonTest {
  private val out = System.getProperty("dev.keliver.pictures.out")?.let(::File)
  private val all = PAIRS + SCREENS

  private val measured: Map<String, Measured> by lazy { all.associate { it.id to measure(it, out) } }
  private val table: Map<String, KnownRow> by lazy {
    KnownTable.parse(PictureComparisonTest::class.java.getResource("/known-differences.tsv")!!.readText())
  }

  @Test fun everyPairIsWhatTheTableSays() {
    val failures = all.flatMap { p ->
      problems(measured.getValue(p.id), table[p.id]).map { "${p.id}: $it" }
    }
    assertTrue(failures.isEmpty(), "\n" + failures.joinToString("\n") + "\n\nmeasured:\n" + measured.values.joinToString("\n") { it.line() })
  }

  @Test fun theTableListsOnlyPairsThatExist() {
    val ids = all.map { it.id }.toSet()
    assertEquals(emptySet(), table.keys - ids, "a row of known-differences.tsv names no pair")
    assertEquals(all.size, ids.size, "two pairs share an id")
  }

  /** What a person reads: the document's table of known differences is the only place a difference gets a name. */
  @Test fun theTableNamesOnlyWhatTheDocumentNamesAndTheDocumentNamesOnlyWhatIsUsed() {
    val documented = documentedDifferences()
    val used = table.values.flatMap { it.ids }.toSet()
    assertEquals(emptySet(), used - documented, "a known difference the document does not name")
    assertEquals(emptySet(), documented - used, "a known difference the document names and no pair shows (gone: delete its row)")
  }

  @Test fun everyConvertEntryHasAPairOrAReasonItIsNotDrawn() {
    val entries = Json.parseToJsonElement(File(System.getProperty("dev.keliver.pictures.members")).readText())
      .jsonObject.getValue("entries").jsonArray.map { it.jsonObject }
    val converts = entries.filter { "convert" in it }.map { it.getValue("schema").jsonPrimitive.content + "." + it.getValue("member").jsonPrimitive.content }.toSet()
    val covered = PAIRS.flatMap { it.covers }.toSet()
    assertEquals(emptySet(), covered - converts, "a pair stands for an entry that has no `convert`")
    assertEquals(NOT_DRAWN.keys, converts - covered, "the convert entries with no pair are exactly the listed ones, each with its reason")
    NOT_DRAWN.forEach { (k, why) -> assertTrue(why.length > 20, "$k needs a reason") }
  }

  /**
   * `covers` is a claim: the pair's legacy function must call each member it names (a widget by its name, a modifier or a
   * property by its lower-case name, a lazy list as `LazyColumn` or `LazyRow`), or the table's "covered" would be a label.
   */
  @Test fun everyPairCallsWhatItCovers() {
    val src = File(System.getProperty("dev.keliver.pictures.pairsSrc")).listFiles { f -> f.extension == "kt" }!!.joinToString("\n") { it.readText() }
    val kinds = Json.parseToJsonElement(File(System.getProperty("dev.keliver.pictures.members")).readText())
      .jsonObject.getValue("entries").jsonArray.map { it.jsonObject }
      .associate { (it.getValue("schema").jsonPrimitive.content + "." + it.getValue("member").jsonPrimitive.content) to it.getValue("kind").jsonPrimitive.content }
    val failures = PAIRS.mapNotNull { p ->
      val start = src.indexOf("fun pair_${p.id}()")
      require(start >= 0) { "no legacy function pair_${p.id} in src/legacyPairs" }
      val next = src.indexOf("@Composable fun pair_", start + 1).let { if (it < 0) src.length else it }
      val missing = missingCalls(p.covers, src.substring(start, next), kinds)
      if (missing.isEmpty()) null else "${p.id} covers $missing but its legacy function does not call them"
    }
    assertTrue(failures.isEmpty(), failures.joinToString("\n"))
  }

  @Test fun aPairThatDoesNotCallWhatItCoversIsReported() {
    val kinds = mapOf("KeliverMaterial.Switch" to "widget", "KeliverMaterial.Offset" to "modifier", "RedwoodLazyLayout.LazyList" to "widget")
    val body = "fun pair_X() { Text(text = \"a\", modifier = Modifier.offset(1, 2)); LazyRow { } }"
    assertEquals(listOf("KeliverMaterial.Switch"), missingCalls(kinds.keys.toList(), body, kinds))
  }

  /** The members of [covers] whose call [body] does not contain. */
  private fun missingCalls(covers: List<String>, body: String, kinds: Map<String, String>): List<String> = covers.filter { c ->
    val member = c.substringAfter('.')
    val names = when {
      member == "LazyList" -> listOf("LazyColumn", "LazyRow")
      kinds[c] == "modifier" -> listOf(member.replaceFirstChar { it.lowercase() })
      else -> listOf(member)
    }
    names.none { Regex("\\b$it\\b").containsMatchIn(body) }
  }

  /**
   * The controls: a comparison that cannot fail proves nothing. Each of these is a deliberately wrong conversion of
   * `pair_Text`, and each must be reported.
   */
  @Test fun theControlsFail() {
    fun control(id: String, converted: @androidx.compose.runtime.Composable () -> Unit) =
      problems(measure(id, { pictures.legacy.pair_Text() }, converted, inColumn = true, dialog = false, out = null), null)

    // The text changed.
    val text = control("text") { Text("Plain tex") }
    assertTrue(text.any { "texts differ" in it }, text.toString())
    // Everything moved by 10 dp.
    val moved = control("moved") {
      Box(modifier = GuestModifier.padding(10.dp)) { Text("Plain text") }
    }
    assertTrue(moved.any { "unexpected difference" in it }, moved.toString())
    // The colour changed.
    val colour = control("colour") { Text("Plain text", color = GuestColor.Red) }
    assertTrue(colour.any { "colour changed" in it }, colour.toString())
    // A clickable went: a Button in the legacy side, a Text in the converted one.
    val click = problems(
      measure("click", { pictures.legacy.pair_Button() }, { Text("Go") }, inColumn = true, dialog = false),
      null,
    )
    assertTrue(click.any { "clickables differ" in it }, click.toString())
    // An icon that lost its description (a screen reader says nothing of it).
    val described = problems(
      measure("description", { pictures.legacy.pair_Icon() }, { Icon(imageVector = Icons.Filled.Add, contentDescription = null) }, inColumn = true, dialog = false),
      null,
    )
    assertTrue(described.any { "content descriptions differ" in it }, described.toString())
  }

  /** The legacy pair and the converted one of a pair with a description read the same one (the comparison reads it at all). */
  @Test fun theDescriptionsAreRead() {
    assertEquals(listOf("add"), measured.getValue("Icon").legacy.descriptions)
    assertEquals(listOf("add"), measured.getValue("Icon").converted.descriptions)
  }

  /** A row that names a difference the measurement no longer shows, and one whose bound is loose or passed, must fail too. */
  @Test fun aRowThatDoesNotFitItsPairFails() {
    val text = measured.getValue("Text")
    val gone = problems(text, KnownRow("Text", listOf("text-wraps"), null, null, null, null))
    assertTrue(gone.any { "is gone" in it }, gone.toString())

    val listItem = measured.getValue("ListItem")
    val unnamed = problems(listItem, null)
    assertTrue(unnamed.any { "unexpected difference" in it }, "an unlisted difference fails: $unnamed")
    val passed = problems(listItem, KnownRow("ListItem", listOf("listitem-width"), 10f, 265f, null, 0.3))
    assertTrue(passed.any { "passes its bound" in it }, passed.toString())
    val loose = problems(listItem, KnownRow("ListItem", listOf("listitem-width"), 5000f, 265f, null, 0.3))
    assertTrue(loose.any { "loose" in it }, loose.toString())
    val unbounded = problems(listItem, KnownRow("ListItem", listOf("listitem-width"), 265f, null, null, 0.3))
    assertTrue(unbounded.any { "not bounded" in it }, unbounded.toString())
    // A bound a little above the cap (what the pair measures plus 4 dp, 10 % or a fifth of the legacy width) is loose too.
    val width = measured.getValue("ListItem").sizeDelta.toDouble()
    val slack = maxOf(SLACK_DP, SLACK_REL * width, 0.2 * measured.getValue("ListItem").legacy.size.width)
    val nearly = problems(listItem, KnownRow("ListItem", listOf("listitem-width"), (width + slack + 2).toFloat(), width.toFloat() + 1, null, null, true))
    assertTrue(nearly.any { "is loose" in it && "size" in it }, nearly.toString())
    val capped = problems(listItem, KnownRow("ListItem", listOf("listitem-width"), (width + slack - 1).toFloat(), width.toFloat() + 1, null, null, true))
    assertTrue(capped.none { "size" in it }, "a bound under its cap passes: $capped")
  }

  /** Not a gate: with -Pkeliver.pictures.out=<dir> the pictures are written and the measurements and suggested rows printed. */
  @Test fun report() {
    val dir = out ?: return
    val lines = mutableListOf<String>()
    val suggestions = mutableListOf<String>()
    all.forEach { p ->
      val m = measured.getValue(p.id)
      lines += m.line()
      if (m.inkDelta > INK_EQUAL && m.textsEqual) {
        lines += m.legacy.texts.zip(m.converted.texts).joinToString("\n") { (a, b) ->
          "    \"${a.text}\" ink %08x -> %08x on %08x -> %08x".format(a.ink, b.ink, a.ground, b.ground)
        }
      }
      if (problems(m, null).isNotEmpty()) suggestions += suggestion(m)
    }
    dir.mkdirs()
    File(dir, "report.txt").writeText(lines.joinToString("\n") + "\n\n# suggested rows (name the difference, then check the bounds)\n" + suggestions.joinToString("\n"))
  }

  private fun documentedDifferences(): Set<String> {
    val doc = File(System.getProperty("dev.keliver.pictures.doc")).readText()
    val start = doc.indexOf("\n## The picture comparison")
    require(start >= 0) { "docs/MIGRATION_TOOL.md has no section '## The picture comparison'" }
    val end = doc.indexOf("\n## ", start + 5).let { if (it < 0) doc.length else it }
    val section = doc.substring(start, end)
    return Regex("^\\| `([a-z0-9-]+)` \\|", RegexOption.MULTILINE).findAll(section).map { it.groupValues[1] }.toSet()
  }

  private companion object {
    val NOT_DRAWN = mapOf(
      "KeliverMaterial.StyledBox" to "a recipe: an app component, and this repository has no host renderer for the recipes' group",
      "KeliverMaterial.Shimmer" to "a recipe: an app component, and this repository has no host renderer for the recipes' group",
      "KeliverMaterial.Theme" to "a recipe: an app component, and this repository has no host renderer for the recipes' group",
      "KeliverMaterial.RichText" to "a recipe: an app component, and this repository has no host renderer for the recipes' group",
      "KeliverMaterial.AnimatedBorder" to "a recipe: an app component, and this repository has no host renderer for the recipes' group",
      "KeliverMaterial.Reuse" to "dropped: a reuse hint the legacy host ignored, nothing to draw",
      "KeliverMaterial.SelectionTag" to "dropped: the editor's geometry reporter, nothing to draw",
    )
  }
}
