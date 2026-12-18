package acme041.logic

import androidx.compose.runtime.Composable
import acme041.screens.HomeScreenBindings
import acme041.screens.Item

/** HAND-OWNED: produce HomeScreen's bindings. Wire real data/host services here. */
@Composable
fun HomePresenter(): HomeScreenBindings = object : HomeScreenBindings {
  override val subtitle: String = "Edit screens/home.kt — or run keliver-portal for the visual editor."
  override val items: List<Item> = listOf(
    object : Item { override val title = "First item" },
    object : Item { override val title = "Second item" },
  )
  override fun refresh() {}
}
