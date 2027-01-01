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
import kotlin.test.assertTrue

/** Design §51, "Places": a value that was read further out says how many places it crossed, so guest and host must count the same slots. */
class PlacesEmitTest {
  private val unit = TypeRef("kotlin.Unit")

  /** Nearly every `Text` names no style, so its stub looks up neither the place nor the style of it. */
  @Test fun aStylesDefaultIsAConstantThatMeansTheWidgetsOwnPlace() {
    val style = ParamInfo("style", TypeRef("androidx.compose.ui.text.TextStyle"), hasDefault = true, defaultText = "LocalTextStyle.current")
    val (guest, _) = emit("androidx.compose.material3", sharedRuntime = true, style)
    assertTrue("style: dev.keliver.compose.ui.text.TextStyle = dev.keliver.compose.wire.LocalTextStyleHere," in guest, guest)
    assertTrue("style = if (style.isLocalTextStyle(here)) null else style.atThisPlace(here)," in guest, guest)
    assertTrue("LocalTextStyle.current" !in guest && "default_style" !in guest, guest)
    // Without places the reference is one constant already.
    val (own, _) = emit("androidx.compose.material3", sharedRuntime = false, style)
    assertTrue("val default_style = LocalTextStyle.current" in own, own)
  }

  /**
   * §61: nearly every `Text` carries nothing in its style, so the stub makes nothing for it: the base a carried value would need is the
   * constant null. The editor's canvas, which cannot read the value, says so where a document has one.
   */
  @Test fun aCarriedParameterCostsATextWithoutItNothing() {
    val style = ParamInfo("style", TypeRef("androidx.compose.ui.text.TextStyle"), hasDefault = true, defaultText = "LocalTextStyle.current")
    val autoSize = ParamInfo("autoSize", TypeRef("androidx.compose.foundation.text.TextAutoSize", nullable = true), hasDefault = true, defaultText = "null")
    TypeMap.carriedParams += "androidx.compose.material3.Probe(tint,content)#autoSize"
    try {
      val e = emitter("androidx.compose.material3", sharedRuntime = true, style, autoSize)
      val guest = e.guest().values.joinToString("\n")
      val sent = "if (style.isLocalTextStyle(here)) null else style.atThisPlace(here)"
      assertTrue("style = dev.keliver.compose.internal.carryAutoSize($sent, autoSize, null, here)," in guest, guest)
      assertTrue("a.notDrawn(\"autoSize\")" in e.editorRender("p").second)
    } finally {
      TypeMap.carriedParams.clear()
    }
  }

  private fun emit(pkg: String, sharedRuntime: Boolean, vararg more: ParamInfo): Pair<String, String> {
    val e = emitter(pkg, sharedRuntime, *more)
    return e.guest().values.joinToString("\n") to e.host().second
  }

  private fun emitter(pkg: String, sharedRuntime: Boolean, vararg more: ParamInfo): Emitter {
    val config = Config("g", "dev.example.schema", "S", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(), sharedRuntime = sharedRuntime)
    val content = ParamInfo("content", TypeRef("kotlin.Function0", false, listOf(unit), true, null), hasDefault = false, defaultText = null)
    val tint = ParamInfo("tint", TypeRef("androidx.compose.ui.graphics.Color"), hasDefault = false, defaultText = null)
    val probe = DeclInfo("$pkg.Probe(tint,content)", pkg, "Probe", null, null, listOf(tint, content) + more, unit, false).also {
      it.isComposable = true
      it.imports = mapOf("LocalTextStyle" to "androidx.compose.material3.LocalTextStyle")
    }
    val plans = plan(config, listOf(probe), LockBuilder(Lock("g")))
    assertTrue(plans.single() is Plan.Generated, "generated: " + (plans.single() as? Plan.ErrorStub)?.message)
    return Emitter(config, plans)
  }

