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
 * MS4-36 (8): `Shell` replaces the text arguments of a recorded scope block (the draw scopes', the graphics layer's and the
 * semantics receiver's) by NAME: `recordedScopeTextArgs` in `ChangeFolder.kt`. A recorded command argument that holds text and is
 * not named there would reach the disk in a `Shell` frame, so this test reads every argument of the generated replay
 * (`GeneratedScopeReplay.kt`) that the host decodes as a `String` or an `AnnotatedString` and holds the two lists equal: a new text
 * argument fails here until the fold names it, and a name the fold carries that no command has is a stale line. The one string
 * argument that is no text is `addSvg`'s path data (a code), listed as such.
 */
class RecordedScopeTextArgsTest {
  private val replay = File("../keliver-compose-calls-composeui/src/commonMain/kotlin/dev/keliver/calls/composeui/GeneratedScopeReplay.kt").readText()
  private val folder = File("../keliver-treehouse-host/src/commonMain/kotlin/dev/keliver/treehouse/ChangeFolder.kt").readText()

  private val textArgsOfTheFold: Set<String> = Regex("""val recordedScopeTextArgs: Set<String> = setOf\(([^)]*)\)""")
    .find(folder)!!.groupValues[1].let { list -> Regex(""""(\w+)"""").findAll(list).map { it.groupValues[1] }.toSet() }

  @Test fun everyStringOrAnnotatedStringArgumentOfARecordedCommandIsNamedByTheFoldOrIsACode() {
    val arg = Regex("""\ba(?:\.getValue\("(\w+)"\)|\["(\w+)"\])""")
    val stringArgs = replay.lines()
      .filter { "jsonPrimitive.content" in it || "as androidx.compose.ui.text.AnnotatedString" in it }
      .map { line -> arg.find(line)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } ?: error("an argument is not read as a.getValue or a[]: $line") }
      .toSet()
    assertTrue(stringArgs.isNotEmpty(), "the replay has string arguments")
    assertEquals(setOf("pathData"), stringArgs - textArgsOfTheFold, "string arguments the fold does not replace (codes must be listed here by a reviewer)")
    assertEquals(emptySet(), textArgsOfTheFold - stringArgs, "names the fold replaces that no recorded command has")
  }
}
