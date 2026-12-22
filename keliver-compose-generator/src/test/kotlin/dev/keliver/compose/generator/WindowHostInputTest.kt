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
package dev.keliver.compose.generator

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NF5 B3b follow-up: a window (a renderer of a declaration with an `onDismissRequest`) puts the host's touch observer on its content,
 * from the ONE rule in `Emit.isWindow`, and nothing else does. Read from the checked-in host files of every group (the staleness guard
 * keeps them equal to the generator's output), so a new overlay in a schema that did not get the observer fails HERE.
 */
class WindowHostInputTest {
  private val hostFiles = File("..").listFiles().orEmpty()
    .filter { it.isDirectory && it.name.endsWith("-composeui") }
    .flatMap { module ->
      File(module, "src/commonMain").walkTopDown().filter { it.isFile && it.name == "Generated.kt" && "/composeui/" in it.path }.toList()
    }

  /** `ComposeUiGenXxx1` to its class body, over every group's host file. */
  private val renderers: Map<String, String> = hostFiles.flatMap { f ->
    val text = f.readText()
    Regex("(?m)^internal class (ComposeUiGen\\w+) ").findAll(text).map { m ->
      val end = text.indexOf("\n}\n", m.range.first)
      m.groupValues[1] to text.substring(m.range.first, end)
    }.toList()
  }.toMap()

  /** Every slot of the renderer is rendered `Render(scope, window = true)`: the children of a window observe the host's input. */
  private fun observed(name: String, body: String): Boolean {
    val renders = Regex("this@$name\\.\\w+\\.Render\\(").findAll(body).count()
    val windowRenders = Regex("this@$name\\.\\w+\\.Render\\((this|null), window = true\\)").findAll(body).count()
    return renders > 0 && renders == windowRenders
  }

  @Test fun theFiveOverlayWindowsAndTheTwoPickerDialogsObserve() {
    val windows = listOf(
      "ComposeUiGenModalBottomSheet1",
      "ComposeUiGenAlertDialog1",
      "ComposeUiGenBasicAlertDialog1",
      "ComposeUiGenDropdownMenu1",
      "ComposeUiGenExposedDropdownMenuBoxScopeExposedDropdownMenu1",
      "ComposeUiGenDatePickerDialog1",
      "ComposeUiGenTimePickerDialog1",
    )
    for (w in windows) {
      val body = renderers[w] ?: error("$w is not in a generated host file")
      assertTrue(observed(w, body), "$w observes the host's input")
    }
  }

  /** The rule, not a list: every renderer with an `onDismissRequest` observes, except what the config names; no other renderer does. */
  @Test fun everyWindowObservesAndNothingElseDoes() {
    assertTrue(renderers.size > 100, "the generated host files were found (${renderers.size} renderers)")
    val notWindows = loadConfig(File("material3-overlays.json")).notWindows
    assertEquals(listOf("androidx.compose.material3.TooltipBox"), notWindows.map { it.substringBefore('(') })
    for ((name, body) in renderers) {
      val window = "p_onDismissRequest" in body && name != "ComposeUiGenTooltipBox1"
      assertEquals(window, observed(name, body), "$name: ${if (window) "a window must observe the host's input" else "a non-window must not"}")
    }
  }

  /** The window's own modifier is untouched (no node of ours on it: Material's offset of a sheet puts it outside its content); a tooltip's slots stay plain. */
  @Test fun theModifierIsUntouchedAndATooltipIsPlain() {
    val body = renderers.getValue("ComposeUiGenDropdownMenu1")
    assertTrue("modifier = incoming.applyGenerated(modifier, this@ComposeUiGenDropdownMenu1)," in body)
    assertFalse("observeHostInput" in body)
    assertFalse("window = true" in renderers.getValue("ComposeUiGenTooltipBox1"))
    assertFalse("window = true" in renderers.getValue("ComposeUiGenExposedDropdownMenuBox1"), "the box is no window: its menu is")
  }
}
