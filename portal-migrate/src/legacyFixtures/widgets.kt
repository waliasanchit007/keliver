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
package kitchen.screens

import androidx.compose.runtime.Composable
import dev.keliver.Modifier
import dev.keliver.layout.compose.Box
import dev.keliver.layout.compose.Column
import dev.keliver.layout.compose.Row
import dev.keliver.material.compose.AnimatedBorder
import dev.keliver.material.compose.AlertDialog
import dev.keliver.material.compose.AsyncImage
import dev.keliver.material.compose.IconButton
import dev.keliver.material.compose.LazyHorizontalGrid
import dev.keliver.material.compose.LazyVerticalGrid
import dev.keliver.material.compose.Button
import dev.keliver.material.compose.Card
import dev.keliver.material.compose.Checkbox
import dev.keliver.material.compose.Chip
import dev.keliver.material.compose.Dialog
import dev.keliver.material.compose.Divider
import dev.keliver.material.compose.ElevatedButton
import dev.keliver.material.compose.ElevatedCard
import dev.keliver.material.compose.FilledTonalButton
import dev.keliver.material.compose.FlowColumn
import dev.keliver.material.compose.FlowRow
import dev.keliver.material.compose.Icon
import dev.keliver.material.compose.ListItem
import dev.keliver.material.compose.OutlinedButton
import dev.keliver.material.compose.OutlinedCard
import dev.keliver.material.compose.OutlinedTextField
import dev.keliver.material.compose.Shimmer
import dev.keliver.material.compose.StyledBox
import dev.keliver.material.compose.StyledText
import dev.keliver.material.compose.Surface
import dev.keliver.material.compose.Switch
import dev.keliver.material.compose.Tab
import dev.keliver.material.compose.TabRow
import dev.keliver.material.compose.Text
import dev.keliver.material.compose.TextButton
import dev.keliver.material.compose.TextField
import dev.keliver.material.compose.Theme
import dev.keliver.material.compose.VerticalDivider
import dev.keliver.material.compose.alpha
import dev.keliver.material.compose.aspectRatio
import dev.keliver.material.compose.background
import dev.keliver.material.compose.border
import dev.keliver.material.compose.cornerRadius
import dev.keliver.material.compose.cornerRadiusEach
import dev.keliver.material.compose.fillMaxHeight
import dev.keliver.material.compose.fillMaxSize
import dev.keliver.material.compose.fillWidth
import dev.keliver.material.compose.offset
import dev.keliver.material.compose.padding
import dev.keliver.material.compose.paddingEach
import dev.keliver.material.compose.reuse
import dev.keliver.material.compose.rotate
import dev.keliver.material.compose.scale
import dev.keliver.material.compose.selectionTag
import dev.keliver.material.compose.shadow
import dev.keliver.material.compose.size

/**
 * MS4-31's M5 fixture, part 1: every widget and every material modifier the tool converts, in one Style B screen.
 * (RichText is the one converted member it cannot hold: its spans are a list, which the tool reports.)
 */
@Composable
fun WidgetsScreen(b: WidgetsBindings) {
  Column {
    Text(text = "Title")
    Text("positional")
    Button(text = "Go", onClick = { b.go() })
    Button(text = "Coloured", onClick = { b.go() }, containerArgb = -9614271, contentArgb = -1, cornerRadiusDp = 12)
    TextField(text = b.query, placeholder = "Search", onValueChange = { b.setQuery(it) })
    OutlinedTextField(
      text = b.query,
      label = "Amount",
      leadingText = "R",
      supportingText = "a hint",
      onValueChange = { b.setQuery(it) },
      singleLine = false,
      maxLines = 3,
      isError = b.on,
      cornerRadiusDp = 8,
      borderArgb = -65536,
    )
    OutlinedTextField(text = b.query, onValueChange = { b.setQuery(it) }, keyboardType = 4)
    // MS4-29d: the image widgets and the grids.
    AsyncImage(url = "https://example.com/a.png")
    AsyncImage(url = b.query, contentScale = 1, widthDp = 120, heightDp = 80, tintArgb = -65536, onClick = { b.go() })
    AsyncImage(url = "https://example.com/banner.png", fillWidth = true, heightDp = 100)
    IconButton(imageUrl = "https://example.com/i.png", onClick = { b.go() })
    LazyVerticalGrid(columns = 3) {
      Text(text = "one")
      Text(text = "two")
    }
    LazyHorizontalGrid(rows = 2) {
      Text(text = "side")
    }
    ListItem(headline = "Item", supporting = "a line", overline = "over", leadingIcon = "Home", trailingIcon = "ArrowForward", onClick = { b.go() })
    Icon(name = "Add", sizeDp = 20, tintArgb = -65536, contentDescription = "add")
    Chip(label = "chip", onClick = { b.go() })
    TabRow(selectedIndex = 1) {
      Tab(text = "One", selected = false, onClick = { b.go() })
      Tab(text = "Two", selected = true, onClick = { b.go() })
    }
    AlertDialog(title = "Sure?", text = "Really?", confirmText = "Yes", dismissText = "No", onConfirm = { b.go() }, onDismiss = { b.go() })
    Dialog(onDismiss = { b.go() }) {
      Text(text = "in a dialog")
    }
    OutlinedButton(text = "Outlined", onClick = { b.go() })
    TextButton(text = "Text", onClick = { b.go() })
    ElevatedButton(text = "Elevated", onClick = { b.go() })
    FilledTonalButton(text = "Tonal", onClick = { b.go() })
    Switch(checked = b.on, onCheckedChange = { b.toggle(it) })
    Checkbox(checked = b.on, onCheckedChange = { b.toggle(it) })
    Divider(thickness = 2)
    Row {
      VerticalDivider(thickness = 1)
      Text(text = "beside a divider")
    }
    Card { Text(text = "card") }
    ElevatedCard { Text(text = "elevated") }
    OutlinedCard { Text(text = "outlined") }
    Surface { Text(text = "surface") }
    FlowRow { Text(text = "flow row") }
    FlowColumn { Text(text = "flow column") }
    StyledText(text = "styled", fontSize = 20, bold = true, colorArgb = -1)
    StyledBox(colorArgb = -16777216, paddingDp = 8) {
      Text(text = "in a styled box")
    }
    Shimmer(widthDp = 100, heightDp = 12)
    Theme(primaryArgb = -65536) {
      Text(text = "themed")
    }
    AnimatedBorder(cornerRadiusDp = 8, strokeWidthDp = 2) {
      Text(text = "animated")
    }
    Box(modifier = Modifier.background(-1).cornerRadius(8).border(1, -16777216).shadow(2).padding(4)) {
      Text(text = "shaped")
    }
    Box(modifier = Modifier.size(100, 40).offset(2, 3).rotate(5).scale(110).alpha(50)) {
      Text(text = "geometry")
    }
    Box(modifier = Modifier.fillWidth().aspectRatio(1.5f)) {
      Text(text = "fill width")
    }
    Box(modifier = Modifier.fillMaxHeight().cornerRadiusEach(1, 2, 3, 4).paddingEach(1, 2, 3, 4)) {
      Text(text = "corners")
    }
    Box(modifier = Modifier.fillMaxSize().reuse().selectionTag(1)) {
      Text(text = "dropped")
    }
  }
}

interface WidgetsBindings {
  val on: Boolean
  val query: String
  fun setQuery(value: String)
  fun go()
  fun toggle(value: Boolean)
}
