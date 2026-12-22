package inventory.logic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.material3.ListItem
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.sp
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.ExperimentalKeliverNavRetentionApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavDataArrives
import dev.keliver.nav.KeliverNavDefaults
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavListener
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.LocalKeliverNavDefaults
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.core.revealsPrepared
import dev.keliver.nav.currentKeliverNavController
import dev.keliver.nav.rememberKeliverNavController
import inventory.screens.InventoryScreen
import inventory.screens.InventoryScreenBindings
import inventory.screens.ItemScreen
import inventory.screens.ItemScreenBindings

/** The app's two routes. */
sealed interface Route {
  data object Inventory : Route

  data class Item(val id: String) : Route
}

/**
 * NF5 B4f: whether [ItemKind] may be revealed, i.e. whether the list's rows (`.revealsPrepared(ItemKind)`) reveal it. False as
 * shipped, see [ItemKind]. ci/nf5's `nf5_kind` row sets it to true for one bundle (the line below, as it appears here, is what the
 * row's script rewrites; it also needs [NF5_PREPARE_ITEM_KIND] in device/Main.kt, or no kind is prepared and every tap is skipped).
 */
internal const val NF5_REVEAL_ITEM_ROW = false

/** The inventory's data, for the item kind's content: it is composed in an entry composition of its own, which reads the locals of the host's. */
internal val LocalInventoryState =staticCompositionLocalOf<InventoryState> { error("no InventoryState") }

/**
 * NF5 B2 S10 (docs/nf5-b2/S1_USAGE.md): the item screen as a SIMPLE kind, prepared from the list once the list's data is
 * there. Bound in place at the tap, the item's compositions and the host's widgets under them are the ones that were
 * prepared. The kind's declaration is outside composition; `samples` are the routes its generated tests open it with.
 *
 * The screen takes its item from the ROUTE (`route?.id`; null while it is the prepared shell, which then shows a loading
 * look and no item's data), and nothing else says which item it is. `back` is only `nav.pop()`, so the leaving screen keeps
 * its item's data until the park.
 *
 * - `dataArrives = Arguments` (the default, written out): the item is in memory, so the route's id is all the screen needs:
 *   no request, no storage read; the generated test fails it if it ever calls a capability.
 * - `revealable = NF5_REVEAL_ITEM_ROW` (false as shipped): a reveal shows the shell while data is awaited, and here nothing is
 *   awaited (the data is there in the frame of the tap), so a shell shown early would only be a flash of a loading look. That is
 *   why S10 set it to false and why it STAYS false for users: off means the tap binds the prepared entry and shows it, and the
 *   list's rows carry `.revealsPrepared(ItemKind)` for nothing (the modifier returns the chain unchanged). The CI row `nf5_kind`
 *   (NF5 B4f) switches it on for ONE bundle, to exercise the reveal on a device with the screen the app has: the row measures
 *   that the protocol works (the shell or the bound screen after the tap, back, its own data, the host's counts), NOT that a
 *   reveal helps this screen, which it does not. A screen that awaits data (a request, a database read) is where a reveal pays.
 *
 * A test in this repository's build compiles THIS file (`keliver-nav-testing`'s `InventoryKindTest`) and runs the six
 * generated assertions on this declaration.
 */
@OptIn(ExperimentalKeliverNavKindApi::class)
val ItemKind: KeliverNavKind<Route, Route.Item> = KeliverNavKind.simple<Route, Route.Item>(
  id = "item",
  match = { it as? Route.Item },
  dataArrives = KeliverNavDataArrives.Arguments,
  samples = listOf(Route.Item("bean-dark"), Route.Item("milk-oat")),
  revealable = NF5_REVEAL_ITEM_ROW,
) { route ->
  ItemScreen(itemBindings(LocalInventoryState.current, route?.id, currentKeliverNavController<Route>()))
}

/**
 * HAND-OWNED navigation, on keliver-nav (the 0.5 port's; the legacy app's is a `selectedId` switch). The list or the
 * item's screen; the open and the back go through the nav controller AND [InventoryState] in the same click, so the
 * presenters stay the legacy app's own.
 *
 * [prepareItem] (off, as shipped; ONLY the CI rows' bundles turn it on, Main.kt's NF5_PREPARE_ITEM_KIND): retains the list
 * under the item and prepares [ItemKind] from it, hidden, once the list is on screen. Preparation stays off for users until
 * B3's idle policy exists. Off, this is a plain [KeliverNavHost]: only the top screen is composed, exactly as before.
 */