  @Test fun aLibrarysSlotIsAPlaceOnBothSides() {
    val (guest, host) = emit("androidx.compose.material3", sharedRuntime = true)
    assertTrue("content = dev.keliver.compose.wire.placeSlot(\"Probe.content\", content) { f -> f() }," in guest, guest)
    assertTrue("tint = tint.atThisPlace(here)," in guest, guest)
    assertTrue("  val here = androidx.compose.runtime.currentComposer\n  GenProbe" in guest, guest)
    assertTrue("content = { this@ComposeUiGenProbe1.content.RenderPlace(null, window = false) }," in host, host)
    // Another library's slot has its whole name, so it is never taken for a material3 slot whose text style is known.
    val (other, _) = emit("dev.example.widgets", sharedRuntime = true)
    assertTrue("placeSlot(\"dev.example.widgets.Probe.content\", content)" in other, other)
  }

  @Test fun aSlotOfComposesOwnLayoutsIsNone() {
    val (guest, host) = emit("androidx.compose.foundation.layout", sharedRuntime = true)
    assertTrue("content = { content() }," in guest, guest)
    assertTrue("tint = tint.atThisPlace(here)," in guest, guest)
    assertTrue("  val here = androidx.compose.runtime.currentComposer\n  GenProbe" in guest, guest)
    assertTrue("content = { this@ComposeUiGenProbe1.content.Render(null) }," in host, host)
  }

  @Test fun aGroupOfItsOwnRuntimeHasNoPlaces() {
    val (guest, host) = emit("androidx.compose.material3", sharedRuntime = false)
    assertTrue("placeSlot" !in guest && "atThisPlace" !in guest, guest)
    assertTrue("RenderPlace" !in host, host)
  }

  /** The checked-in groups: a slot that only one side counts would give every value read outside it the colour of another slot. */
  @Test fun guestAndHostCountTheSameSlots() {
    val groups = listOf("keliver-compose-core", "keliver-compose-material3-overlays", "keliver-compose-material3-pickers", "keliver-compose-coil")
    val counted = groups.associateWith { group ->
      val guest = generated("$group-compose").flatMap { Regex("placeSlot(?:In)?\\(\"[A-Za-z0-9.]*\\.([A-Za-z0-9]+)\"").findAll(it).map { m -> m.groupValues[1] }.toList() }
      // Distinct by renderer: a renderer that draws a slot in one of two branches (TooltipBox) names it twice.
      val host = generated("$group-composeui").flatMap { Regex("this@(\\w+)\\.(\\w+)\\.RenderPlace\\(").findAll(it).map { m -> m.groupValues[1] to m.groupValues[2] }.toList() }
        .distinct().map { it.second }
      assertEquals(guest.sorted(), host.sorted(), group)
      guest.size
    }
    assertTrue(counted.getValue("keliver-compose-core") > 150, counted.toString())
  }

  /**
   * Which slots are places is part of the wire: a bundle's `"up": 2` counts them, on hosts built months before or after it. So
   * `place-slots.txt` says it for every slot of the checked-in groups (`<group> <widget and overload>.<slot> place` or `none`).
   */
  @Test fun aSlotNeverStartsOrStopsBeingAPlace() {
    val now = listOf("core", "material3-overlays", "material3-pickers", "coil").flatMap { group ->
      generated("keliver-compose-$group-composeui").flatMap { file ->
        Regex("this@ComposeUiGen(\\w+)\\.(\\w+)\\.Render(Place)?\\(").findAll(file).map { m ->
          val (widget, slot, place) = m.destructured
          "$group $widget.$slot ${if (place.isEmpty()) "none" else "place"}"
        }.toList()
      }
    }.distinct().sorted()
    File("build/place-slots.txt").writeText(now.joinToString("\n", postfix = "\n"))
    val recorded = File("place-slots.txt").readLines()
    val lost = recorded - now.toSet()
    assertEquals(
      emptyList(),
      lost,
      "these slots changed: a colour or text style read outside such a slot is another one on every host, or for every bundle, built before " +
        "(docs/COMPATIBILITY_RULES.md, \"JSON inside values\"). Do not edit a line of place-slots.txt after 0.5.0",
    )
    assertEquals(emptyList(), now - recorded.toSet(), "a new widget's slots: add these lines to place-slots.txt (build/place-slots.txt is the whole file)")
  }

  private fun generated(module: String): List<String> {
    val files = File("../$module/src/commonMain").walk().filter { it.name.startsWith("Generated") && it.extension == "kt" }.map { it.readText() }.toList()
    assertTrue(files.isNotEmpty(), "../$module/src/commonMain has no generated file")
    return files
  }
}
