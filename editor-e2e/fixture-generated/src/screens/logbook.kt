package fieldnotes.screens

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Spacer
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
import fieldnotes.components.EntryRow

/**
 * A screen taller than the phone frame: a plain root Column (it does not
 * scroll itself), conditions, a Repeat over the entries, and a footer that is
 * only reachable by scrolling.
 */
@Composable
fun LogbookScreen(b: LogbookScreenBindings) {
  Column {
    Text(
      text = "Logbook",
      fontSize = 22.sp,
      fontWeight = FontWeight.Bold,
      color = Color(0xFF1B1B1F),
    )
    if (b.syncPending) {
      Box(
        modifier = Modifier.width(350.dp).height(48.dp).background(Color(0xFFFF7043), RoundedCornerShape(10.dp)).padding(12.dp),
      ) {
        Text(
          text = "Sync pending",
          fontSize = 13.sp,
          color = Color(0xFFFFFFFF),
        )
      }
    }
    Spacer(
      modifier = Modifier.height(12.dp),
    )
    b.entries.forEach { entry ->
      EntryRow(
        title = entry.title,
        detail = entry.detail,
      )
      Spacer(
        modifier = Modifier.height(8.dp),
      )
    }
    if (b.isEmpty) {
      Text(
        text = "No entries yet",
        fontSize = 13.sp,
        color = Color(0xFF5F6368),
      )
    } else {
      Text(
        text = "Newest first",
        fontSize = 11.sp,
        color = Color(0xFF5F6368),
      )
    }
    Box(
      modifier = Modifier.width(350.dp).height(420.dp).background(Color(0xFFD7CCC8), RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
      Text(
        text = "Archive",
        fontSize = 14.sp,
        color = Color(0xFF1B1B1F),
      )
    }
    Spacer(
      modifier = Modifier.height(12.dp),
    )
    Box(
      modifier = Modifier.width(350.dp).height(80.dp).background(Color(0xFF00ACC1), RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
      Text(
        text = "End of log",
        fontSize = 14.sp,
        color = Color(0xFFFFFFFF),
      )
    }
  }
}

/** The round-trip boundary: implement this by hand; the portal never touches it. */
interface LogbookScreenBindings {
  val syncPending: Boolean
  val isEmpty: Boolean
  val entries: List<LogEntry>
}

/** One row of the logbook's Repeat. */
interface LogEntry {
  val title: String
  val detail: String
}
