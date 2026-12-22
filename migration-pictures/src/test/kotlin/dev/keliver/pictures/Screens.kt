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
package dev.keliver.pictures

/**
 * The reference app's two screens as a whole (`reference/inventory/app`'s `item.kt` and `inventory.kt`, legacy, and the
 * tool's conversion of them), in the states the app's comparison (`reference/inventory/ci/compare`) reads: the same
 * data on both sides. The bindings are the screens' own interfaces, once per package (the two copies are different
 * types), over the same values.
 */
private class Item(
  val name: String,
  val details: String,
  val quantity: String,
  val low: Boolean,
  val warning: String,
  val history: String,
)

private val ITEM_STATES = mapOf(
  "item" to Item("Espresso beans", "SKU E-100 · 1 kg bag", "On hand: 12", false, "", "History: received 10 on Monday"),
  "item-low" to Item("Paper cups 8oz", "SKU P-250 · Sleeve of 50", "On hand: 2", true, "Low stock: reorder soon", "History: removed 1 today"),
  // A headline of 40 characters at 24 sp bold: 440 to 600 dp in any font, so wider than the 360 dp screen and narrower than
  // two lines of it, whichever font draws it (the first name, 29 characters, wrapped or not by the font). Legacy drew it on
  // one line, clipped at the edge; the converted Column wraps it to two.
  "item-long-name" to Item("Paper cups 8oz (sleeve of 50, white lid)", "SKU P-250 · Sleeve of 50", "On hand: 2", true, "Low stock: reorder soon", "History: removed 1 today"),
)

private class Row(val id: String, val name: String, val stock: String)

private val ROWS = listOf(
  Row("a", "Espresso beans", "On hand: 12"),
  Row("b", "Paper cups 8oz (sleeve of 50)", "On hand: 80"),
  Row("c", "Oat milk", "On hand: 4 · low"),
)

private class Inventory(val query: String, val rows: List<Row>, val summary: String, val empty: String)

private val INVENTORY_STATES = mapOf(
  "inventory" to Inventory("", ROWS, "3 items", ""),
  "inventory-empty" to Inventory("zzz", emptyList(), "0 items", "No items match your search."),
)

private fun legacyItem(i: Item) = object : pictures.legacy.screens.ItemScreenBindings {
  override val name = i.name
  override val details = i.details
  override val quantityLabel = i.quantity
  override val isLowStock = i.low
  override val lowStockWarning = i.warning
  override val historyLabel = i.history
  override fun back() = Unit
  override fun decrement() = Unit
  override fun increment() = Unit
  override fun receive(amount: Int) = Unit
}

private fun convertedItem(i: Item) = object : pictures.converted.screens.ItemScreenBindings {
  override val name = i.name
  override val details = i.details
  override val quantityLabel = i.quantity
  override val isLowStock = i.low
  override val lowStockWarning = i.warning
  override val historyLabel = i.history
  override fun back() = Unit
  override fun decrement() = Unit
  override fun increment() = Unit
  override fun receive(amount: Int) = Unit
}

private fun legacyInventory(s: Inventory) = object : pictures.legacy.screens.InventoryScreenBindings {
  override val query = s.query
  override val summary = s.summary
  override val isEmpty = s.rows.isEmpty()
  override val emptyMessage = s.empty
  override val items = s.rows.map {
    object : pictures.legacy.screens.StockRow {
      override val id = it.id
      override val name = it.name
      override val stockLine = it.stock
    }
  }
  override fun search(query: String) = Unit
  override fun clearSearch() = Unit
  override fun open(id: String) = Unit
}

private fun convertedInventory(s: Inventory) = object : pictures.converted.screens.InventoryScreenBindings {
  override val query = s.query
  override val summary = s.summary
  override val isEmpty = s.rows.isEmpty()
  override val emptyMessage = s.empty
  override val items = s.rows.map {
    object : pictures.converted.screens.StockRow {
      override val id = it.id
      override val name = it.name
      override val stockLine = it.stock
    }
  }
  override fun search(query: String) = Unit
  override fun clearSearch() = Unit
  override fun open(id: String) = Unit
}

/** Whole screens are pairs like the widgets: [PairOf.inColumn] false (a screen is its own root), `covers` empty. */
val SCREENS: List<PairOf> =
  ITEM_STATES.map { (id, s) ->
    PairOf(
      "screen:$id",
      emptyList(),
      { pictures.legacy.screens.ItemScreen(legacyItem(s)) },
      { pictures.converted.screens.ItemScreen(convertedItem(s)) },
      inColumn = false,
      dialog = false,
    )
  } + INVENTORY_STATES.map { (id, s) ->
    PairOf(
      "screen:$id",
      emptyList(),
      { pictures.legacy.screens.InventoryScreen(legacyInventory(s)) },
      { pictures.converted.screens.InventoryScreen(convertedInventory(s)) },
      inColumn = false,
      dialog = false,
    )
  }
