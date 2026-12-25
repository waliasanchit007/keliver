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
package dev.keliver.compose.core.composeui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `released/released-strings.jsonl` is append-only from the freeze on. At each freeze a copy of it is made beside it
 * (`released-strings-0.5.0.jsonl`, RELEASING.md), as the locks are copied into the generator's `product-*` folders: every
 * line of every copy must still be in the current file, byte for byte. [ReleasedStringsTest] then decodes it, so an old
 * string keeps its old value. A copy is never edited.
 */
class ReleasedStringsAppendOnlyTest {
  private val released = File("src/jvmTest/resources/released")

  /** The lines of [copy] that [current] no longer holds unchanged. */
  private fun changedOrRemoved(copy: String, current: String): List<String> {
    val now = releasedLines(current).toSet()
    return releasedLines(copy).filterNot { it in now }
  }

  @Test
  fun noReleasedLineIsChangedOrRemoved() {
    val current = File(released, "released-strings.jsonl").readText()
    val copies = released.listFiles { f -> f.name.startsWith("released-strings-") && f.name.endsWith(".jsonl") }
      .orEmpty()
      .sortedBy { it.name }
    for (copy in copies) {
      assertEquals(emptyList(), changedOrRemoved(copy.readText(), current), "changed or removed since ${copy.name}")
    }
  }

  /** The copy is part of the freeze: once any 0.5.0 lock is frozen, the strings' copy must be there too. */
  @Test
  fun aFreezeCopiesTheStringsToo() {
    val frozen = File("../keliver-compose-generator/src/test/resources/product-0.5.0")
      .listFiles { f -> f.name.endsWith(".lock.json") }.orEmpty()
    if (frozen.isEmpty()) return
    assertTrue(
      File(released, "released-strings-0.5.0.jsonl").isFile,
      "0.5.0 is frozen: copy released-strings.jsonl to released-strings-0.5.0.jsonl (RELEASING.md)",
    )
  }

  @Test
  fun theComparisonSeesAChangeAndARemovalButNotAnAddition() {
    val copy = "a\nb\n"
    assertEquals(emptyList(), changedOrRemoved(copy, "a\nb\nc\n"))
    assertEquals(listOf("b"), changedOrRemoved(copy, "a\nB\n"))
    assertEquals(listOf("a"), changedOrRemoved(copy, "b\n"))
  }
}
