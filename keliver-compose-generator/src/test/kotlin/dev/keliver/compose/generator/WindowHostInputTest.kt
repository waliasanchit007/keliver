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
    val renders = Regex("this@$name\\.\\w+\\.Render(Place)?\\(").findAll(body).count()
    val windowRenders = Regex("this@$name\\.\\w+\\.Render(Place)?\\((this|null), window = true\\)").findAll(body).count()
    return renders > 0 && renders == windowRenders
  }

  @Test fun theOverlayWindowsTheDialogsAndThePopupsObserve() {
    val windows = listOf(
      "ComposeUiGenDialog1",
      "ComposeUiGenPopup1",
      "ComposeUiGenPopup2",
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

  /** The same rule: every window opens through the runtime's one `GeneratedWindow`, which opens none for a screen that is not shown. */
  @Test fun everyWindowOpensThroughGeneratedWindowAndNothingElseDoes() {
    for ((name, body) in renderers) {
      assertEquals(observed(name, body), "      GeneratedWindow(p_windowBack) {\n" in body, "$name: a window opens through GeneratedWindow, and only a window")
    }
    // A tooltip box is no window; the state its tooltip opens by is the runtime's.
    assertTrue("state = rememberWindowTooltipState(state)," in renderers.getValue("ComposeUiGenTooltipBox1"))
  }

  /**
   * U86: `DropdownMenu`'s default `properties` is internal to Compose (`DefaultMenuProperties`, one per platform): not sent, the host's
   * call has no such argument and Compose's own default applies; sent, the call has it.
   */
  @Test fun aMenusUnsentPropertiesAreLeftToCompose() {
    val body = renderers.getValue("ComposeUiGenDropdownMenu1")
    val local = body.lines().single { it.startsWith("      val properties = ") }
    assertFalse("?:" in local, "no default is made up for it: $local")
    val (unsent, sent) = body.substringAfter("      if (properties == null) {\n").split("      } else {\n")
    assertEquals(listOf(1, 1), listOf(unsent, sent).map { Regex("material3\\.DropdownMenu\\(").findAll(it).count() })
    assertFalse("properties =" in unsent, "Compose's own default")
    assertTrue("        properties = properties,\n" in sent, "the app's value")
  }

  /**
   * The same mistake anywhere else: a window's or a picker's default is Compose's own public text, or the host leaves the argument out.
   * A text written by hand in the config stands in for a value Compose may change or have per platform.
   */
  @Test fun noWindowOrPickerHasADefaultWrittenByHand() {
    val configs = File(".").listFiles().orEmpty().filter { it.name == "core.json" || it.name.startsWith("material3-") && !it.name.endsWith(".lock.json") }
    assertTrue(configs.map { it.name }.containsAll(listOf("core.json", "material3-overlays.json", "material3-pickers.json")), "${configs.map { it.name }}")
    val overrides = configs.flatMap { loadConfig(it).defaultOverrides }
      .filter { "onDismissRequest" in it.substringBefore('=') || "Picker" in it.substringBefore('=') }
    assertEquals(listOf("androidx.compose.material3.DropdownMenu", "androidx.compose.material3.ModalBottomSheet"), overrides.map { it.substringBefore('(') })
    val (menu, sheet) = overrides.map { parseDefaultOverride(it.substringAfter('=')) }
    assertTrue(menu.hostOmits, "$menu")
    // The sheet's override is for the guest's text (it has no `ModalBottomSheetDefaults.properties`); the host's is Compose's own, read here.
    val api = ApiReader(System.getProperty("keliver.composeApi").split(File.pathSeparator).map(::File))
    val src = SourceReader(System.getProperty("keliver.composeSources").split(File.pathSeparator).map(::File))
    val compose = api.find(overrides[1].substringBefore('#')).also(src::complete).params.single { it.name == "properties" }.defaultText
    assertEquals("androidx.compose.material3.$compose", sheet.host)
  }

  /** The config's `windows` list is the rule's other half: a declaration without an `onDismissRequest` that is a window anyway. */
  @Test fun aWindowsEntryMakesADeclarationWithoutOnDismissRequestAWindow() {
    val classpath = System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")
    val sources = System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")
    val api = ApiReader(classpath.split(File.pathSeparator).map(::File))
    val src = SourceReader(sources.split(File.pathSeparator).map(::File))
    val config = loadConfig(fixture("rich.json"))
    val spec = config.declarations.single { it.startsWith("androidx.compose.foundation.layout.Column(") }
    fun emitter(configured: Config) = Emitter(configured, plan(configured, listOf(api.find(spec).also(src::complete)), LockBuilder(Lock("g"))))
    fun hostOf(configured: Config): String = emitter(configured).host().second
    fun with(windows: List<String>) = Config(
      config.group, config.schemaPackage, config.schemaName, config.dependencies, config.declarations,
      config.errors, config.typeMessages, config.icons, config.extras, config.animated, config.extraModifiers,
      windows = windows,
    )
    assertFalse("window = true" in hostOf(with(emptyList())), "no onDismissRequest and not listed: no window")
    assertTrue("window = true" in hostOf(with(listOf(spec))), "listed in `windows`: a window")
    // Back inside it (U86): the event, the guest's dispatcher around its slots; back dismisses nothing where there is no `onDismissRequest`.
    val window = emitter(with(listOf(spec)))
    assertTrue("  @Property(1001) val windowBack: (() -> Unit)? = null,\n" in window.schema().second)
    val guest = window.guest().values.joinToString("\n")
    assertTrue("internal.rememberWindowBack(null)\n" in guest && "content = { windowBack.Content { " in guest, guest)
    val column = emitter(with(emptyList()))
    assertFalse("windowBack" in column.schema().second + column.guest().values.joinToString("\n") + column.host().second)
  }

  /** U86: what back does with no handler inside, as each window's guest says it: its own dismissal, unless its properties say no. */
  @Test fun everyWindowOfTheGuestSaysWhatBackDoes() {
    val stubs = File("..").listFiles().orEmpty()
      .filter { it.isDirectory && it.name.endsWith("-compose") }
      .flatMap { File(it, "src/commonMain").walkTopDown().filter { f -> f.isFile && f.name.startsWith("Generated") }.toList() }
      .joinToString("\n") { it.readText() }
    val dismissals = Regex("rememberWindowBack\\((.*)\\)\n").findAll(stubs).map { it.groupValues[1] }.groupingBy { it }.eachCount()
    val unless = "if (properties.dismissOnBackPress) onDismissRequest else null"
    // The two Popups and DropdownMenu: a popup that is not focusable leaves back to the screen.
    val ofAPopup = "if (properties.focusable && properties.dismissOnBackPress) onDismissRequest else null"
    // ModalBottomSheet, whose properties have a name of their own for it (design §58).
    val ofASheet = "if (properties.shouldDismissOnBackPress) onDismissRequest else null"
    assertEquals(mapOf(unless to 5, ofAPopup to 3, ofASheet to 1, "onDismissRequest" to 1), dismissals)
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
