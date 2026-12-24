/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.compose.core.composeui.themescope.native

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val DarkColors = darkColorScheme(primary = Color(0xFF80CBC4), onPrimary = Color(0xFF00201C), surface = Color(0xFF102027))
private val LightColors = lightColorScheme(primary = Color(0xFF00695C), surface = Color(0xFFFFF3E0))

private val AppTypography = Typography(
  bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 26.sp),
  titleLarge = Typography().titleLarge.copy(fontWeight = FontWeight.Bold),
)

private val AppShapes = Shapes(medium = CutCornerShape(6.dp), small = RoundedCornerShape(2.dp))

private val LocalLabel = compositionLocalOf { "default" }

/** What an ordinary app writes, and the reason for this test: it must compile and draw in a guest as it does natively. */
@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = if (dark) DarkColors else LightColors,
    typography = AppTypography,
    shapes = AppShapes,
    content = content,
  )
}

/** A whole theme: a surface, texts at the theme's styles, a Button, a Card, a divider, and "on" colours. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThemedPanel(dark: Boolean) {
  Column {
    Text("Outside", color = MaterialTheme.colorScheme.primary)
    AppTheme(dark) {
      Surface {
        Column {
          Text("Body")
          Text("Title", style = MaterialTheme.typography.titleLarge)
          Text("Label", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
          Button(onClick = {}) { Text("Button") }
          Card { Text("Card", color = contentColorFor(MaterialTheme.colorScheme.surfaceVariant)) }
          HorizontalDivider()
          Text("Fixed", Modifier.background(MaterialTheme.colorScheme.primaryFixed), color = contentColorFor(MaterialTheme.colorScheme.primaryFixed))
        }
      }
    }
    Text("Outside again", style = MaterialTheme.typography.titleMedium)
  }
}

/** A theme in a theme, colours captured outside and used inside, and the host's scheme with one role changed. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun NestedPanel(dark: Boolean) {
  val outside = MaterialTheme.colorScheme.primary
  val outsideStyle = MaterialTheme.typography.titleMedium
  val outsideShape = MaterialTheme.shapes.medium
  // The test's host theme has this primary: `contentColorFor` compares colours by value.
  val hostsPrimary = Color(0xFF3E2723)
  Column {
    Text("On the host's primary", Modifier.background(hostsPrimary), color = contentColorFor(hostsPrimary))
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = Color(0xFFB00020), secondary = MaterialTheme.colorScheme.tertiary)) {
      Button(onClick = {}) { Text("Host's, red") }
      Text("Second", color = MaterialTheme.colorScheme.secondary)
      Text("Captured", color = outside)
      AppTheme(dark) {
        Surface(shape = outsideShape, color = outside) { Text("Captured surface", style = outsideStyle) }
        Text("In the inner theme", color = MaterialTheme.colorScheme.primary)
        MaterialTheme(shapes = MaterialTheme.shapes.copy(medium = RoundedCornerShape(16.dp))) {
          Card { Text("Card", color = MaterialTheme.colorScheme.primary) }
        }
      }
    }
  }
}

/** The locals alone, with the app's own in the same call, and `ProvideTextStyle` in itself. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun LocalsPanel(dark: Boolean) {
  val tint = if (dark) Color(0xFF00897B) else Color(0xFF6A1B9A)
  Column {
    CompositionLocalProvider(LocalContentColor provides tint) {
      Text("Tinted")
      Button(onClick = {}) { Text("Button keeps its own") }
      CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.4f)) { Text("Faded") }
    }
    CompositionLocalProvider(LocalLabel provides "app's own", LocalContentColor provides tint, LocalTextStyle provides TextStyle(fontSize = 22.sp)) {
      Text(LocalLabel.current)
    }
    ProvideTextStyle(MaterialTheme.typography.titleLarge) {
      Text("Large")
      ProvideTextStyle(TextStyle(fontWeight = FontWeight.Black, color = tint)) { Text("Large, black") }
      ProvideTextStyle(LocalTextStyle.current.copy(fontSize = 11.sp)) { Text("Small") }
    }
    Row {
      Checkbox(checked = true, onCheckedChange = {})
      CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) { Checkbox(checked = true, onCheckedChange = {}) }
      Text("After")
    }
  }
}

/** A scope adds no layout: `weight` in it is the row's. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun WeightPanel(dark: Boolean) {
  Row(Modifier.fillMaxWidth()) {
    Box(Modifier.weight(1f).height(20.dp).background(MaterialTheme.colorScheme.primary))
    AppTheme(dark) {
      Box(Modifier.weight(2f).height(20.dp).background(MaterialTheme.colorScheme.primary))
      ProvideTextStyle(MaterialTheme.typography.bodyLarge) {
        Box(Modifier.weight(1f).height(20.dp).background(MaterialTheme.colorScheme.tertiary))
      }
    }
  }
}

/** What the screen's own logic reads in a scope: as text, so the values are compared, not only the pixels. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ReadsPanel(dark: Boolean) {
  Column {
    AppTheme(dark) {
      Text(if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) "dark" else "light")
      Text("size ${LocalTextStyle.current.fontSize.value} title ${MaterialTheme.typography.titleLarge.fontSize.value}")
      Text("weight ${MaterialTheme.typography.titleLarge.fontWeight?.weight} label ${MaterialTheme.typography.labelSmall.lineHeight.value}")
      CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)) {
        val c = LocalContentColor.current
        Text("content ${c.red} ${c.green} ${c.blue} ${c.alpha}")
      }
      ProvideTextStyle(TextStyle(fontSize = 9.sp)) { Text("line ${LocalTextStyle.current.lineHeight.value} size ${LocalTextStyle.current.fontSize.value}") }
    }
  }
}

/** A dialog opened in a scope is a window of its own and still has the scope's theme. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DialogPanel(dark: Boolean) {
  AppTheme(dark) {
    AlertDialog(
      onDismissRequest = {},
      confirmButton = { TextButton(onClick = {}) { Text("Confirm") } },
      title = { Text("Title") },
      text = { Text("A dialog in a theme", color = MaterialTheme.colorScheme.primary) },
    )
  }
}
