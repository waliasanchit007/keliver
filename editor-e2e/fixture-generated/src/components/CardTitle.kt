package fieldnotes.components

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * A card's heading. Nested inside SummaryCard and ActionCard. (A generated component takes no colour or modifier
 * parameter that its body reads, so the legacy fixture's tint is a wrapper at the one call site that wants it.)
 */
@Composable
fun CardTitle(
  text: String,
) {
  Box(
    modifier = Modifier.padding(2.dp),
  ) {
    Text(
      text = text,
      fontSize = 15.sp,
      fontWeight = FontWeight.Bold,
      color = Color(0xFF1B1B1F),
    )
  }
}
