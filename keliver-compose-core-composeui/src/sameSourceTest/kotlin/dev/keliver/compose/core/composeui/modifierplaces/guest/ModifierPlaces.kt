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
package dev.keliver.compose.core.composeui.modifierplaces.guest

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyRow
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

// A parent scope's modifiers after, before and between other modifiers (design §35), as same-source pairs. The guest copy
// differs only in its imports.

/** `fillParentMaxWidth`, `Height` and `Size` in a list's items, at the place [case] names. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun FillParentPanel(case: String) {
  when (case) {
    "column-padding-before-width" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.padding(8.dp).fillParentMaxWidth().height(40.dp).background(Color.Red)) }
      item { Box(Modifier.background(Color.Blue).height(20.dp).fillParentMaxWidth()) }
    }
    "column-padding-after-width" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.fillParentMaxWidth().padding(8.dp).height(40.dp).background(Color.Red)) }
      item { Box(Modifier.background(Color.Blue).height(20.dp).fillParentMaxWidth()) }
    }
    "column-padding-before-width-fraction" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.background(Color.Yellow).padding(8.dp).fillParentMaxWidth(0.5f).height(40.dp).background(Color.Red)) }
    }
    "column-background-before-width-fraction" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.background(Color.Yellow).fillParentMaxWidth(0.5f).background(Color.Red).height(40.dp)) }
    }
    "column-background-after-width-fraction" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.fillParentMaxWidth(0.5f).background(Color.Red).padding(6.dp).background(Color.Yellow).height(40.dp)) }
    }
    "column-padding-before-height-fraction" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.background(Color.Yellow).padding(8.dp).fillParentMaxHeight(0.25f).width(60.dp).background(Color.Red)) }
      item { Box(Modifier.size(30.dp).background(Color.Blue)) }
    }
    "column-padding-before-size-fraction" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.background(Color.Yellow).padding(8.dp).fillParentMaxSize(0.5f).background(Color.Red)) }
      item { Box(Modifier.size(30.dp).background(Color.Blue)) }
    }
    "row-padding-before-width-fraction" -> LazyRow(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.background(Color.Yellow).padding(8.dp).fillParentMaxWidth(0.5f).height(40.dp).background(Color.Red)) }
      item { Box(Modifier.size(30.dp).background(Color.Blue)) }
    }
    "row-padding-after-width-fraction" -> LazyRow(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.background(Color.Yellow).fillParentMaxWidth(0.5f).padding(8.dp).height(40.dp).background(Color.Red)) }
      item { Box(Modifier.size(30.dp).background(Color.Blue)) }
    }
    "row-background-before-height-fraction" -> LazyRow(Modifier.size(180.dp, 220.dp)) {
      item { Box(Modifier.background(Color.Yellow).padding(8.dp).fillParentMaxHeight(0.5f).width(40.dp).background(Color.Red)) }
      item { Box(Modifier.size(30.dp).background(Color.Blue)) }
    }
    // The item's scope from a widget inside another container of the item, as Kotlin resolves it.
    "column-nested-in-the-item" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item {
        Column {
          Box(Modifier.padding(8.dp).fillParentMaxWidth(0.5f).height(40.dp).background(Color.Red))
          Box(Modifier.fillParentMaxWidth(0.75f).height(20.dp).background(Color.Blue))
        }
      }
    }
    // The nearest list's scope, not the outer one's.
    "row-inside-a-column" -> LazyColumn(Modifier.size(180.dp, 220.dp)) {
      item {
        LazyRow(Modifier.size(100.dp, 60.dp)) {
          item { Box(Modifier.padding(4.dp).fillParentMaxWidth(0.5f).height(40.dp).background(Color.Red)) }
          item { Box(Modifier.size(30.dp).background(Color.Blue)) }
        }
      }
    }
  }
}

/** `weight`, `align`, `alignByBaseline` and `matchParentSize` with other modifiers ahead of them. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ParentDataPanel(case: String) {
  when (case) {
    "row-weight" -> Row(Modifier.size(180.dp, 60.dp)) {
      Box(Modifier.background(Color.Yellow).padding(8.dp).weight(1f).height(30.dp).background(Color.Red))
      Box(Modifier.offset(4.dp, 6.dp).weight(2f).background(Color.Blue).height(20.dp))
      Box(Modifier.padding(4.dp).width(20.dp).weight(1f, fill = false).height(20.dp).background(Color.Green))
    }
    "column-weight" -> Column(Modifier.size(60.dp, 180.dp)) {
      Box(Modifier.background(Color.Yellow).padding(8.dp).weight(1f).width(30.dp).background(Color.Red))
      Box(Modifier.offset(4.dp, 6.dp).weight(2f).background(Color.Blue).width(20.dp))
    }
    "row-align" -> Row(Modifier.size(180.dp, 80.dp)) {
      Box(Modifier.background(Color.Yellow).padding(8.dp).align(Alignment.Bottom).size(30.dp).background(Color.Red))
      Box(Modifier.offset(4.dp, 6.dp).align(Alignment.CenterVertically).size(20.dp).background(Color.Blue))
    }
    "column-align" -> Column(Modifier.size(120.dp, 120.dp)) {
      Box(Modifier.background(Color.Yellow).padding(8.dp).align(Alignment.End).size(30.dp).background(Color.Red))
      Box(Modifier.offset(4.dp, 6.dp).align(Alignment.CenterHorizontally).size(20.dp).background(Color.Blue))
    }
    "box-align" -> Box(Modifier.size(120.dp, 120.dp)) {
      Box(Modifier.background(Color.Yellow).padding(8.dp).align(Alignment.BottomEnd).size(30.dp).background(Color.Red))
      Box(Modifier.offset(4.dp, 6.dp).align(Alignment.Center).size(20.dp).background(Color.Blue))
    }
    "row-baseline" -> Row(Modifier.size(180.dp, 120.dp)) {
      Text("Ag", Modifier.background(Color.Yellow).padding(12.dp).alignByBaseline())
      Text("Ag", Modifier.alignByBaseline().padding(top = 30.dp).background(Color.Cyan))
    }
    "box-match-parent" -> Box {
      Box(Modifier.size(120.dp, 80.dp).background(Color.LightGray))
      Box(Modifier.padding(8.dp).matchParentSize().background(Color.Red))
      Box(Modifier.background(Color.Blue).padding(30.dp).matchParentSize().background(Color.Yellow))
      Box(Modifier.size(20.dp).matchParentSize().background(Color.Green))
    }
    // Two of one parent's: Compose takes the first in the chain.
    "box-align-and-match" -> Box {
      Box(Modifier.size(120.dp, 80.dp).background(Color.LightGray))
      Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).matchParentSize().size(30.dp).background(Color.Red))
      Box(Modifier.matchParentSize().padding(20.dp).align(Alignment.TopStart).background(Color.Blue))
    }
  }
}

/** Rows whose `animateItem` comes after a padding and a background, reordered with [step]; the first is taken away. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimatedRowsPanel(step: Int) {
  val rows = when (step) {
    0 -> listOf(0, 1, 2)
    1 -> listOf(0, 3, 1, 2)
    2 -> listOf(3, 1, 2)
    else -> listOf(2, 3, 1)
  }
  LazyColumn(Modifier.size(180.dp, 220.dp)) {
    items(rows.size, key = { rows[it] }) { i ->
      Box(
        Modifier.background(Color.LightGray).padding(6.dp).animateItem().size(120.dp, 30.dp)
          .background(listOf(Color.Red, Color.Blue, Color.Green, Color.Magenta)[rows[i]]),
      )
    }
  }
}
