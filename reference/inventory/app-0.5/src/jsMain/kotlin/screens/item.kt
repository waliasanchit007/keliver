package inventory.screens

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/** One item: its stock level, a low-stock warning, and quantity adjustments. */
@Composable
fun ItemScreen(b: ItemScreenBindings) {
  Column {
    Button(onClick = { b.back() }) { Text("Back to inventory") }
    Text(
      text = b.name,
      fontSize = 24.sp,
      fontWeight = FontWeight.Bold,
    )
    Text(
      text = b.details,
      fontSize = 14.sp,
    )
    Spacer(modifier = Modifier.height(12.dp))
    Text(
      text = b.quantityLabel,
      fontSize = 20.sp,
      fontWeight = FontWeight.Bold,
    )
    if (b.isLowStock) {
      Text(
        text = b.lowStockWarning,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
      )
    }
    Row {
      Button(onClick = { b.decrement() }) { Text("Remove 1") }
      Button(onClick = { b.increment() }) { Text("Add 1") }
    }
    Button(onClick = { b.receive(10) }) { Text("Receive 10") }
    Text(
      text = b.historyLabel,
      fontSize = 12.sp,
    )
  }
}

/** The round-trip boundary: implemented by hand in logic/; the portal never touches it. */
interface ItemScreenBindings {
  val name: String
  val details: String
  val quantityLabel: String
  val isLowStock: Boolean
  val lowStockWarning: String
  val historyLabel: String
  fun back()
  fun decrement()
  fun increment()
  fun receive(amount: Int)
}
