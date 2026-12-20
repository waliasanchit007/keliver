package fieldnotes.components

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/**
 * A card built almost entirely from other components: its definition nests a
 * CardTitle and three StatTiles. Their ids are local to this definition.
 */
@Composable
fun SummaryCard(
  title: String,
  visits: String,
  samples: String,
  alerts: String,
) {
  Box(
    modifier = Modifier.width(350.dp).background(Color(0xFF2E7D6B), RoundedCornerShape(16.dp)).padding(12.dp),
  ) {
    Column {
      CardTitle(
        text = title,
      )
      Spacer(
        modifier = Modifier.height(8.dp),
      )
      Row {
        Box(
          modifier = Modifier.background(Color(0xFF1E88E5), RoundedCornerShape(10.dp)),
        ) {
          StatTile(
            label = "Visits",
            value = visits,
          )
        }
        Spacer(
          modifier = Modifier.width(13.dp),
        )
        Box(
          modifier = Modifier.background(Color(0xFFE53935), RoundedCornerShape(10.dp)),
        ) {
          StatTile(
            label = "Samples",
            value = samples,
          )
        }
        Spacer(
          modifier = Modifier.width(13.dp),
        )
        Box(
          modifier = Modifier.background(Color(0xFF8E24AA), RoundedCornerShape(10.dp)),
        ) {
          StatTile(
            label = "Alerts",
            value = alerts,
          )
        }
      }
    }
  }
}
