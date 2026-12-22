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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * NF5 B4d: what the editor does with a shell's own back button, `IconButton(onClick = { … }, modifier = Modifier.revealBack())`.
 * As `revealsPrepared` (RevealsPreparedIngestTest), `revealBack` is keliver-nav's and not a catalog modifier: the editor REFUSES it
 * with a reason and keeps the source as written, never drops or guesses it. Pinned, so that a catalog change that starts to read it
 * is a decision.
 */
class RevealBackIngestTest {
  private val source = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.material3.IconButton
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.nav.core.revealBack

    @Composable
    fun S(b: SBindings) {
      IconButton(onClick = { b.back() }, modifier = Modifier.revealBack()) { Text("back") }
    }

    interface SBindings {
      fun back()
    }
  """.trimIndent() + "\n"

  @Test fun aButtonMarkedRevealBackIsRefusedWithAReasonAndItsSourceIsKept() {
    val rec = assertNotNull(Recognizer.recognize("app/screens/S.kt", source))
    assertEquals(listOf("`IconButton(…)`: `modifier`: `.revealBack(…)` is not a generated modifier"), rec.rawReasons)
    val raw = raws(rec.root).single()
    assertTrue("revealBack()" in raw.text, "RawCode keeps the button's source as written")
  }
}
