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
package pictures.pairs

import androidx.compose.runtime.Composable
import dev.keliver.Modifier
import dev.keliver.layout.api.Constraint
import dev.keliver.layout.api.CrossAxisAlignment
import dev.keliver.layout.api.MainAxisAlignment
import dev.keliver.layout.api.Overflow
import dev.keliver.layout.compose.Box
import dev.keliver.layout.compose.Column
import dev.keliver.layout.compose.Row
import dev.keliver.layout.compose.Spacer
import dev.keliver.lazylayout.compose.LazyColumn
import dev.keliver.lazylayout.compose.LazyRow
import dev.keliver.lazylayout.compose.items
import dev.keliver.material.compose.AlertDialog
import dev.keliver.material.compose.AsyncImage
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
import dev.keliver.material.compose.IconButton
import dev.keliver.material.compose.LazyHorizontalGrid
import dev.keliver.material.compose.LazyVerticalGrid
import dev.keliver.material.compose.ListItem
import dev.keliver.material.compose.OutlinedButton
import dev.keliver.material.compose.OutlinedCard
import dev.keliver.material.compose.OutlinedTextField
import dev.keliver.material.compose.Surface
import dev.keliver.material.compose.Switch
import dev.keliver.material.compose.Tab
import dev.keliver.material.compose.TabRow
import dev.keliver.material.compose.Text
import dev.keliver.material.compose.TextButton
import dev.keliver.material.compose.TextField
import dev.keliver.material.compose.VerticalDivider
import dev.keliver.material.compose.alpha
import dev.keliver.material.compose.animateContentSize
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
import dev.keliver.material.compose.rotate
import dev.keliver.material.compose.scale
import dev.keliver.material.compose.shadow
import dev.keliver.material.compose.size
import dev.keliver.ui.Dp
import dev.keliver.ui.Margin

// MS4-31 (the picture comparison, docs/MIGRATION_TOOL.md): one pair per `convert` entry of the table, written as LEGACY
// code. `migration-pictures` converts this file with the tool, draws each function twice (the legacy copy with the legacy
// host, the converted copy with the generated host) and compares. Each function is what ONE entry converts, with the
// most literal arguments that make it visible: no state, no network, no animation. The entry a pair covers is named in
// PictureComparisonTest's registry (PAIRS); a `convert` entry with no pair fails the test unless it is listed as one the
// comparison cannot draw (the recipes: the repository has no host for them).

