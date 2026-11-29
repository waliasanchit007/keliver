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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.focusable
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.FlowColumn
import dev.keliver.compose.foundation.layout.FlowRow
import dev.keliver.compose.foundation.layout.IntrinsicSize
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.aspectRatio
import dev.keliver.compose.foundation.layout.defaultMinSize
import dev.keliver.compose.foundation.layout.fillMaxHeight
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.heightIn
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.requiredHeight
import dev.keliver.compose.foundation.layout.requiredSize
import dev.keliver.compose.foundation.layout.requiredWidth
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.sizeIn
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.layout.widthIn
import dev.keliver.compose.foundation.layout.wrapContentHeight
import dev.keliver.compose.foundation.layout.wrapContentSize
import dev.keliver.compose.foundation.layout.wrapContentWidth
import dev.keliver.compose.foundation.selection.selectable
import dev.keliver.compose.foundation.selection.selectableGroup
import dev.keliver.compose.foundation.selection.toggleable
import dev.keliver.compose.foundation.selection.triStateToggleable
import dev.keliver.compose.foundation.text.BasicText
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.state.ToggleableState
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-12's sample: the foundation names that need no host state: FlowRow and FlowColumn, BasicText,
 * the sizing modifiers (wrapContent*, required*, *In, defaultMinSize, aspectRatio, IntrinsicSize),
 * selectable, toggleable, triStateToggleable and focusable.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun FoundationPanel(tags: List<String>, options: List<String>, onPick: (Int) -> Unit) {
  var picked by remember { mutableIntStateOf(0) }
  var agreed by remember { mutableStateOf(false) }
  var tri by remember { mutableStateOf(ToggleableState.Off) }
  Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    FlowRow(
      Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      for (tag in tags) {
        Box(Modifier.background(Color(0xFFE8DEF8)).padding(horizontal = 8.dp, vertical = 4.dp)) { BasicText(tag) }
      }
    }
    FlowColumn(
      Modifier.height(64.dp).fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(2.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      itemHorizontalAlignment = Alignment.CenterHorizontally,
      maxItemsInEachColumn = 3,
    ) {
      for (tag in tags) {
        Box(Modifier.background(Color(0xFFD0BCFF)).padding(4.dp)) { BasicText(tag, maxLines = 1) }
      }
    }
    // IntrinsicSize: the row is as tall as its tallest child, and the divider fills that height.
    Row(Modifier.height(IntrinsicSize.Min).background(Color(0xFFF7F2FA))) {
      Box(Modifier.width(IntrinsicSize.Max).padding(4.dp)) { BasicText("Intrinsic width") }
      Box(Modifier.width(2.dp).fillMaxHeight().background(Color(0xFF625B71)))
      Box(Modifier.padding(4.dp)) { BasicText("Line one\nLine two") }
    }
    Row(Modifier.fillMaxWidth().height(40.dp).background(Color(0xFFEEEEEE))) {
      Box(Modifier.size(20.dp).wrapContentSize(Alignment.BottomEnd).requiredSize(30.dp).background(Color(0xFF6750A4)))
      Box(Modifier.width(60.dp).wrapContentWidth(Alignment.End).requiredWidth(40.dp).height(20.dp).background(Color(0xFF7D5260)))
      Box(Modifier.width(60.dp).height(40.dp).wrapContentHeight(Alignment.Bottom).requiredHeight(20.dp).width(20.dp).background(Color(0xFF625B71)))
      Box(Modifier.widthIn(min = 30.dp, max = 50.dp).heightIn(min = 10.dp, max = 30.dp).fillMaxWidth().fillMaxHeight().background(Color(0xFFB3261E)))
      Box(Modifier.sizeIn(minWidth = 24.dp, minHeight = 12.dp, maxWidth = 80.dp, maxHeight = 36.dp).defaultMinSize(minWidth = 40.dp).background(Color(0xFF386A20)))
    }
    Box(Modifier.fillMaxWidth(0.5f).aspectRatio(2f).background(Color(0xFF0061A4)))
    Column(Modifier.selectableGroup()) {
      for ((i, option) in options.withIndex()) {
        Box(
          Modifier.fillMaxWidth()
            .background(if (i == picked) Color(0xFFE8DEF8) else Color(0xFFFFFFFF))
            .selectable(selected = i == picked, onClick = {
              picked = i
              onPick(i)
            })
            .padding(8.dp),
        ) { BasicText(option) }
      }
    }
    Row {
      Box(
        Modifier.size(24.dp)
          .background(if (agreed) Color(0xFF6750A4) else Color(0xFFCAC4D0))
          .toggleable(value = agreed, onValueChange = { agreed = it }),
      )
      Box(
        Modifier.size(24.dp)
          .background(
            when (tri) {
              ToggleableState.On -> Color(0xFF386A20)
              ToggleableState.Off -> Color(0xFFCAC4D0)
              else -> Color(0xFF7D5260)
            },
          )
          .triStateToggleable(
            state = tri,
            onClick = { tri = if (tri == ToggleableState.Off) ToggleableState.On else ToggleableState.Off },
          ),
      )
      Box(Modifier.size(24.dp).background(Color(0xFFCAC4D0)).focusable())
    }
  }
}
