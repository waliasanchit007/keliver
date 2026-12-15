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
import androidx.compose.runtime.LaunchedEffect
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
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/** Everything the screen shows. */
data class TapModel(val label: String, val count: Int)

/** Everything the user can do. */
sealed interface TapEvent {
  data object Tap : TapEvent
  data class Rename(val label: String) : TapEvent
}

/** The Presenter owns the state: events in, a Model out. */
@Suppress("ktlint:compose:naming-check")
@Composable
fun TapPresenter(events: Flow<TapEvent>): TapModel {
  var label by remember { mutableStateOf("Taps") }
  var count by remember { mutableIntStateOf(0) }
  LaunchedEffect(Unit) {
    events.collect { event ->
      when (event) {
        TapEvent.Tap -> count++
        is TapEvent.Rename -> label = event.label
      }
    }
  }
  return TapModel(label, count)
}

/** The Screen only draws the Model, with Compose's own widgets and modifiers. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TapScreen(model: TapModel, onEvent: (TapEvent) -> Unit) {
  Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("${model.label}: ${model.count}")
    TextField(
      value = model.label,
      onValueChange = { onEvent(TapEvent.Rename(it)) },
      label = { Text("Label") },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { onEvent(TapEvent.Tap) }) { Text("Tap") }
  }
}

/** What the guest's `TreehouseUi.Show()` calls: the events flow joins the Presenter and the Screen. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TapRoot() {
  val events = remember { MutableSharedFlow<TapEvent>(extraBufferCapacity = 16) }
  TapScreen(TapPresenter(events)) { events.tryEmit(it) }
}
// endregion

class AgentGuideScreenTest {
  @Test fun theModelAndTheEventsAreValues() {
    assertEquals(TapModel("Taps", 0), TapModel("Taps", 0))
    assertEquals(TapEvent.Rename("a"), TapEvent.Rename("a"))
  }
}
