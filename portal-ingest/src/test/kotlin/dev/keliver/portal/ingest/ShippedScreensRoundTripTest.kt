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
package dev.keliver.portal.ingest

import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * C6 (RELEASING.md): the reference app's and the sample's own screens, as the repository holds them.
 *
 * Each file: a write-back with no edit leaves every byte; each literal string or number the editor shows, edited alone,
 * changes only its own token (and undoing it gives the file back); the RawCode parts are recorded, with their reasons.
 * The report is compared line for line with `src/test/resources/c6-screens.txt`: re-record it from
 * `portal-ingest/build/c6-screens.txt` when a screen changes.
 */
class ShippedScreensRoundTripTest {
  private val repo = File(System.getProperty("dev.keliver.portal.c6.repo"))

  private class Screen(val path: String)

  private val screens = listOf(
    Screen("reference/inventory/app-0.5/src/jsMain/kotlin/screens/inventory.kt"),
    Screen("reference/inventory/app-0.5/src/jsMain/kotlin/screens/item.kt"),
    Screen("reference/inventory/app/src/jsMain/kotlin/screens/inventory.kt"),
    Screen("reference/inventory/app/src/jsMain/kotlin/screens/item.kt"),
    Screen("sample/guest/src/jsMain/kotlin/dev/keliver/sample/guest/WorkoutsInline.kt"),
    Screen("sample/guest/src/jsMain/kotlin/dev/keliver/sample/guest/WorkoutsPresenter.kt"),
  )

  private fun rows(screen: Screen): List<String> {
    val source = File(repo, screen.path).readText()
    val out = mutableListOf<String>()
    // What the editor opens: the file's screen (its first `@Composable`), with the screen grammar (bindings).
    val read = Recognizer.recognize(screen.path, source) ?: error("${screen.path}: not opened as a screen")
    val raws = ComposeFixtures.raws(read.root)
    out += "${screen.path}: ${ComposeFixtures.widgets(read.root).size} widgets, ${raws.size} RawCode"
    raws.forEach {
      // The reason, without the grammar's list of allowed forms.
      val why = read.rawReasonByHandle[it.handle.v]?.substringBefore(" (a Boolean field")
      out += "  RawCode `${it.text.lineSequence().first().trim().take(50)}`: ${why?.take(200)}"
    }
    val d0 = UiDocument("screen", read.root, read.contract, 0, 10_000)
    assertEquals(source, merged(screen.path, source, d0, d0), "${screen.path}: no edit must change no byte")

    var edits = 0
    // A Condition's or Repeat's strings are field names (the contract's), not values an author typed into the screen.
    for (node in ComposeFixtures.widgets(read.root).filterNot { it.type == "Condition" || it.type == "Repeat" }) {
      for ((name, value) in node.props) {
        val lit = value as? PropValue.Lit ?: continue
        val changed = when (lit.tag) {
          "s" -> lit.copy(s = lit.s + "!")
          "i" -> lit.copy(i = lit.i!! + 1)
          else -> continue
        }
        val where = "${screen.path}: ${node.type.substringAfterLast('.')} $name"
        val applied = d0.applyBatch(listOf(DocOp.SetProp(node.handle, name, changed))).result ?: error("$where: not applied")
        val outcome = WriteBack.attempt(source, applied.doc, fileName = screen.path, base = d0)
        if (outcome !is WriteBack.Outcome.Merged) {
          out += "  refused: ${node.type.substringAfterLast('.')} $name: ${(outcome as WriteBack.Outcome.NotSurgical).reason}"
          continue
        }
        val (old, new) = if (lit.tag == "s") "\"${lit.s}\"" to "\"${lit.s}!\"" else "${lit.i}" to "${lit.i!! + 1}"
        assertOnlyOneToken(source, outcome.text, old, new, where)
        val undone = applied.doc.replay(applied.inverseBatch)
        assertEquals(source, merged(screen.path, outcome.text, undone, applied.doc), "$where: the undone edit must give the file back")
        edits++
      }
    }
    out += "  $edits one-token edits"
    return out
  }

  private fun merged(path: String, text: String, target: UiDocument, base: UiDocument): String =
    when (val o = WriteBack.attempt(text, target, fileName = path, base = base)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("$path: not surgical: ${o.reason}")
    }

  /** [after] is [before] with exactly one occurrence of [old] replaced by [new]. */
  private fun assertOnlyOneToken(before: String, after: String, old: String, new: String, where: String) {
    var at = before.indexOf(old)
    var found = false
    while (at >= 0 && !found) {
      found = before.substring(0, at) + new + before.substring(at + old.length) == after
      at = before.indexOf(old, at + 1)
    }
    assertTrue(found, "$where: only the token $old may change, got:\n$after")
  }

  @Test fun theReferenceAppsAndTheSamplesScreensRoundTrip() {
    val report = screens.flatMap(::rows).joinToString("\n", postfix = "\n")
    File("build/c6-screens.txt").apply { parentFile.mkdirs() }.writeText(report)
    assertEquals(javaClass.getResource("/c6-screens.txt")!!.readText(), report)
  }
}
