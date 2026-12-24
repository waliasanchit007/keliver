package inventory.logic

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * A small screen of the reference app that CAN be saved as a first frame (NF5 A5): a title, two counts and the item names, drawn
 * with Keliver's own `Text`, `Column` and `Spacer` only, from plain values (no text field, no search bar, no `StyledText`, which
 * is the app's own component and not replayable). It is not a route of the shipped app: the CI row `nf5_cached`
 * (ci/nf5/android-cached.sh) starts the app here for ONE bundle, because the app's real start, the stock list, has a search field and
 * `StyledText` and is not saved (that is the row's C3, which says why). A copy of this file is compiled by the JVM test
 * (`TemplateCachedFrameHostTest`), which records it with the template's own recorder.
 */
@Composable
fun StockSummary(total: Int, low: Int, names: List<String>) {
  Column {
    Text(text = "Stock summary", fontSize = 28.sp)
    Spacer(modifier = Modifier.height(8.dp))
    Text(text = "$total items", fontSize = 18.sp)
    Text(text = "$low low on stock", fontSize = 18.sp)
    Spacer(modifier = Modifier.height(8.dp))
    names.forEach { Text(text = it, fontSize = 14.sp) }
  }
}
