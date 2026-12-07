package kitchen.screens

import androidx.compose.runtime.Composable
import dev.keliver.Modifier
import dev.keliver.layout.api.Constraint
import dev.keliver.layout.api.CrossAxisAlignment
import dev.keliver.layout.api.MainAxisAlignment
import dev.keliver.layout.api.Overflow
import dev.keliver.layout.compose.Box
import dev.keliver.layout.compose.Column
import dev.keliver.layout.compose.Row
import dev.keliver.layout.compose.Spacer
import dev.keliver.lazylayout.compose.LazyColumn
import dev.keliver.lazylayout.compose.LazyRow
import dev.keliver.lazylayout.compose.items
import dev.keliver.material.compose.Text
import dev.keliver.material.compose.background
import dev.keliver.ui.Dp
import dev.keliver.ui.Margin

/**
 * MS4-31's M5 fixture, part 2: every RedwoodLayout rule the tool converts (margin, Constraint, both alignments,
 * scroll, flex and grow, a child chain with background and margin, a lazy column and row) in one Style B screen.
 */
@Composable
fun LayoutScreen(b: LayoutBindings) {
  Column(
    width = Constraint.Fill,
    margin = Margin(horizontal = Dp(16.0), vertical = Dp(8.0)),
    horizontalAlignment = CrossAxisAlignment.Center,
    verticalAlignment = MainAxisAlignment.SpaceBetween,
    overflow = Overflow.Scroll,
  ) {
    Row(
      height = Constraint.Fill,
      horizontalAlignment = MainAxisAlignment.SpaceBetween,
      verticalAlignment = CrossAxisAlignment.Center,
    ) {
      Text(text = "left")
      Spacer(modifier = Modifier.grow(1.0))
      Text(text = "right", modifier = Modifier.flex(2.0))
    }
    Box(
      width = Constraint.Fill,
      height = Constraint.Fill,
      margin = Margin(start = Dp(1.0), end = Dp(2.0), top = Dp(3.0), bottom = Dp(4.0)),
      horizontalAlignment = CrossAxisAlignment.End,
      verticalAlignment = CrossAxisAlignment.Center,
    ) {
      Text(text = "centre right")
    }
    Spacer(width = Dp(8.0), height = Dp(4.0))
    Row(overflow = Overflow.Scroll) {
      Text(text = "scrolls")
    }
    Text(
      text = "a chain",
      modifier = Modifier.background(-1).margin(Margin(all = Dp(4.0))).width(Dp(100.0)).height(Dp(20.0)).shrink(1.0),
    )
    Text(text = "sized", modifier = Modifier.size(Dp(10.0), Dp(20.0)))
    LazyColumn(
      placeholder = { Text(text = "...") },
      width = Constraint.Fill,
      horizontalAlignment = CrossAxisAlignment.Center,
    ) {
      items(b.names) { name -> Text(text = name) }
    }
    LazyRow(
      placeholder = { Text(text = "...") },
      height = Constraint.Fill,
      verticalAlignment = CrossAxisAlignment.Center,
    ) {
      items(b.names) { name -> Text(text = name) }
    }
  }
}

interface LayoutBindings {
  val names: List<String>
}
