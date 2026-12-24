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

// MS4-34: the worked screen of the agent guide (docs/AGENT_GUIDE.md). keliver-compose-generator's
// llms.json names this file, and the guide embeds the text between the region markers verbatim, so the
// example is compiled here with the generated guest API and cannot name something that does not exist.
// region keliver-agent-guide-screen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.safeDrawingPadding
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** Everything the screen shows and can do: the Presenter implements it, the Screen only draws it. */
interface TapBindings {
  val label: String
  val count: Int
  fun rename(newLabel: String)
  fun tap()
}

/** The Presenter owns the state and hands the Screen its bindings. */
@Suppress("ktlint:compose:naming-check")
@Composable
fun TapPresenter(): TapBindings {
  var currentLabel by remember { mutableStateOf("Taps") }
  var taps by remember { mutableIntStateOf(0) }
  return object : TapBindings {
    override val label: String = currentLabel
    override val count: Int = taps
    override fun rename(newLabel: String) {
      currentLabel = newLabel
    }
    override fun tap() {
      taps++
    }
  }
}

/** The Screen only draws its bindings, with Compose's own widgets and modifiers; an event is a call on them. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TapScreen(b: TapBindings) {
  Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("${b.label}: ${b.count}")
    TextField(
      value = b.label,
      onValueChange = b::rename,
      label = { Text("Label") },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { b.tap() }) { Text("Tap") }
  }
}

/** What the guest's `TreehouseUi.Show()` calls: the Presenter's bindings go to the Screen. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TapRoot() {
  TapScreen(TapPresenter())
}
// endregion

class AgentGuideScreenTest {
  @Test fun theBindingsAreCallsOnThePresenter() {
    var calls = 0
    val b = object : TapBindings {
      override val label = "Taps"
      override val count = 0
      override fun rename(newLabel: String) {
        calls += newLabel.length
      }
      override fun tap() {
        calls++
      }
    }
    b.tap()
    b.rename("ab")
    assertEquals(3, calls)
  }
}
