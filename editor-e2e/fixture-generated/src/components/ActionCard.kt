package fieldnotes.components

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.ButtonDefaults
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/** A card with a button inside it (and a nested CardTitle). */
@Composable
fun ActionCard(
  label: String,
  hint: String,
  onAction: () -> Unit,
) {
  Box(
    modifier = Modifier.width(350.dp).background(Color(0xFFFFB300), RoundedCornerShape(16.dp)).padding(12.dp),
  ) {
    Column {
      CardTitle(
        text = label,
      )
      Text(
        text = hint,
        fontSize = 12.sp,
        color = Color(0xFF5F6368),
      )
      Spacer(
        modifier = Modifier.height(10.dp),
      )
      Button(
        onClick = onAction,
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6D4C41)),
      ) {
        Text("Start")
      }
    }
  }
}
