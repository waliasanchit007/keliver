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

import dev.keliver.portal.ingest.ComposeFixtures.raws
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * MS4-32: the screen `keliver-new-screen.sh` writes on the 0.5 line (the Bindings form on the generated core
 * widgets) is read by the editor with 0 RawCode (D14's bar), and uses no 0.4 widget (`StyledText`). The text is the
 * script's own heredoc for the 0.5 line with its two shell variables filled in, so a template edit is checked here.
 */
class ScaffoldedScreenIngestTest {
  private fun template(): String {
    val script = File(System.getProperty("dev.keliver.portal.newScreenScript")).readText()
    val after = script.substringAfter("if [ \"\$IS05\" = 1 ]; then\ncat > \"\$SCREEN_FILE\" <<EOF\n")
    assertTrue(after !== script, "the 0.5 screen template is not where this test looks for it")
    return after.substringBefore("\nEOF\n")
      .replace("\$SCREENS_PKG", "acme.screens")
      .replace("\${NAME}", "Profile")
  }

  @Test fun theScaffoldedScreenIngestsWithNoRawCode() {
    val source = template()
    assertFalse("StyledText" in source, "the 0.5 template must not name a 0.4 widget")
    assertFalse("\$" in source, "a shell variable is left in the template")
    val rec = assertNotNull(Recognizer.recognize("acme/screens/profile.kt", source), "no screen recognized")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(0, raws(rec.root).size)
    // Not vacuous: the Text bound to the bindings and the Button (a call on the bindings) were read as widgets.
    val types = ComposeFixtures.widgets(rec.root).map { it.type.substringAfterLast('.').substringBefore('#') }
    assertTrue("Text" in types && "Button" in types && "Column" in types, types.toString())
  }
}
