package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.filled.Check
import dev.keliver.compose.material.icons.filled.Favorite
import dev.keliver.compose.material.icons.filled.Star
import dev.keliver.compose.material3.AssistChip
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.ColorScheme
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.LocalContentColor
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.darkColorScheme
import dev.keliver.compose.material3.lightColorScheme
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

private val OwnLight = lightColorScheme(
  primary = Color(0xFF00695C),
  onPrimary = Color(0xFFFFEB3B),
  surfaceContainerHighest = Color(0xFFFFE0B2),
)

private val OwnDark = darkColorScheme(
  primary = Color(0xFFFFB74D),
  onPrimary = Color(0xFF3E2723),
  surface = Color(0xFF101418),
  surfaceContainerHighest = Color(0xFF263238),
)

/** The app's own colours round a card with a button, an icon and a chip: a light half and a dark one. */
@Composable
fun ThemesScreen() {
  Screen("Themes") {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      ThemedHalf("Light", OwnLight)
      ThemedHalf("Dark", OwnDark)
      Text(
        "Look: the light card is orange-cream with a teal button and yellow words; the dark half is dark with an " +
          "amber button and brown words. In each button the star has the colour of the words.",
      )
    }
  }
}

@Composable
private fun ThemedHalf(name: String, colors: ColorScheme) {
  var clicks by remember { mutableIntStateOf(0) }
  MaterialTheme(colorScheme = colors) {
    Surface(Modifier.fillMaxWidth()) {
      Card(Modifier.fillMaxWidth().padding(8.dp)) {
        Column(Modifier.padding(12.dp)) {
          Text("$name card", color = MaterialTheme.colorScheme.primary)
          Button(onClick = { clicks++ }) {
            Icon(Icons.Filled.Star, contentDescription = null, tint = LocalContentColor.current)
            Text(" $name button $clicks", color = LocalContentColor.current)
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Favorite, contentDescription = "$name heart", tint = MaterialTheme.colorScheme.primary)
            AssistChip(
              onClick = { clicks++ },
              label = { Text("$name chip") },
              leadingIcon = { Icon(Icons.Filled.Check, contentDescription = null) },
              modifier = Modifier.padding(start = 8.dp),
            )
          }
        }
      }
    }
  }
}
