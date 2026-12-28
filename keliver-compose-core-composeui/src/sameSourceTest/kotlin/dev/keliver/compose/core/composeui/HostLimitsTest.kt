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

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.unit.dp
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.Create
import dev.keliver.protocol.Id
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What a faulty or taken-over guest can send, on every host this source set runs on (the JVM and the iOS simulator): it may end
 * its own screen, never the app.
 */
@OptIn(ExperimentalTestApi::class)
class HostLimitsTest {
  /**
   * 5,000 nested boxes, which no guest API refuses: the host refuses the change that nests deeper than its limit (an ordinary
   * exception, which ends the guest's session in Treehouse), and what it took before that still draws without overflowing the
   * UI thread's stack.
   */
  @Test fun fiveThousandNestedBoxesAreRefusedAndWhatCameBeforeDraws() = runComposeUiTest {
    val host = guestOnHost { Box { Box(Modifier.size(1.dp)) } }
    try {
      // The guest's own first batch names Box's widget tag and its children tag: the outer box takes the inner one.
      val first = Json.decodeFromString(ListSerializer(Change.serializer()), host.wire.first())
      val boxes = first.filterIsInstance<Create>()
      val inner = first.filterIsInstance<ChildrenChange.Add>().first { add -> boxes.any { it.id == add.id } }
      var parent = inner.childId
      val deep = ArrayList<Change>()
      for (i in 1..5_000) {
        val id = Id(1_000_000 + i)
        deep += Create(id, boxes.first().tag)
        deep += ChildrenChange.Add(parent, inner.tag, id, 0)
        parent = id
      }
      val refused = runCatching { host.applyRaw(deep) }.exceptionOrNull()
      assertTrue(refused is IllegalArgumentException, "refused with $refused")
      setContent { MaterialTheme { host.root.Render(null) } }
      waitForIdle()
    } finally {
      host.close()
    }
  }

  /** A text style's font features are the guest's text: whatever their form, the text draws (Skia parses them on iOS). */
  @Test fun fontFeatureSettingsOfAnyFormDraw() {
    val thrown = mutableListOf<String>()
    val sink = GeneratedMismatches.sink
    GeneratedMismatches.sink = {}
    try {
      for (settings in listOf("???", "liga", "\"lig\"", "\"liga\" on", "'liga' 0", "\"LIGA\"", "\"liga\" 99999999999", "normal", "\"liga\", \"kern\" off", ",", "")) {
        try {
          runComposeUiTest {
            val host = guestOnHost { Text("ffi", style = TextStyle(fontFeatureSettings = settings)) }
            try {
              setContent { MaterialTheme { host.root.Render(null) } }
              waitForIdle()
            } finally {
              host.close()
            }
          }
        } catch (e: Throwable) {
          thrown += "'$settings': ${e::class.simpleName}: ${e.message?.take(100)}"
        }
      }
    } finally {
      GeneratedMismatches.sink = sink
      GeneratedMismatches.reset()
    }
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
  }
}
