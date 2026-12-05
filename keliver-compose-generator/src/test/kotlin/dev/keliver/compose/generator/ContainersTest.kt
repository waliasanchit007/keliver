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
 * MS4-18 slice 2, design §32: what core's containers (drawers, snackbar, swipe to dismiss, pull to refresh, Scaffold) needed of the
 * generator. Read from the checked-in generated files (checkComposeApi keeps them fresh).
 */
class ContainersTest {
  private val guest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/Generated.kt").readText()
  private val layoutGuest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/foundation/layout/Generated.kt").readText()
  private val pullGuest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/pulltorefresh/Generated.kt").readText()

  /** The text of the generated overload of [name] that has [marker], up to its body. */
  private fun signature(source: String, name: String, marker: String): String =
    source.split("public fun $name(\n").drop(1).map { it.substringBefore(") {").substringBefore("): Unit =") }.first { marker in it }

  /** A parameter whose default names an internal design token (`NavigationDrawerTokens.ActiveIndicatorShape.value`) is the host's. */
  @Test fun aParameterWhoseDefaultNamesAnInternalTokenIsLeftToTheHost() {
    val main = signature(guest, "NavigationDrawerItem", "badge:")
    assertFalse("shape" in main, "the main overload leaves `shape` to the host:\n$main")
    assertFalse("Tokens" in main, main)
    assertFalse("= NavigationDrawerTokens" in guest, "no default naming the internal token object reaches the guest (the error overload's message may name it)")
    val explicit = signature(guest, "NavigationDrawerItem", "interactionSource")
    assertTrue("shape: dev.keliver.compose.ui.graphics.Shape = TODO(\"unreachable\")" in explicit, "passing a shape is the error overload:\n$explicit")
  }

  /** A bare call of a member imported from a `*Defaults` object is classified like the qualified one: the indicator's default is the host's. */
  @Test fun aSlotDefaultThatCallsAnImportedDefaultsMemberIsLeftToTheHost() {
    val main = pullGuest.substringAfter("public fun PullToRefreshBox(\n").substringBefore(") {")
    assertFalse("indicator" in main, main)
    assertFalse("import dev.keliver.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator" in pullGuest, "no import of a guest object that does not exist")
    assertTrue("'indicator': its default: `PullToRefreshDefaults.Indicator`: it is a composable that draws, not a value" in pullGuest)
  }

  /** A type the guest declares for real (a remote object's value enum, a generated scope) gets no placeholder beside it. */
  @Test fun noPlaceholderIsWrittenBesideARealDeclaration() {
    assertEquals(1, Regex("""\benum class SwipeToDismissBoxValue\b""").findAll(File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedRemote.kt").readText()).count())
    assertFalse("Placeholder: Compose's `SwipeToDismissBoxValue`" in guest)
    assertEquals(1, Regex("""public interface BoxScope\b""").findAll(layoutGuest).count())
    assertFalse("Placeholder: Compose's `BoxScope`" in layoutGuest)
  }

  /** `Scaffold` takes its FAB position: `FabPosition` is a call record of the values lock, aliased into the widget API. */
  @Test fun scaffoldTakesItsFabPosition() {
    val main = signature(guest, "Scaffold", "snackbarHost:")
    assertTrue("floatingActionButtonPosition: dev.keliver.compose.material3.FabPosition = FabPosition.End" in main, main)
    val aliases = File("../keliver-compose-calls/src/commonMain/kotlin/dev/keliver/compose/material3").walk().filter { it.isFile }.joinToString { it.readText() }
    assertTrue("typealias FabPosition" in aliases, "the widget API's FabPosition is the recorded mirror")
  }

  /**
   * A wire entry in the lock says "this parameter is sent from this level": the schema must have a property, event or children
   * with that tag, or a frozen lock would claim a parameter that no host implements (rv-403 M1: NavigationDrawerItem.shape and
   * PullToRefreshBox.indicator were once recorded by a generator run before the token and Defaults fixes).
   */
  @Test fun everyWireParameterInTheCoreLockHasASchemaTag() {
    val lock = kotlinx.serialization.json.Json.parseToJsonElement(File("core.lock.json").readText()).let { it as kotlinx.serialization.json.JsonObject }
    val widgets = lock["widgets"] as kotlinx.serialization.json.JsonObject
    val xml = File("../keliver-compose-core-schema/keliver-api.xml").readText()
    val tagsByWidget = Regex("""<widget tag="(\d+)"[^>]*>(.*?)</widget>""", RegexOption.DOT_MATCHES_ALL).findAll(xml).associate { m ->
      m.groupValues[1].toInt() to Regex("""<(?:property|event|children) tag="(\d+)"""").findAll(m.groupValues[2]).map { it.groupValues[1].toInt() }.toSet()
    }
    val problems = mutableListOf<String>()
    for ((signature, entry) in widgets) {
      entry as kotlinx.serialization.json.JsonObject
      val tag = (entry["tag"] as kotlinx.serialization.json.JsonPrimitive).content.toInt()
      val params = entry["params"] as kotlinx.serialization.json.JsonObject
      val wire = entry["wire"] as? kotlinx.serialization.json.JsonObject ?: continue
      val schema = tagsByWidget[tag] ?: continue // a hidden predecessor's tag is not in the current schema's widget list
      for (name in wire.keys) {
        val id = (params[name] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toInt()
        if (id == null || id !in schema) problems += "${signature.substringBefore('(')} (tag $tag): wire parameter '$name' has no schema tag"
      }
    }
    // Found by this guard (rv-403): five older wire entries (a `border` parameter of the chips and OutlinedIconToggleButton) have no schema
    // tag under that name (a BorderStroke is sent as its parts). They predate this slice and are frozen in the lock; a follow-up decides
    // whether the lock entries are an artefact of the name or a real mismatch. The list is exact: a new mismatch fails, and so does a fixed one.
    val knownOlder = listOf("AssistChip" to 56, "FilterChip" to 58, "InputChip" to 60, "OutlinedIconToggleButton" to 55, "SuggestionChip" to 61)
      .map { (name, tag) -> "androidx.compose.material3/$name (tag $tag): wire parameter 'border' has no schema tag" }
    assertEquals(knownOlder, problems)
  }

  /** The widgets this slice adds are in core's lock, and the states they drive are driven by them. */
  @Test fun theContainersAreGenerated() {
    val lock = File("core.lock.json").readText()
    for (widget in listOf("ModalNavigationDrawer", "DismissibleNavigationDrawer", "PermanentNavigationDrawer", "ModalDrawerSheet", "DismissibleDrawerSheet", "PermanentDrawerSheet", "NavigationDrawerItem", "SnackbarHost", "Snackbar", "SwipeToDismissBox")) {
      assertTrue("\"androidx.compose.material3/$widget(" in lock, "$widget is in core.lock.json")
    }
    assertTrue("\"androidx.compose.material3.pulltorefresh/PullToRefreshBox(" in lock)
    val report = File("corpus.core.report.md").readText()
    for (state in listOf("DrawerState", "SwipeToDismissBoxState", "PullToRefreshState")) {
      assertTrue(Regex("""\| `$state` \| remote object \| full \|""").containsMatchIn(report), "$state is sampled as the state of its widget")
    }
  }
}
