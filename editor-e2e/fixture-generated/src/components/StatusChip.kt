package fieldnotes.components

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * MS4-30: a component with a forwarded `modifier` and a `Color` parameter, which the generated grammar now reads (#515).
 * Its instance on `overview` is the one the E2E test for an instance's Compose argument edits. It has no counterpart in the
 * legacy fixture.
 */
@Composable
fun StatusChip(
  label: String,
  tint: Color,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier.background(tint, RoundedCornerShape(12.dp)).padding(6.dp),
  ) {
    Text(
      text = label,
      fontSize = 11.sp,
      color = Color(0xFFFFFFFF),
    )
  }
}
