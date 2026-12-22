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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.widget.Widget
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** A screen with a heading and two text fields; which of them has focus is in [focused]. */
private class FormScreen(private val prefix: String) : Widget<@Composable (Modifier) -> Unit> {
  override var modifier: KeliverModifier = KeliverModifier
  val focused = mutableMapOf<String, Boolean>()
  val requesters = listOf("1", "2").associate { "$prefix$it" to FocusRequester() }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    Column(incoming) {
      BasicText("$prefix heading", Modifier.semantics { heading() })
      for ((name, requester) in requesters) {
        var text by remember { mutableStateOf("") }
        BasicTextField(text, { text = it }, Modifier.size(100.dp, 20.dp).focusRequester(requester).onFocusChanged { focused[name] = it.isFocused })
      }
    }
  }
}

/**
 * NF5 B4e review (docs/nf5-b4/DESIGN.md 4c): an app WITHOUT reveals (`DrawHost(handlesReveals = false)`, a guest that never says
 * `reveal@1`) is what it was. Each step's whole dump (the unmerged semantics tree by [SemanticsOracle], who has focus, and the order
 * Tab walks through the fields) is compared with `no-reveal/baseline.golden`, which was RECORDED from the container as B4b left it
 * (commit 412b84b94, `Retained.kt` before any B4e line), not from this change. B4b's own claim that an ordinary screen is unchanged
 * is its cost test; origin/main has no `reveal` handles to build the rig on.
 */
@OptIn(ExperimentalTestApi::class)
class RevealNoRevealBaselineTest {
  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  private fun golden(name: String, actual: String) {
    val resource = javaClass.getResource("/no-reveal/$name")
    if (resource == null) {
      val file = File("src/jvmTest/resources/no-reveal/$name")
      file.parentFile.mkdirs()
      file.writeText(actual)
      error("recorded ${file.absolutePath}: run again")
    }
    assertEquals(resource.readText(), actual, "what an app without reveals draws, says and focuses changed")
  }

  private fun ComposeUiTest.dump(step: String, screens: Map<String, FormScreen>): String = buildString {
    appendLine("== $step")
    append(SemanticsOracle.describe(onRoot(useUnmergedTree = true).fetchSemanticsNode()))
    appendLine("focused: " + screens.values.flatMap { s -> s.focused.filterValues { it }.keys }.sorted())
  }

  /** Tab from nothing, four times: which field each press reaches, in order (the traversal and what is focusable). */
  private fun ComposeUiTest.tabs(screens: Map<String, FormScreen>): String {
    val seen = mutableListOf<String>()
    repeat(4) {
      onRoot().performKeyInput {
        keyDown(Key.Tab)
        keyUp(Key.Tab)
      }
      frame()
      seen += screens.values.flatMap { s -> s.focused.filterValues { it }.keys }.sorted().toString()
    }
    return "tab order: $seen\n"
  }

  private fun run(declareStates: Boolean): String = buildString {
    runComposeUiTest {
      mainClock.autoAdvance = false
      val host = DrawHost(handlesReveals = false)
      val list = FormScreen("list")
      val detail = FormScreen("detail")
      val screens = mapOf("list" to list, "detail" to detail)
      val box = 200.dp to 100.dp
      val state = if (declareStates) ENTRY_STATE_SHOWN else ENTRY_STATE_UNDECLARED
      host.addEntry("list", state, 1)
      host.content("list", 1, "list", box)
      startHost(host)
      frame(2)
      runOnUiThread { (host.entry("list").content.widgets.single() as ComposeUiExtraContentEpoch).content.insert(1, list) }
      frame(3)
      append(dump("list alone", screens))
      append(tabs(screens))
      runOnUiThread { list.requesters.getValue("list2").requestFocus() }
      frame()
      append(dump("list2 focused", screens))
      // The detail goes on top (the list is retained, hidden): the list's focus is dropped.
      runOnUiThread {
        host.addEntry("detail", if (declareStates) ENTRY_STATE_SHOWN else ENTRY_STATE_UNDECLARED, 1)
        host.content("detail", 1, "detail", box)
        if (declareStates) host.declare("list", ENTRY_STATE_RETAINED, 2)
        (host.entry("detail").content.widgets.single() as ComposeUiExtraContentEpoch).content.insert(1, detail)
      }
      frame(3)
      append(dump("detail on top", screens))
      append(tabs(screens))
      // Back: the detail goes. The list is shown again with no focus, and nothing gives it back.
      runOnUiThread { host.removeEntry("detail") }
      frame(3)
      append(dump("back to the list", screens))
    }
  }

  @Test
  fun anAppWithoutRevealsThatDeclaresNoStateIsWhatItWas() = golden("baseline-undeclared.golden", run(declareStates = false))

  @Test
  fun anAppWithoutRevealsThatDeclaresStatesIsWhatItWas() = golden("baseline-states.golden", run(declareStates = true))
}
