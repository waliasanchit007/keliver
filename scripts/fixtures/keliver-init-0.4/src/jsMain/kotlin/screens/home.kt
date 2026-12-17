package acme041.screens

import androidx.compose.runtime.Composable
import dev.keliver.layout.compose.Column
import dev.keliver.layout.compose.Spacer
import dev.keliver.material.compose.Button
import dev.keliver.material.compose.Icon
import dev.keliver.material.compose.ListItem
import dev.keliver.material.compose.StyledText
import dev.keliver.ui.Dp

/** Scaffolded starter screen — every node is portal-editable. */
@Composable
fun HomeScreen(b: HomeScreenBindings) {
  Column {
    StyledText(
      text = "Acme",
      fontSize = 28,
      bold = true,
    )
    StyledText(
      text = b.subtitle,
      fontSize = 14,
    )
    Spacer(
      height = Dp(12.0),
    )
    b.items.forEach { item ->
      ListItem(
        headline = item.title,
        leadingIcon = "Star",
      )
    }
    Button(
      text = "Refresh",
      onClick = { b.refresh() },
    )
  }
}

/** The round-trip boundary: implement this by hand; the portal never touches it. */
interface HomeScreenBindings {
  val subtitle: String
  val items: List<Item>
  fun refresh()
}

interface Item {
  val title: String
}
