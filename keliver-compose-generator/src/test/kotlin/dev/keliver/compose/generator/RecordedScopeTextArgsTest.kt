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
 * MS4-36 (8): `Shell` replaces EVERY string of a recorded scope block (the draw scopes', the graphics layer's and the semantics
 * receiver's) except the CODE arguments named by `recordedScopeCodeArgs` in `ChangeFolder.kt` (so a text argument a newer guest
 * sends is replaced, not kept). This test reads every argument the host decodes as a `String`, a `Char` or an `AnnotatedString` in
 * the generated replays (`GeneratedScopeReplay.kt` and `GeneratedReplay.kt`, which decodes the values nested in an argument) and
 * holds two lists: the code list equals the fold's (a code that is not in the fold would be destroyed, one the fold keeps that no
 * command has is stale), and the whole set of string arguments equals the reviewed one below, so a new string argument fails here
 * until a reviewer says whether it is text (replaced) or a code (added to the fold). It also holds the progress command's tag.
 */
class RecordedScopeTextArgsTest {
  private val base = "../keliver-compose-calls-composeui/src/commonMain/kotlin/dev/keliver/calls/composeui/"
  private val scopeReplay = File(base + "GeneratedScopeReplay.kt").readText()
  private val valueReplay = File(base + "GeneratedReplay.kt").readText()
  private val folder = File("../keliver-treehouse-host/src/commonMain/kotlin/dev/keliver/treehouse/ChangeFolder.kt").readText()

  private val codeArgsOfTheFold: Set<String> = Regex("""val recordedScopeCodeArgs: Set<String> = setOf\(([^)]*)\)""")
    .find(folder)!!.groupValues[1].let { list -> Regex(""""(\w+)"""").findAll(list).map { it.groupValues[1] }.toSet() }

  private fun stringArguments(source: String): Set<String> {
    val arg = Regex("""\ba(?:\.getValue\("(\w+)"\)|\["(\w+)"\])""")
    return source.lines()
      .filter { "jsonPrimitive.content" in it || "as androidx.compose.ui.text.AnnotatedString" in it }
      .filterNot { "(on as androidx.compose.ui.text.AnnotatedString)" in it } // a receiver, not an argument
      .map { line -> arg.find(line)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } ?: error("an argument is not read as a.getValue or a[]: $line") }
      .toSet()
  }

  @Test fun everyStringArgumentOfARecordedCommandIsReviewedAsTextOrCode() {
    val all = stringArguments(scopeReplay) + stringArguments(valueReplay)
    assertTrue(all.isNotEmpty(), "the replays have string arguments")
    val reviewedText = setOf(
      "text", "contentDescription", "stateDescription", "paneTitle", "testTag", "editableText", "inputText", "textSubstitution",
      "description", "url", "verbatim", "value",
      // An AnnotatedString nested in a call (`plus(other)`, `CommitTextCommand(annotatedString)`): its text is replaced like any string.
      "other", "annotatedString",
    )
    assertEquals(reviewedText + codeArgsOfTheFold, all, "a new string argument: is it text (the fold replaces it) or a code (name it in the fold)?")
    assertEquals(setOf("pathData", "fontFeatureSettings", "mask"), codeArgsOfTheFold, "the code arguments the fold keeps")
  }

  @Test fun theProgressCommandTheFoldDropsIsTheRecordersTag() {
    val tag = Regex("""(\d+) -> progressBarRangeInfo =""").find(scopeReplay)!!.groupValues[1]
    val folded = Regex("""const val PROGRESS_BAR_RANGE_INFO_COMMAND: Int = (\d+)""").find(folder)!!.groupValues[1]
    assertEquals(tag, folded)
  }
}
