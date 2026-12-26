package checks.screens

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.Image
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.automirrored.filled.ArrowForward
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.path
import dev.keliver.compose.ui.platform.LocalLayoutDirection
import dev.keliver.compose.ui.unit.dp

/** An arrow to the right, the app's own: mirrored in a right-to-left layout, as the library's AutoMirrored icons are. */
private val OwnArrow: ImageVector = ImageVector.Builder(
  name = "OwnArrow",
  defaultWidth = 24.dp,
  defaultHeight = 24.dp,
  viewportWidth = 24f,
  viewportHeight = 24f,
  autoMirror = true,
).apply {
  path(fill = SolidColor(Color.Black)) {
    moveTo(2f, 9f)
    lineTo(13f, 9f)
    lineTo(13f, 3f)
    lineTo(23f, 12f)
    lineTo(13f, 21f)
    lineTo(13f, 15f)
    lineTo(2f, 15f)
    close()
  }
}.build()

/** A picture of two colours, which nothing tints: a flag on its pole. */
private val OwnPicture: ImageVector = ImageVector.Builder(
  name = "OwnPicture",
  defaultWidth = 96.dp,
  defaultHeight = 96.dp,
  viewportWidth = 24f,
  viewportHeight = 24f,
).apply {
  path(fill = SolidColor(Color(0xFF5D4037))) {
    moveTo(4f, 2f)
    lineTo(6f, 2f)
    lineTo(6f, 22f)
    lineTo(4f, 22f)
    close()
  }
  path(fill = SolidColor(Color(0xFFE53935))) {
    moveTo(6f, 3f)
    lineTo(20f, 7f)
    lineTo(6f, 12f)
    close()
  }
}.build()

@Composable
fun IconsScreen() {
  Screen("Icons and pictures") {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        val tint = MaterialTheme.colorScheme.primary
        Icon(OwnArrow, contentDescription = "Own arrow", modifier = Modifier.size(48.dp), tint = tint)
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Library arrow", modifier = Modifier.size(48.dp), tint = tint)
        Text("  own arrow, library arrow")
      }
      Text("Layout direction: ${LocalLayoutDirection.current}")
      Text(
        "Look: both arrows are one colour, point right in left-to-right and left in right-to-left " +
          "(Developer options, Force RTL: needs the owner's yes).",
        Modifier.padding(vertical = 8.dp),
      )
      Image(OwnPicture, contentDescription = "Own picture")
      Text("Look: a brown pole with a red flag, sharp at this size.")
    }
  }
}
