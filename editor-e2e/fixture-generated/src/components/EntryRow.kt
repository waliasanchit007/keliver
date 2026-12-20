package fieldnotes.components

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/** One logbook entry. Repeated by the logbook screen's forEach. */
@Composable
fun EntryRow(
  title: String,
  detail: String,
) {
  Box(
    modifier = Modifier.width(350.dp).height(110.dp).background(Color(0xFF5C6BC0), RoundedCornerShape(12.dp)).padding(12.dp),
  ) {
    Column {
      Text(
        text = title,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        color = Color(0xFFFFFFFF),
      )
      Text(
        text = detail,
        fontSize = 12.sp,
        color = Color(0xFFFFFFFF),
      )
    }
  }
}