@Composable fun pair_Text() { Text(text = "Plain text") }
@Composable fun pair_TextPositional() { Text("Positional text") }
@Composable fun pair_Button() { Button(text = "Go", onClick = {}) }
@Composable fun pair_ButtonColoured() { Button(text = "Coloured", onClick = {}, containerArgb = -9614271, contentArgb = -1, cornerRadiusDp = 12) }
@Composable fun pair_ButtonDisabled() { Button(text = "Off", enabled = false, onClick = {}) }
@Composable fun pair_OutlinedButton() { OutlinedButton(text = "Outlined", onClick = {}) }
@Composable fun pair_TextButton() { TextButton(text = "Text", onClick = {}) }
@Composable fun pair_ElevatedButton() { ElevatedButton(text = "Elevated", onClick = {}) }
@Composable fun pair_FilledTonalButton() { FilledTonalButton(text = "Tonal", onClick = {}) }
@Composable fun pair_TextField() { TextField(text = "", placeholder = "Search", onValueChange = {}) }
@Composable fun pair_TextFieldFilled() { TextField(text = "typed", placeholder = "Search", onValueChange = {}) }
@Composable fun pair_OutlinedTextField() {
  OutlinedTextField(
    text = "12",
    label = "Amount",
    placeholder = "0",
    leadingText = "R",
    supportingText = "a hint",
    onValueChange = {},
    singleLine = false,
    maxLines = 3,
    isError = true,
    cornerRadiusDp = 8,
    borderArgb = -65536,
  )
}
@Composable fun pair_OutlinedTextFieldPlain() { OutlinedTextField(text = "", placeholder = "Name", onValueChange = {}) }
@Composable fun pair_OutlinedTextFieldLabelled() { OutlinedTextField(text = "", placeholder = "", label = "Label", onValueChange = {}) }
@Composable fun pair_Switch() { Switch(checked = true, onCheckedChange = {}) }
@Composable fun pair_Checkbox() { Checkbox(checked = true, onCheckedChange = {}) }
@Composable fun pair_Divider() { Column { Text(text = "above"); Divider(thickness = 2); Text(text = "below") } }
@Composable fun pair_VerticalDivider() { Row(height = Constraint.Wrap) { Text(text = "left"); VerticalDivider(thickness = 1); Text(text = "right") } }
@Composable fun pair_Chip() { Chip(label = "chip", onClick = {}) }
@Composable fun pair_AsyncImage() { AsyncImage(url = "", widthDp = 120, heightDp = 80) }
@Composable fun pair_IconButton() { IconButton(imageUrl = "", onClick = {}) }
@Composable fun pair_Icon() { Icon(name = "Add", sizeDp = 20, tintArgb = -65536, contentDescription = "add") }
@Composable fun pair_ListItem() {
  ListItem(headline = "Item", supporting = "a line", overline = "over", leadingIcon = "Home", trailingIcon = "ArrowForward", onClick = {})
}
@Composable fun pair_ListItemHeadlineOnly() { ListItem(headline = "Only a headline") }
@Composable fun pair_TabRow() {
  Column(width = Constraint.Fill) {
    TabRow(selectedIndex = 1) {
      Tab(text = "One", selected = false, onClick = {})
      Tab(text = "Two", selected = true, onClick = {})
    }
  }
}
@Composable fun pair_AlertDialog() { AlertDialog(title = "Sure?", text = "Really?", confirmText = "Yes", dismissText = "No", onConfirm = {}, onDismiss = {}) }
@Composable fun pair_Dialog() { Dialog(onDismiss = {}) { Text(text = "in a dialog") } }
@Composable fun pair_Card() { Card { Text(text = "card") } }
@Composable fun pair_ElevatedCard() { ElevatedCard { Text(text = "elevated") } }
@Composable fun pair_OutlinedCard() { OutlinedCard { Text(text = "outlined") } }
@Composable fun pair_Surface() { Surface { Text(text = "surface") } }
@Composable fun pair_FlowRow() { FlowRow { Text(text = "flow"); Text(text = "row"); Text(text = "of"); Text(text = "words") } }
@Composable fun pair_FlowColumn() { FlowColumn { Text(text = "flow"); Text(text = "column") } }
@Composable fun pair_LazyVerticalGrid() {
  Column(width = Constraint.Fill, height = Constraint.Fill) { LazyVerticalGrid(columns = 2) { Text(text = "one"); Text(text = "two"); Text(text = "three") } }
}
@Composable fun pair_LazyHorizontalGrid() {
  Row(width = Constraint.Fill, height = Constraint.Fill) { LazyHorizontalGrid(rows = 2) { Text(text = "side"); Text(text = "ways") } }
}

