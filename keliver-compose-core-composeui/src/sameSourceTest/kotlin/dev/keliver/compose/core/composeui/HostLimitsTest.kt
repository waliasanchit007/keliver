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
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.text.TextStyle
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * What a faulty or taken-over guest can send, on every host this source set runs on (the JVM and the iOS simulator): it may end
 * its own screen, never the app.
 */
@OptIn(ExperimentalTestApi::class)
class HostLimitsTest {
  /**
   * What no guest API refuses and the UI thread would recurse through once per element: 5,000 nested boxes, one box with 100,000
   * paddings, and 500 nested boxes with 64 paddings each. The host refuses the change that makes a path too heavy (an ordinary
   * exception, which ends the guest's session in Treehouse), and what it took before that still composes, measures and draws
   * without overflowing the UI thread's stack.
   */
  @Test fun deepTreesAndLongModifierChainsAreRefusedAndWhatCameBeforeDraws() {
    for ((depth, perNode) in listOf(5_000 to 0, 0 to 100_000, 500 to 64)) {
      val refused = DeepModifiers.draw(depth, perNode)
      assertTrue(
        refused is IllegalArgumentException && "past this host's limit of" in refused.message.orEmpty(),
        "$depth boxes with $perNode paddings each: refused with $refused",
      )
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
