/*
 * Copyright (C) 2027 Keliver contributors.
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
package dev.keliver.compose.core.composeui.textsize.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.text.BasicText
import dev.keliver.compose.foundation.text.TextAutoSize
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.filled.Search
import dev.keliver.compose.material3.AlertDialog
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.DropdownMenu
import dev.keliver.compose.material3.DropdownMenuItem
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.ListItem
import dev.keliver.compose.material3.LocalTextStyle
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.NavigationBar
import dev.keliver.compose.material3.NavigationBarItem
import dev.keliver.compose.material3.ProvideTextStyle
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.platform.LocalDensity
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.drawText
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.rememberTextMeasurer
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.Density
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/** An app's own helper, as an app writes it: the font scale is at most [max] in [content]. */
@Composable
private fun MaxFontScale(max: Float, content: @Composable () -> Unit) {
  val d = LocalDensity.current
  CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(max)), content = content)
}

/** A bottom bar of five labels, a number inside a ring, and text around them at the user's own size. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CappedPanel(max: Float) {
  Column {
    Text("Around")
    MaxFontScale(max) {
      Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        val stroke = with(LocalDensity.current) { 6.dp.toPx() }
        Canvas(Modifier.size(64.dp)) { drawArc(Color.Blue, -90f, 250f, useCenter = false, style = Stroke(stroke)) }
        Text("68", fontSize = 22.sp)
      }
      NavigationBar {
        for (label in listOf("Home", "Search", "Saved", "Orders", "Profile")) {
          NavigationBarItem(
            selected = label == "Home",
            onClick = {},
            icon = { Icon(Icons.Filled.Search, contentDescription = null) },
            label = { Text(label) },
          )
        }
      }
    }
    Text("${LocalDensity.current.fontScale}")
  }
}

/** Slots, a list's items, a style provided with the density, one scope in another, and what the code reads in each. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SlotsPanel(max: Float) {
  MaxFontScale(max) {
    Column {
      Button(onClick = {}) { Text("Button") }
      Text("${LocalDensity.current.fontScale} ${with(LocalDensity.current) { 8.dp.toPx() }}")
      CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f), LocalTextStyle provides TextStyle(fontSize = 20.sp, color = Color.Red)) {
        Text("Both")
        MaxFontScale(0.8f) { Text("Inner ${LocalDensity.current.fontScale}") }
        Text("Between")
      }
      CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density * 1.5f, 0.9f)) {
        Row(Modifier.background(Color.LightGray).padding(4.dp)) {
          Box(Modifier.size(20.dp).background(Color.Red))
          Text("Denser ${with(LocalDensity.current) { 8.dp.toPx() }}")
        }
      }
      LazyColumn {
        items(4) { index ->
          ListItem(headlineContent = { Text("Row $index") }, supportingContent = { Text("Supporting") }, trailingContent = { Text("9") })
        }
      }
    }
  }
}

/** Drawings measure with the density around them: a length in `dp`, and text. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DrawingPanel(max: Float) {
  Column {
    Drawing()
    MaxFontScale(max) { Drawing() }
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density * 1.5f, 0.9f)) { Drawing() }
  }
}

@Composable
private fun Drawing() {
  val measurer = rememberTextMeasurer()
  val unit = with(LocalDensity.current) { 2.dp.toPx() }
  Canvas(Modifier.size(160.dp, 80.dp).background(Color.Yellow)) {
    drawRect(Color.Red, size = size / 4f)
    drawCircle(Color.Blue, radius = 5 * unit, center = Offset(size.width - 8 * unit, 8 * unit))
    drawText(measurer, "Label", topLeft = Offset(2 * unit, 15 * unit), style = TextStyle(fontSize = 16.sp))
  }
}

/** A dialog opened in the capped part: its window is another one, and the density holds in it, as it does in a popup. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DialogPanel(max: Float) {
  Text("Behind")
  MaxFontScale(max) {
    AlertDialog(
      onDismissRequest = {},
      confirmButton = { TextButton(onClick = {}) { Text("OK") } },
      title = { Text("Title") },
      text = { Text("The text of the dialog ${LocalDensity.current.fontScale}") },
    )
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun MenuPanel(max: Float) {
  MaxFontScale(max) {
    Box {
      Text("Anchor")
      DropdownMenu(expanded = true, onDismissRequest = {}) {
        DropdownMenuItem(text = { Text("First") }, onClick = {})
        DropdownMenuItem(text = { Text("Second") }, onClick = {})
      }
    }
  }
}

private const val LONG = "A label that is too long for its place"

/** Text that picks its size: both functions, both kinds of text, in narrow and wide places. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AutoSizePanel(max: Float) {
  val small = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp)
  val spans = buildAnnotatedString {
    append("Two ")
    withStyle(SpanStyle(color = Color.Red, fontWeight = FontWeight.Bold)) { append("kinds") }
    append(" of letters here")
  }
  Column {
    for (width in listOf(60.dp, 130.dp, 300.dp)) BasicText(LONG, Modifier.width(width).background(Color.LightGray), maxLines = 1, autoSize = small)
    BasicText(spans, Modifier.width(110.dp), style = TextStyle(color = Color.Blue, fontSize = 40.sp), maxLines = 1, autoSize = small)
    BasicText("Fills", Modifier.size(200.dp, 60.dp).background(Color.Yellow), autoSize = TextAutoSize.StepBased())
    BasicText("None", autoSize = null)
    Text(LONG, Modifier.width(160.dp), autoSize = small, maxLines = 1)
    Text(spans, Modifier.width(110.dp), autoSize = small, maxLines = 1)
    Text(LONG, Modifier.size(200.dp, 40.dp), color = Color.Magenta, autoSize = TextAutoSize.StepBased(6.sp, 30.sp, 3.sp), fontWeight = FontWeight.Bold)
    Text("Styled by the theme", Modifier.width(120.dp).height(40.dp), autoSize = TextAutoSize.StepBased(maxFontSize = 40.sp), style = MaterialTheme.typography.titleMedium)
    Text(AnnotatedString("None"), autoSize = null)
    ProvideTextStyle(TextStyle(color = Color.Red, fontWeight = FontWeight.Black)) { Text(LONG, Modifier.width(150.dp), autoSize = small, maxLines = 1) }
    Button(onClick = {}, Modifier.width(120.dp)) { Text("A long label in a button", autoSize = small, maxLines = 1) }
    MaxFontScale(max) { Text(LONG, Modifier.fillMaxWidth(), autoSize = small, maxLines = 1) }
  }
}
