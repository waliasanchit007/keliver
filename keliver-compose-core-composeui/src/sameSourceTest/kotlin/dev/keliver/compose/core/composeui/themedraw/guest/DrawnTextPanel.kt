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
package dev.keliver.compose.core.composeui.themedraw.guest

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.DropdownMenu
import dev.keliver.compose.material3.DropdownMenuItem
import dev.keliver.compose.material3.LocalTextStyle
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.ProvideTextStyle
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.drawText
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.rememberTextMeasurer
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * A chart's labels, each with a font: one the host registered, the theme's own, a generic one, and two lines with a line height style. The
 * guest copy differs from the native one in its imports only (`DrawnTextTest`).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DrawnTextPanel(brand: FontFamily) {
  val measurer = rememberTextMeasurer()
  val label = MaterialTheme.typography.labelSmall
  val ink = MaterialTheme.colorScheme.onSurface
  Canvas(Modifier.size(120.dp, 150.dp)) {
    drawText(measurer, "Jul illi", style = TextStyle(color = Color.Black, fontSize = 16.sp, fontFamily = brand))
    drawText(measurer, "Aug illi", topLeft = Offset(0f, 24f), style = label.copy(color = ink))
    drawText(measurer, "Sep illi", topLeft = Offset(0f, 48f), style = TextStyle(fontSize = 14.sp, fontFamily = FontFamily.Serif))
    drawText(
      measurer,
      "Oct illi\nNov illi",
      topLeft = Offset(0f, 72f),
      style = TextStyle(
        fontSize = 12.sp,
        fontFamily = brand,
        lineHeight = 30.sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None),
      ),
    )
  }
}

/** Labels in the `LocalTextStyle` of the screen, of a `ProvideTextStyle` around the drawing, and of the screen read from inside it. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun LocalStylePanel() {
  val measurer = rememberTextMeasurer()
  val outer = LocalTextStyle.current
  Column {
    Canvas(Modifier.size(120.dp, 40.dp)) {
      drawText(measurer, "Jul illi", style = outer)
    }
    ProvideTextStyle(MaterialTheme.typography.titleLarge) {
      val inner = LocalTextStyle.current
      Canvas(Modifier.size(120.dp, 100.dp)) {
        drawText(measurer, "Aug illi", style = inner)
        drawText(measurer, "Sep illi", topLeft = Offset(0f, 34f), style = outer)
        drawText(measurer, "Oct illi", topLeft = Offset(0f, 68f), style = outer.copy(fontSize = 11.sp))
      }
    }
  }
}

/**
 * Labels in the text style that a widget gives its content: a Button's, a Card's (which leaves the one around it), a lazy list's item, and
 * a menu's, in a window of its own; and in a theme style, once with a brush and once with a colour in its place.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SlotStylePanel() {
  Column {
    Button(onClick = {}) { StyledLabel("Jul") }
    Card { StyledLabel("Aug") }
    LazyColumn(Modifier.size(120.dp, 60.dp)) {
      item { ProvideTextStyle(MaterialTheme.typography.titleLarge) { StyledLabel("Sep") } }
      item { StyledLabel("Oct", MaterialTheme.typography.labelSmall) }
    }
    ProvideTextStyle(MaterialTheme.typography.titleLarge.copy(brush = Brush.horizontalGradient(listOf(Color.Red, Color.Blue)))) {
      StyledLabel("Nov")
      StyledLabel("Dec", LocalTextStyle.current.copy(color = Color.Green))
    }
    DropdownMenu(expanded = true, onDismissRequest = {}) {
      DropdownMenuItem(text = { Box(Modifier.testTag("menu")) { StyledLabel("Jan") } }, onClick = {})
    }
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
private fun StyledLabel(text: String, style: TextStyle = LocalTextStyle.current) {
  val measurer = rememberTextMeasurer()
  Canvas(Modifier.size(70.dp, 30.dp)) { drawText(measurer, text, style = style) }
}
