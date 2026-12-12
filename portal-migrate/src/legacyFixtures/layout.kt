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
import dev.keliver.material.compose.Text
import dev.keliver.material.compose.animateContentSize
import dev.keliver.material.compose.background
import dev.keliver.ui.Dp
import dev.keliver.ui.Margin

/**
 * MS4-31's M5 fixture, part 2: every RedwoodLayout rule the tool converts into something the portal reads (margin,
 * Constraint, both alignments, flex and grow, a child chain with background and margin) in one Style B screen.
 * Since MS4-29c an Overflow.Scroll column, a LazyColumn and a LazyRow with `items` content, and animateContentSize()
 * are here too: the portal reads their output (a refreshable list is the one case still reported).
 */
@Composable
fun LayoutScreen(b: LayoutBindings) {
  Column(
    width = Constraint.Fill,
    margin = Margin(horizontal = Dp(16.0), vertical = Dp(8.0)),
    horizontalAlignment = CrossAxisAlignment.Center,
    verticalAlignment = MainAxisAlignment.SpaceBetween,
  ) {
    Row(
      height = Constraint.Fill,
      horizontalAlignment = MainAxisAlignment.SpaceBetween,
      verticalAlignment = CrossAxisAlignment.Center,
    ) {
      Text(text = "left")
      Spacer(modifier = Modifier.grow(1.0))
      Text(text = "right", modifier = Modifier.flex(2.0))
    }
    Box(
      width = Constraint.Fill,
      height = Constraint.Fill,
      margin = Margin(start = Dp(1.0), end = Dp(2.0), top = Dp(3.0), bottom = Dp(4.0)),
      horizontalAlignment = CrossAxisAlignment.End,
      verticalAlignment = CrossAxisAlignment.Center,
    ) {
      Text(text = "centre right")
    }
    Spacer(width = Dp(8.0), height = Dp(4.0))
    Text(
      text = "a chain",
      modifier = Modifier.background(-1).margin(Margin(all = Dp(4.0))).width(Dp(100.0)).height(Dp(20.0)).shrink(1.0),
    )
    Text(text = "sized", modifier = Modifier.size(Dp(10.0), Dp(20.0)))
    // MS4-29c: a scrolling container, a lazy column and row (item content over a list), animateContentSize.
    Column(overflow = Overflow.Scroll) {
      Text(text = "scrolls", modifier = Modifier.animateContentSize())
    }
    LazyColumn(width = Constraint.Fill) {
      items(b.names) { Text(text = it) }
    }
    LazyRow(height = Constraint.Fill) {
      items(b.names) { Text(text = it) }
    }
  }
}

interface LayoutBindings {
  val names: List<String>
}