// Layout
@Composable fun pair_Column() { Column { Text(text = "first"); Text(text = "second") } }
@Composable fun pair_Row() { Row { Text(text = "left"); Text(text = "right") } }
@Composable fun pair_Box() { Box { Text(text = "in a box") } }
@Composable fun pair_Spacer() { Column { Text(text = "above"); Spacer(width = Dp(8.0), height = Dp(24.0)); Text(text = "below") } }
@Composable fun pair_ColumnAligned() {
  Column(
    width = Constraint.Fill,
    margin = Margin(horizontal = Dp(16.0), vertical = Dp(8.0)),
    horizontalAlignment = CrossAxisAlignment.Center,
  ) {
    // Fixed even widths: a text's own width is the font's, and centring an odd number of pixels is rounded the other way by
    // the legacy container (one pixel; docs/MIGRATION_TOOL.md).
    Text(text = "centred", modifier = Modifier.width(Dp(80.0)))
    Text(text = "a longer line of text", modifier = Modifier.width(Dp(200.0)))
  }
}
@Composable fun pair_RowSpaced() {
  Row(
    width = Constraint.Fill,
    horizontalAlignment = MainAxisAlignment.SpaceBetween,
    verticalAlignment = CrossAxisAlignment.Center,
  ) {
    Text(text = "left")
    Text(text = "right")
  }
}
@Composable fun pair_RowGrow() {
  Row(width = Constraint.Fill) {
    Text(text = "left")
    Spacer(modifier = Modifier.grow(1.0))
    Text(text = "right")
  }
}
@Composable fun pair_RowFlex() {
  Row(width = Constraint.Fill) {
    Text(text = "one", modifier = Modifier.flex(1.0))
    Text(text = "two", modifier = Modifier.flex(2.0))
  }
}
@Composable fun pair_BoxAligned() {
  Box(
    width = Constraint.Fill,
    height = Constraint.Fill,
    margin = Margin(start = Dp(1.0), end = Dp(2.0), top = Dp(3.0), bottom = Dp(4.0)),
    horizontalAlignment = CrossAxisAlignment.End,
    verticalAlignment = CrossAxisAlignment.Center,
  ) {
    Text(text = "centre right")
  }
}
@Composable fun pair_ChildMargin() {
  Column {
    Text(text = "a chain", modifier = Modifier.background(-1).margin(Margin(all = Dp(4.0))).width(Dp(100.0)).height(Dp(20.0)))
  }
}
@Composable fun pair_ScrollColumn() { Column(height = Constraint.Fill, overflow = Overflow.Scroll) { Text(text = "scrolls", modifier = Modifier.animateContentSize()) } }
@Composable fun pair_LazyColumn() { LazyColumn(placeholder = {}, width = Constraint.Fill) { items(listOf("a", "b", "c")) { Text(text = it) } } }
@Composable fun pair_LazyRow() { LazyRow(placeholder = {}, height = Constraint.Wrap) { items(listOf("a", "b", "c")) { Text(text = it) } } }

// Modifiers
// On a Text (a material widget), and on a Box (a layout container): the legacy host did not treat them alike.
@Composable fun pair_BackgroundShaped() {
  Text(text = "shaped", modifier = Modifier.background(-3355444).cornerRadius(8).border(1, -16777216).shadow(2).padding(4))
}
@Composable fun pair_MaterialSize() { Text(text = "sized", modifier = Modifier.size(100, 40)) }
@Composable fun pair_Offset() { Text(text = "offset", modifier = Modifier.offset(2, 3)) }
@Composable fun pair_Rotate() { Text(text = "rotated", modifier = Modifier.rotate(5)) }
@Composable fun pair_Scale() { Text(text = "scaled", modifier = Modifier.scale(110)) }
@Composable fun pair_Alpha() { Text(text = "faded", modifier = Modifier.alpha(50)) }
@Composable fun pair_FillWidthAspect() { Text(text = "fill width", modifier = Modifier.fillWidth().aspectRatio(1.5f)) }
@Composable fun pair_Corners() {
  Text(text = "corners", modifier = Modifier.background(-3355444).fillMaxHeight().cornerRadiusEach(1, 2, 3, 4).paddingEach(1, 2, 3, 4))
}
@Composable fun pair_FillMaxSize() { Text(text = "max size", modifier = Modifier.fillMaxSize()) }
@Composable fun pair_BoxModifiers() {
  Box(modifier = Modifier.background(-3355444).cornerRadius(8).offset(2, 3).alpha(50)) { Text(text = "box") }
}
