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
@file:OptIn(ExperimentalKeliverNavKindApi::class)

package dev.keliver.nav.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.currentKeliverNavController
import inventory.logic.InventoryState
import inventory.logic.ItemKind
import inventory.logic.ItemPresenter
import inventory.logic.LocalInventoryState
import inventory.logic.Route
import inventory.logic.itemBindings
import inventory.screens.ItemScreen
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/*
 * The reference app's item screen, as a prepared (simple) kind: the six generated assertions on the app's OWN declaration.
 *
 * What is compiled here is the app's real files (`reference/inventory/app-0.5/src/jsMain/kotlin/{logic,screens}`, copied by
 * this module's `syncInventoryPort`): `ItemKind`, `ItemPresenter`, `InventoryState`, `itemBindings`, `ItemScreen`. Nothing of the
 * declaration is copied, so it cannot drift. The one stand-in is `StyledText` (the app's generated component), in the test
 * sources; `theStandInStillMatchesTheRealComponent` reads the real file and fails if its parameters change.
 */
private val seed = inventory.logic.SeedInventory.items.associateBy { it.id }

private fun inventoryFixtures(): KindFixtures<Route, Route.Item> = KindFixtures(
  home = Route.Inventory,
  provide = { _, content ->
    val state = remember { InventoryState() }
    CompositionLocalProvider(LocalInventoryState provides state) { content() }
  },
  // The item is in memory: its name and its stock line are what the route's id puts on screen once the screen is bound.
  dataStrings = { listOf(seed.getValue(it.id).name, "On hand: ${seed.getValue(it.id).quantity}") },
)

class InventoryItemKindTest {
  private val kind = ItemKind
  private val fixtures = inventoryFixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/**
 * The declared kind is not revealable (its data is in memory: nothing is awaited), so its two shell assertions pass without
 * testing anything. The same screen declared revealable, with the same samples, runs them for real: its shell holds no data
 * (and rebinds equivalently), but it is NOT the loading look of the bound screen ("No adjustments yet" is drawn only once
 * an item is there), so `assertShellIsLoadingUi` refuses it. That is why `ItemKind` is `revealable = false`, and why flipping it
 * needs the shell's history line reserved first.
 */
class InventoryItemKindRevealableTwinTest {
  private val kind = KeliverNavKind.simple<Route, Route.Item>(
    id = "item",
    match = { it as? Route.Item },
    samples = ItemKind.samples,
    revealable = true,
  ) { route -> ItemScreen(itemBindings(LocalInventoryState.current, route?.id, currentKeliverNavController<Route>())) }
  private val fixtures = inventoryFixtures()

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test
  fun shellIsNotTheLoadingLookOfTheBoundScreen() {
    val e = assertFailsWith<AssertionError> { assertShellIsLoadingUi(kind, fixtures) }
    assertTrue("its loading UI" in e.message.orEmpty() && "No adjustments yet" in e.message.orEmpty(), e.message)
  }

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)
}

/** A test of the test: the pattern the example used to teach (the screen reads the state's selection, not its route) fails them. */
class InventoryOldPatternBitesTest {
  private val kind = KeliverNavKind.simple<Route, Route.Item>(
    id = "item",
    match = { it as? Route.Item },
    samples = ItemKind.samples,
  ) { _ -> ItemScreen(ItemPresenter(LocalInventoryState.current)) } // id = the state's selectedId: nothing opened it

  @Test
  fun dataArrivalFails() {
    assertFailsWith<AssertionError> { assertDataArrival(kind, inventoryFixtures()) }
  }
}

/** What the real screen draws: the shell is a loading look with no item's data, the bound screen is the route's item's, and a back leaves a shell again. */
class InventoryItemScreenTest {
  private val names = seed.values.map { it.name }

  @Test
  fun theShellIsALoadingLookTheBoundScreenIsTheRoutesItemAndTheParkedShellIsALoadingLookAgain() = runTest {
    val g = KindGuest(this, ItemKind, inventoryFixtures(), KindCallLog())
    try {
      g.prepare()
      val shell = g.tree.kindStrings(false)
      assertTrue("Loading…" in shell, "$shell")
      assertTrue(names.none { it in shell } && "No item selected" !in shell, "the shell holds no item's data: $shell")
      g.bind(Route.Item("milk-oat"))
      val bound = g.tree.kindStrings(true)
      assertTrue("Oat milk 1L" in bound && "On hand: 24" in bound && "Loading…" !in bound, "$bound")
      g.pop()
      g.runFor(30, 100)
      val parked = g.tree.kindStrings(false)
      assertTrue("Loading…" in parked && names.none { it in parked }, "after the park: $parked")
    } finally {
      g.close()
    }
  }

  @Test
  fun anotherItemRebindsToItsOwnData() = runTest {
    val g = KindGuest(this, ItemKind, inventoryFixtures(), KindCallLog())
    try {
      g.prepare()
      g.bind(Route.Item("bean-dark"))
      g.pop()
      g.runFor(30, 100)
      g.bind(Route.Item("milk-oat"))
      val bound = g.tree.kindStrings(true)
      assertTrue("Oat milk 1L" in bound && "Espresso beans, dark roast 1kg" !in bound, "$bound")
    } finally {
      g.close()
    }
  }
}

class InventoryKindStandInTest {
  @Test
  fun theStandInStillMatchesTheRealComponent() {
    val real = File("../reference/inventory/app-0.5/components/src/commonMain/kotlin/legacy/recipes/StyledText.kt").readText()
    for (p in listOf("  text: String,", "  fontSize: Int = 14,", "  bold: Boolean = false,")) {
      assertTrue(p in real, "the real StyledText no longer has «$p»: update the test's stand-in")
    }
  }
}
