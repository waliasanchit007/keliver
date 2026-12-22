package fieldnotes.screens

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
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import fieldnotes.components.ActionCard
import fieldnotes.components.CardTitle
import fieldnotes.components.CountBadge
import fieldnotes.components.StatusChip
import fieldnotes.components.SummaryCard

/** The field station's overview: a root Column whose children are mostly component instances. */
@Composable
fun OverviewScreen(b: OverviewScreenBindings) {
  Column {
    Text(
      text = "Field station",
      fontSize = 22.sp,
      fontWeight = FontWeight.Bold,
      color = Color(0xFF1B1B1F),
    )
    Text(
      text = b.subtitle,
      fontSize = 12.sp,
      color = Color(0xFF5F6368),
    )
    Spacer(
      modifier = Modifier.height(12.dp),
    )
    SummaryCard(
      title = "This week",
      visits = "12",
      samples = "48",
      alerts = "3",
    )
    Spacer(
      modifier = Modifier.height(12.dp),
    )
    Box(
      modifier = Modifier.background(Color(0xFFB2EBF2)),
    ) {
      CardTitle(
        text = "Recent sites",
      )
    }
    Box(
      modifier = Modifier.width(350.dp).height(44.dp).background(Color(0xFF43A047), RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
      Text(
        text = "North ridge",
        fontSize = 14.sp,
        color = Color(0xFFFFFFFF),
      )
    }
    Spacer(
      modifier = Modifier.height(6.dp),
    )
    Box(
      modifier = Modifier.width(350.dp).height(44.dp).background(Color(0xFF43A047), RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
      Text(
        text = "Cedar marsh",
        fontSize = 14.sp,
        color = Color(0xFFFFFFFF),
      )
    }
    Spacer(
      modifier = Modifier.height(6.dp),
    )
    Box(
      modifier = Modifier.width(350.dp).height(44.dp).background(Color(0xFF43A047), RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
      Text(
        text = "Old quarry",
        fontSize = 14.sp,
        color = Color(0xFFFFFFFF),
      )
    }
    Spacer(
      modifier = Modifier.height(10.dp),
    )
    Row {
      Text(
        text = "Gloves",
        fontSize = 12.sp,
        color = Color(0xFF5F6368),
      )
      Spacer(
        modifier = Modifier.width(12.dp),
      )
      Text(
        text = "Vials",
        fontSize = 12.sp,
        color = Color(0xFF5F6368),
      )
      Spacer(
        modifier = Modifier.width(12.dp),
      )
      Text(
        text = "Labels",
        fontSize = 12.sp,
        color = Color(0xFF5F6368),
      )
    }
    Spacer(
      modifier = Modifier.height(8.dp),
    )
    Text(
      text = "Synced this morning",
      fontSize = 11.sp,
      color = Color(0xFF5F6368),
    )
    Row {
      Text(
        text = "Mon ",
        fontSize = 11.sp,
        color = Color(0xFF5F6368),
      )
      Text(
        text = "Tue ",
        fontSize = 11.sp,
        color = Color(0xFF5F6368),
      )
      Text(
        text = "Wed ",
        fontSize = 11.sp,
        color = Color(0xFF5F6368),
      )
      Text(
        text = "Thu ",
        fontSize = 11.sp,
        color = Color(0xFF5F6368),
      )
      Text(
        text = "Fri ",
        fontSize = 11.sp,
        color = Color(0xFF5F6368),
      )
      Text(
        text = "Sat",
        fontSize = 11.sp,
        color = Color(0xFF5F6368),
      )
    }
    Spacer(
      modifier = Modifier.height(8.dp),
    )
    CountBadge(
      count = 48,
    )
    Spacer(
      modifier = Modifier.height(12.dp),
    )
    ActionCard(
      label = "Restock the kit",
      hint = "Gloves, vials and labels",
      onAction = { b.restock() },
    )
    StatusChip(
      label = "Synced",
      tint = Color(0xFF00897B),
      modifier = Modifier.padding(4.dp),
    )
  }
}

/** The round-trip boundary: implement this by hand; the portal never touches it. */
interface OverviewScreenBindings {
  val subtitle: String
  fun archive()
  fun restock()
}
