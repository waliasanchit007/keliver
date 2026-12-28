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

  /**
   * A design-token default (`NavigationDrawerTokens.ActiveIndicatorShape.value`) is the host's unless the config lists it in
   * `themeTokenDefaults` (§32): then it is written as the public theme value it stands for, so the parameter crosses.
   */
  @Test fun aListedDesignTokenDefaultCrossesAsAThemeValue() {
    val main = signature(guest, "NavigationDrawerItem", "badge:")
    assertTrue("shape: dev.keliver.compose.ui.graphics.Shape = CircleShape" in main, main)
    assertTrue("colors: dev.keliver.compose.material3.NavigationDrawerItemColors = NavigationDrawerItemDefaults.colors()" in main, main)
    assertFalse("= NavigationDrawerTokens" in guest, "no default naming the internal token object reaches the guest")
    val values = File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedDefaults.kt").readText()
    val colors = values.substringAfter("public object NavigationDrawerItemDefaults {").substringBefore("public object NavigationRailDefaults")
    assertTrue("selectedContainerColor: dev.keliver.compose.ui.graphics.Color = MaterialTheme.colorScheme.secondaryContainer" in colors, colors)
    assertFalse("UnsupportedOperationException" in colors, "the factory is no error stub any more")
    val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()
    assertTrue("MaterialTheme.colorScheme.secondaryContainer" in host)
  }

  /** An event whose argument is a configured enum (`eventEnums`) crosses as the entry's name and is read back by the guest's copy. */
  @Test fun anEnumEventCrossesByName() {
    val main = signature(guest, "SwipeToDismissBox", "gesturesEnabled")
    assertTrue("onDismiss: (dev.keliver.compose.material3.SwipeToDismissBoxValue) -> kotlin.Unit = {}" in main, main)
    assertTrue("onDismiss = { name -> dev.keliver.compose.material3.SwipeToDismissBoxValue.entries.firstOrNull { it.name == name }?.let(onDismiss) }" in guest)
    assertTrue("override fun onDismiss(onDismiss: ((kotlin.String) -> Unit)?)" in File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText())
    assertFalse("is an event that carries a value only the host has" in guest.substringAfter("public fun SwipeToDismissBox(").substringBefore("SingleChoiceSegmentedButtonRow"))
    val saved = TypeMap.eventEnums.toSet()
    try {
      TypeMap.eventEnums += "x.E"
      assertTrue(TypeMap.isEventArg(TypeRef("x.E")))
      assertFalse(TypeMap.isEventArg(TypeRef("x.E", nullable = true)))
      assertEquals("kotlin.String", TypeMap.eventWireType(TypeRef("x.E")))
      assertEquals("a.name", TypeMap.reverseExpr("x.E"))
      assertFalse(TypeMap.isEventArg(TypeRef("x.Other")), "only a listed enum")
    } finally {
      TypeMap.eventEnums.clear()
      TypeMap.eventEnums += saved
    }
  }

  /** A factory listed in `enumDefaultFactories` sends an enum default; no other group's remote factory changed (their enum defaults stay the host's). */
  @Test fun aListedFactorySendsItsEnumDefaultAndNoOtherDoes() {
    val remote = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedRemote.kt").readText()
    assertTrue("public fun rememberSwipeToDismissBoxState(initialValue: dev.keliver.compose.material3.SwipeToDismissBoxValue = SwipeToDismissBoxValue.Settled)" in remote)
    // PR #408 H1: the host's fallback for a missing or unknown name is the copied default, not the first entry (`StartToEnd`).
    val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/GeneratedRemote.kt").readText()
    assertTrue("} ?: androidx.compose.material3.SwipeToDismissBoxValue.Settled" in host)
    assertFalse("SwipeToDismissBoxValue.entries.first()" in host)
    assertTrue("DrawerValue.entries.first()" in host, "an enum with no copied default keeps the first entry")
    for (group in listOf("pickers", "overlays")) {
      val text = File("../keliver-compose-material3-$group-compose/src/commonMain/kotlin/dev/keliver/compose/material3$group/GeneratedRemote.kt").takeIf { it.exists() }?.readText().orEmpty()
      assertFalse(Regex("""initial\w+: [\w.]+ = [A-Z]\w+\.[A-Z]\w+""").containsMatchIn(text), "$group: no enum default crosses")
    }
  }

  /**
   * MS4-18 remainder (design §32): a composable member of an object (`PullToRefreshDefaults.Indicator`) is a widget of its own,
   * declared in an object of the same name so a call reads as Compose's. Its slot default (the box's `indicator`) is then
   * guest-writable text that calls it, so the slot crosses and the error overload (and the `vararg` stub) are gone.
   */
  @Test fun aComposableMemberOfAnObjectIsAWidgetAndItsSlotDefaultCallsIt() {
    val main = pullGuest.substringAfter("public fun PullToRefreshBox(\n").substringBefore(") {")
    assertTrue("indicator: @androidx.compose.runtime.Composable dev.keliver.compose.foundation.layout.BoxScope.() -> kotlin.Unit = { Indicator(" in main, main)
    assertTrue("import dev.keliver.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator" in pullGuest, "the bare call names the object's member")
    assertTrue("public object PullToRefreshDefaults {" in pullGuest)
    assertTrue("  public fun Indicator(" in pullGuest)
    assertEquals(1, Regex("""public fun PullToRefreshBox\(""").findAll(pullGuest).count(), "no error overload beside it")
    assertFalse("`PullToRefreshDefaults.Indicator`: it is" in pullGuest)
    // A member of the object that is not a widget is a described error, not an unresolved name (§53).
    assertTrue("`PullToRefreshDefaults.IndicatorBox`: it is a composable that draws, not a value" in pullGuest)
    // The object is declared once, in core's guest: members the defaults name (`indicatorColor`) are in it, and values has no copy.
    assertTrue("public val indicatorColor: dev.keliver.compose.ui.graphics.Color" in pullGuest)
    assertFalse(File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/material3/pulltorefresh/GeneratedDefaults.kt").exists(), "an object has one declaration")
    assertFalse("PullToRefreshDefaults.Indicator(vararg" in File("../keliver-compose-values/api/keliver-compose-values.api").readText())
  }

  /** The member's defaults name the object's own members, written `Owner.member` (Compose's `this.indicatorColor`, bare `IndicatorMaxDistance`). */
  @Test fun anObjectMembersDefaultsNameItsOwnersMembersQualified() {
    val member = pullGuest.substringAfter("  public fun Indicator(\n").substringBefore(") {")
    assertTrue("containerColor: dev.keliver.compose.ui.graphics.Color = PullToRefreshDefaults.indicatorContainerColor" in member, member)
    assertTrue("color: dev.keliver.compose.ui.graphics.Color = PullToRefreshDefaults.indicatorColor" in member, member)
    assertTrue("maxDistance: dev.keliver.compose.ui.unit.Dp = PullToRefreshDefaults.IndicatorMaxDistance" in member, member)
    assertFalse("this." in member, member)
  }

  /** §32.1: the member and the box around it, a drawer and its sheet: each asks the one creator, which gives both the same real state. */
  @Test fun everyWidgetThatTakesAStateAsksTheCreatorThatSharesIt() {
    val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()
    assertTrue("androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(" in host)
    fun takers(creator: String) = Regex("""= \(?GeneratedRemoteObjects\.$creator\(p_\w+ as""").findAll(host).count()
    assertEquals(2, takers("hostPullToRefreshState"), "the box and its indicator")
    assertEquals(4, takers("hostDrawerState"), "two drawers and two sheets")
    // A rule of the creators, not of some pairs: every creator of every group goes through the shared state.
    for (group in listOf("core" to "core", "material3-pickers" to "material3pickers", "material3-overlays" to "material3overlays")) {
      val remote = File("../keliver-compose-${group.first}-composeui/src/commonMain/kotlin/dev/keliver/compose/${group.second}/composeui/GeneratedRemote.kt").readText()
      val creators = Regex("""fun host\w+State\(wire: RemoteObjectWire""").findAll(remote).count()
      assertTrue(creators > 0, group.first)
      assertEquals(creators, Regex("""return hostedRemoteState\(wire, """).findAll(remote).count(), group.first)
    }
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
    // This guard (rv-403) found five older wire entries for a `border` parameter nothing sends (the chips and
    // OutlinedIconToggleButton: no schema tag, no host property, passing it was the error overload), left by a level-10
    // work-in-progress generation because a lock never drops a wire entry. They were removed while locks were still free
    // (before 0.5.0; MS4-08 added the parameter itself at level 36), so the list of problems is empty: a new untagged wire parameter fails.
    assertEquals(emptyList(), problems)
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
