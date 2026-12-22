package inventory.logic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.unit.sp
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.ExperimentalKeliverNavRetentionApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavDefaults
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavListener
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.LocalKeliverNavDefaults
import dev.keliver.nav.core.CoreKeliverNavFrame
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

/** The inventory's data, for the item kind's content: it is composed in an entry composition of its own, which reads the locals of the host's. */
private val LocalInventoryState = staticCompositionLocalOf<InventoryState> { error("no InventoryState") }

/**
 * NF5 B2 S10 (docs/nf5-b2/S1_USAGE.md): the item screen as a SIMPLE kind, prepared from the list once the list's data is
 * there. Bound in place at the tap, the item's compositions and the host's widgets under them are the ones that were
 * prepared. The kind's declaration is outside composition; `samples` are the routes its generated tests open it with.
 * The data arrives with the route (it is in memory), and the screen reads it through [InventoryState.selected], which the
 * open sets in the tap's own snapshot.
 */
@OptIn(ExperimentalKeliverNavKindApi::class)
val ItemKind: KeliverNavKind<Route, Route.Item> = KeliverNavKind.simple<Route, Route.Item>(
  id = "item",
  match = { it as? Route.Item },
  samples = listOf(Route.Item("bean-dark"), Route.Item("milk-oat")),
) { _ ->
  ItemScreen(itemBindings(LocalInventoryState.current, currentKeliverNavController<Route>()))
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
  ExperimentalKeliverHostFeaturesApi::class,
)
@Composable
fun InventoryApp(prepareItem: Boolean = false) {
  val state = remember { InventoryState() }
  val nav = rememberKeliverNavController<Route>(Route.Inventory)
  val defaults = remember(prepareItem) {
    if (prepareItem) {
      // The 0.5 hosts declare retainedContainer@2 (the entry states), not @1 (the host-back wiring), so the frame is
      // named for @2: defaults' own feature is @1.
      KeliverNavDefaults(hostFrame = CoreKeliverNavFrame, hostFrameFeature = KeliverHostFeatures.NAV_RETAINED_CONTAINER_2)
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
              InventoryScreen(listBindings(InventoryPresenter(state), state, nav))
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

/** What the listener counted for the item kind; its line is what ci/nf5's rows read (ci/nf5/browse_log.py parses the same text). */
private class KindCounts {
  var parked by mutableIntStateOf(0)
  var disposed by mutableIntStateOf(0)
  var leaked by mutableIntStateOf(0)

  fun line(): String = "Prepared item screen: parked $parked, disposed $disposed, leaked $leaked"
}

private fun listBindings(
  base: InventoryScreenBindings,
  state: InventoryState,
  nav: KeliverNavController<Route>,
): InventoryScreenBindings = object : InventoryScreenBindings by base {
  override fun open(id: String) {
    state.open(id)
    if (state.selectedId == id) nav.navigate(Route.Item(id))
  }
}

@Composable
private fun itemBindings(state: InventoryState, nav: KeliverNavController<Route>): ItemScreenBindings {
  val base = ItemPresenter(state)
  return object : ItemScreenBindings by base {
    override fun back() {
      state.back()
      nav.pop()
    }
  }
}
