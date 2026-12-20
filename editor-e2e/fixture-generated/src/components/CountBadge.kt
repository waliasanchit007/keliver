package fieldnotes.components

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * A count whose text is COMPUTED (singular or plural), so its body is outside
 * the editor's grammar: an opaque component. It previews as a placeholder and
 * cannot be opened for editing.
 */
@Composable
fun CountBadge(
  count: Int,
) {
  val text = if (count == 1) "1 sample" else "$count samples"
  Box(modifier = Modifier.background(Color(0xFFEDEFF3), RoundedCornerShape(12.dp)).padding(6.dp)) {
    Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF616161))
  }
}
