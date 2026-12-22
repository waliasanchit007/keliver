package inventory.logic

import androidx.compose.runtime.Composable
import inventory.screens.ItemScreenBindings

/**
 * HAND-OWNED (the 0.5 port's copy: NF5 B2 S10): ItemScreen's bindings for item [id], which is the ROUTE's id
 * (null while the screen is a prepared shell, before any tap). The legacy file reads `state.selectedId`; this one
 * is told the id, so that nothing outside the route says which item is on screen. With no id the screen is a loading
 * look and holds no item's data.
 */
@Composable
fun ItemPresenter(state: InventoryState, id: String? = state.selectedId): ItemScreenBindings = object : ItemScreenBindings {
  private val item: StockItem? get() = id?.let { state.item(it) }

  override val name: String get() = item?.name ?: if (id == null) "Loading…" else "No item selected"
  override val details: String get() = item?.let { "${it.sku} · ${it.location}" } ?: ""
  override val quantityLabel: String get() = if (id == null) "" else "On hand: ${item?.quantity ?: 0}"
  override val isLowStock: Boolean get() = item?.isLow ?: false
  override val lowStockWarning: String get() = "Low stock — reorder at ${item?.reorderAt ?: 0}"
  override val historyLabel: String get() {
    if (id == null) return ""
    val moves = item?.let { state.adjustments(it.id) }.orEmpty()
    if (moves.isEmpty()) return "No adjustments yet"
    val net = moves.sum()
    val signed = moves.joinToString(", ") { if (it > 0) "+$it" else "$it" }
    return "${moves.size} adjustments: $signed (net ${if (net > 0) "+$net" else "$net"})"
  }

  override fun back() = state.back()
  override fun decrement() = adjust(-1)
  override fun increment() = adjust(+1)
  override fun receive(amount: Int) = adjust(amount)

  private fun adjust(delta: Int) {
    state.adjust(id ?: return, delta)
  }
}
