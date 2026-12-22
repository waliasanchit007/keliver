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
 * NF5 B4c: what the editor does with `Row(Modifier.clickable { … }.revealsPrepared(OrderKind)) { … }`. `revealsPrepared` is
 * keliver-nav's, not a catalog modifier, so the editor cannot show it as a property: it must REFUSE it with a reason and leave the source
 * as written (RawCode keeps the bytes), never drop it or guess. Pinned here, so a catalog change that starts to read it, or a
 * recognizer change that loses it, is a decision.
 */
class RevealsPreparedIngestTest {
  private val source = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.clickable
    import dev.keliver.compose.foundation.layout.Row
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.nav.core.revealsPrepared

    @Composable
    fun S(b: SBindings) {
      Row(Modifier.clickable { b.open() }.revealsPrepared(OrderKind)) { Text("row") }
    }

    interface SBindings {
      fun open()
    }
  """.trimIndent() + "\n"

  @Test fun aRowMarkedRevealsPreparedIsRefusedWithAReasonAndItsSourceIsKept() {
    val rec = assertNotNull(Recognizer.recognize("app/screens/S.kt", source))
    // The reason, and the node that keeps the row's bytes: the WHOLE row is RawCode (a row the editor cannot write back is not
    // edited), so a screen's marked rows cost their visual editing until the editor reads the marker (see the PR: costed).
    assertEquals(listOf("`Row(…)`: `modifier`: `.revealsPrepared(…)` is not a generated modifier"), rec.rawReasons)
    val raw = raws(rec.root).single()
    assertTrue("revealsPrepared(OrderKind)" in raw.text, "RawCode keeps the row's source as written")
  }
}
