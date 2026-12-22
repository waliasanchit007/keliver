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
import dev.keliver.layout.compose.Box
import dev.keliver.layout.compose.Column
import dev.keliver.layout.compose.Row
import dev.keliver.material.compose.Divider
import dev.keliver.material.compose.ListItem
import dev.keliver.material.compose.Text
import dev.keliver.material.compose.VerticalDivider
import dev.keliver.material.compose.aspectRatio
import dev.keliver.material.compose.background
import dev.keliver.material.compose.cornerRadiusEach
import dev.keliver.material.compose.fillMaxHeight
import dev.keliver.material.compose.fillMaxSize
import dev.keliver.material.compose.fillWidth
import dev.keliver.material.compose.paddingEach

// MS4-31, review fix 1: the same widgets as the `fill-in-wrapping-parent` and `listitem-width` pairs, each in a parent that
// HAS a size (`Fill`). The document says nothing differs there; each of these is held to equal (no table row), so a
// move in the fill behaviour cannot hide behind the wrapping-parent rows' wide bounds.
@Composable fun pair_DividerSized() { Column(width = Constraint.Fill) { Text(text = "above"); Divider(thickness = 2); Text(text = "below") } }
@Composable fun pair_VerticalDividerSized() {
  Row(width = Constraint.Fill, height = Constraint.Fill) { Text(text = "left"); VerticalDivider(thickness = 1); Text(text = "right") }
}
@Composable fun pair_FillWidthAspectSized() {
  Column(width = Constraint.Fill) { Text(text = "fill width", modifier = Modifier.fillWidth().aspectRatio(1.5f)) }
}
@Composable fun pair_CornersSized() {
  Column(width = Constraint.Fill, height = Constraint.Fill) {
    Text(text = "corners", modifier = Modifier.background(-3355444).fillMaxHeight().cornerRadiusEach(1, 2, 3, 4).paddingEach(1, 2, 3, 4))
  }
}
@Composable fun pair_FillMaxSizeSized() { Box(width = Constraint.Fill, height = Constraint.Fill) { Text(text = "max size", modifier = Modifier.fillMaxSize()) } }
@Composable fun pair_ListItemSized() {
  Column(width = Constraint.Fill) {
    ListItem(headline = "Item", supporting = "a line", overline = "over", leadingIcon = "Home", trailingIcon = "ArrowForward", onClick = {})
  }
}