@OptIn(
  ExperimentalKeliverNavKindApi::class,
  ExperimentalKeliverNavRetentionApi::class,
)
@Composable
fun InventoryApp(prepareItem: Boolean = false) {
  val state = remember { InventoryState() }
  val nav = rememberKeliverNavController<Route>(Route.Inventory)
  val defaults = remember(prepareItem) {
    if (prepareItem) {
      // keliver-nav chooses the kind frame on a host that declares retainedContainer@2 (every 0.5 host does) or @1.
      KeliverNavDefaults(hostFrame = CoreKeliverNavFrame)
    } else {
      null
    }
  }
  // The guest's view of the park and dispose counts (3.5, B-9), shown as a line of text on the list, in the prepared mode
  // only: the CI rows read it as text on any host build (a release host logs no timing marks). The host's own counters need
  // the kind and `leaked` on the wire (docs/nf5-b2/DESIGN.md, S10's status).
  val counts = remember { KindCounts() }
  if (prepareItem) {
    remember(nav) {
      nav.listener = object : KeliverNavListener {
        override fun prepareCall(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long) {
          if (kind.id == ItemKind.id) counts.calls++
        }

        override fun parked(kind: KeliverNavKind<*, *>) {
          if (kind.id == ItemKind.id) counts.parked++
        }

        override fun disposed(kind: KeliverNavKind<*, *>, leaked: Boolean) {
          if (kind.id != ItemKind.id) return
          counts.disposed++
          if (leaked) counts.leaked++
        }
      }
    }
  }
  CompositionLocalProvider(
    LocalInventoryState provides state,
    LocalKeliverNavDefaults provides defaults,
  ) {
    KeliverNavHost(nav, kinds = KeliverNavKinds(ItemKind)) { route ->
      when (route) {
        Route.Inventory -> {
          if (prepareItem) {
            Column {
              // Above the screen: the screen may fill what is left (a list), and the line must stay on screen.
              Text(text = counts.line(), fontSize = 12.sp)
              Text(text = counts.callsLine(), fontSize = 12.sp)
              val bindings = listBindings(InventoryPresenter(state), state, nav)
              if (NF5_REVEAL_ITEM_ROW) RevealingRows(bindings) else InventoryScreen(bindings)
            }
            KeliverNavPrepare(nav, ItemKind)
          } else {
            InventoryScreen(listBindings(InventoryPresenter(state), state, nav))
          }
        }
        is Route.Item -> ItemKind.Destination(route)
      }
    }
  }
}

/**
 * NF5 B4f: the stock list's rows as `InventoryScreen` draws them (same texts, same click), each marked
 * `.revealsPrepared(ItemKind)`: a tap shows the item screen's prepared shell at once (a host that declares
 * `keliver.nav.reveal@1`) and the click then binds it. Used ONLY by the `nf5_kind` bundle ([NF5_REVEAL_ITEM_ROW]), BY HAND in logic/,
 * not in the screen: `screens/inventory.kt` is the portal's round-trip file and several consumers compile it without logic/, and
 * a mark names a kind, which is the app's logic. An app whose real screen is edited in the portal writes the mark in the row's
 * modifier chain (`Modifier.clickable { … }.revealsPrepared(ItemKind)`: the editor reads it as one element, B4c's editor slice).
 */
@OptIn(ExperimentalKeliverNavKindApi::class)
@Composable
private fun RevealingRows(b: InventoryScreenBindings) {
  Column {
    Text(text = "Inventory", fontSize = 28.sp)
    b.items.forEach { item ->
      ListItem(
        headlineContent = { Text(item.name) },
        supportingContent = { Text(item.stockLine) },
        modifier = Modifier.clickable { b.open(item.id) }.revealsPrepared(ItemKind).fillMaxWidth(),
      )
    }
  }
}

/** What the listener counted for the item kind; its line is what ci/nf5's rows read (ci/nf5/browse_log.py parses the same text). */
private class KindCounts {
  var parked by mutableIntStateOf(0)
  var disposed by mutableIntStateOf(0)
  var leaked by mutableIntStateOf(0)

  /** The preparation calls that ran (a simple kind's plan is two): the CI rows wait for "calls 2" instead of a sleep before the tap. */
  var calls by mutableIntStateOf(0)

  fun callsLine(): String = "Item screen preparation: calls $calls"

  fun line(): String = "Prepared item screen: parked $parked, disposed $disposed, leaked $leaked"
}

private fun listBindings(
  base: InventoryScreenBindings,
  state: InventoryState,
  nav: KeliverNavController<Route>,
): InventoryScreenBindings = object : InventoryScreenBindings by base {
  override fun open(id: String) {
    if (state.item(id) != null) nav.navigate(Route.Item(id))
  }
}

/** The item screen's bindings for [id], the route's (null: the shell). The back is the controller's: nothing else changes. */
@Composable
internal fun itemBindings(state: InventoryState, id: String?, nav: KeliverNavController<Route>): ItemScreenBindings {
  val base = ItemPresenter(state, id)
  return object : ItemScreenBindings by base {
    override fun back() {
      nav.pop()
    }
  }
}
