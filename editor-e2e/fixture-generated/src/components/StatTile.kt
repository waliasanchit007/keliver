package fieldnotes.components

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * One number with a caption. Nested inside SummaryCard, which colours each tile with a wrapper (a generated
 * component takes no colour or modifier parameter that its body reads).
 */
@Composable
fun StatTile(
  label: String,
  value: String,
) {
  Box(
    modifier = Modifier.width(100.dp).height(72.dp).padding(8.dp),
  ) {
    Column {
      Text(
        text = value,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        color = Color(0xFFFFFFFF),
      )
      Text(
        text = label,
        fontSize = 11.sp,
        color = Color(0xFFFFFFFF),
      )
    }
  }
}
