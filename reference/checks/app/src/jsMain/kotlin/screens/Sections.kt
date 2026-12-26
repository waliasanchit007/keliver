package checks.screens

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.GridItemSpan
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp

private const val SECTIONS = 10
private const val ROWS_EACH = 20
private const val CELLS = 40

/** A list of 200 rows under sticky headers, and a grid where one item takes the whole line and another two columns. */
@Composable
fun SectionsScreen() {
  Screen("Sections") {
    Column(Modifier.fillMaxSize()) {
      Text("Look: a section's header stays at the top until the next one pushes it away; the grid's wide items fill their columns.")
      LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
        for (section in 0 until SECTIONS) {
          stickyHeader {
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer) {
              Text("Section $section", Modifier.padding(8.dp))
            }
          }
          items(ROWS_EACH) { n -> Text("Row ${section * ROWS_EACH + n}", Modifier.padding(12.dp)) }
        }
      }
      LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxWidth().weight(1f),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Text("Grid: a line of its own", Modifier.padding(8.dp)) }
        item(span = { GridItemSpan(2) }) { Card { Text("Two columns", Modifier.padding(16.dp)) } }
        items(CELLS) { n -> Card { Text("Cell $n", Modifier.padding(16.dp)) } }
      }
    }
  }
}
