package inventory.screens

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.filled.KeyboardArrowRight
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.ListItem
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/** The stock list: search, an empty state, and one row per matching item. */
@Composable
fun InventoryScreen(b: InventoryScreenBindings) {
  Column {
    Text(
      text = "Inventory",
      fontSize = 28.sp,
      fontWeight = FontWeight.Bold,
    )
    TextField(value = b.query, onValueChange = { b.search(it) }, placeholder = { Text("Search by name or SKU") }, singleLine = true)
    Text(
      text = b.summary,
      fontSize = 14.sp,
    )
    Spacer(modifier = Modifier.height(8.dp))
    if (b.isEmpty) {
      Text(
        text = b.emptyMessage,
        fontSize = 16.sp,
      )
      Button(onClick = { b.clearSearch() }) { Text("Clear search") }
    }
    b.items.forEach { item ->
      ListItem(headlineContent = { Text(item.name) }, supportingContent = { Text(item.stockLine) }, trailingContent = { Icon(imageVector = Icons.Filled.KeyboardArrowRight, contentDescription = "KeyboardArrowRight") }, modifier = Modifier.clickable { b.open(item.id) }.fillMaxWidth())
    }
  }
}

/** The round-trip boundary: implemented by hand in logic/; the portal never touches it. */
interface InventoryScreenBindings {
  val query: String
  val summary: String
  val isEmpty: Boolean
  val emptyMessage: String
  val items: List<StockRow>
  fun search(query: String)
  fun clearSearch()
  fun open(id: String)
}

interface StockRow {
  val id: String
  val name: String
  val stockLine: String
}
