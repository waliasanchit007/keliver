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
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.FlowRow
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.layout.aspectRatio
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

/** Numbers out of range, which a bundle can send: the host clamps or ignores them, and never throws. */
@OptIn(ExperimentalTestApi::class)
class OutOfRangeValuesTest {
  private val cases: List<Pair<String, @Composable () -> Unit>> = listOf(
    "a corner over 100 percent" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape(150))) },
    "a negative corner percent" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape(-5))) },
    "a negative corner size" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape((-4).dp))) },
    "a negative padding" to { Box(Modifier.padding((-4).dp).size(40.dp)) },
    "a NaN padding" to { Box(Modifier.padding(Float.NaN.dp).size(40.dp)) },
    "a negative content padding" to { LazyColumn(contentPadding = PaddingValues((-4).dp)) { item { Text("a") } } },
    "no items in a flow row" to { FlowRow(maxItemsInEachRow = 0) { Text("a") } },
    "a zero weight" to { Row { Box(Modifier.weight(0f).size(4.dp)) } },
    "a negative weight" to { Row { Box(Modifier.weight(-1f).size(4.dp)) } },
    // NaN and infinity as a plain Float do not cross the wire: the guest's encoder refuses them.
    "a zero aspect ratio" to { Box(Modifier.aspectRatio(0f)) },
    "a huge fraction" to { Box(Modifier.fillMaxWidth(1e30f).height(4.dp)) },
    "a negative size" to { Box(Modifier.size((-4).dp)) },
    "a NaN size" to { Box(Modifier.width(Float.NaN.dp).height(4.dp)) },
    "a huge size" to { Box(Modifier.size(1e30f.dp)) },
    "a negative border" to { Box(Modifier.size(40.dp).border((-1).dp, Color.Red)) },
    "a negative spacing" to { Column(verticalArrangement = Arrangement.spacedBy((-100).dp)) { Text("a") } },
    "zero maxLines" to { Text("a", maxLines = 0) },
    "negative minLines" to { Text("a", minLines = -1) },
    "minLines over maxLines" to { Text("a", minLines = 3, maxLines = 1) },
    "negative steps" to { Slider(value = 0.5f, onValueChange = {}, steps = -1) },
  )

  @Test fun noNumberThrowsInTheHost() {
    val thrown = mutableListOf<String>()
    val sink = GeneratedMismatches.sink
    GeneratedMismatches.sink = {}
    try {
      for ((name, content) in cases) {
        try {
          runComposeUiTest {
            val host = guestOnHost { content() }
            try {
              setContent { MaterialTheme { host.root.Render(null) } }
              repeat(3) {
                waitForIdle()
                host.pump()
              }
              waitForIdle()
            } finally {
              host.close()
            }
          }
        } catch (e: Throwable) {
          thrown += "$name: ${e::class.simpleName}: ${e.message?.take(100)}"
        }
      }
    } finally {
      GeneratedMismatches.sink = sink
      GeneratedMismatches.reset()
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} of ${cases.size} throw:\n" + thrown.joinToString("\n"))
  }
}
