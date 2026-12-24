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
package dev.keliver.compose.core.composeui.baselines.native

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFrom
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Texts of a Row on one baseline. The guest copy differs from the native one in its imports only (`BaselinesTest`). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AlignPanel(aligned: Boolean) {
  Column {
    // A price and its unit.
    Row {
      Text("₹1,250", if (aligned) Modifier.alignByBaseline() else Modifier, fontSize = 32.sp)
      Text("per unit", if (aligned) Modifier.alignByBaseline() else Modifier, fontSize = 12.sp)
    }
    // Three font sizes, by the line's name.
    Row(Modifier.fillMaxWidth().background(Color.LightGray)) {
      Text("Ag", if (aligned) Modifier.alignBy(FirstBaseline) else Modifier, fontSize = 12.sp)
      Text("Ag", if (aligned) Modifier.alignBy(FirstBaseline) else Modifier, fontSize = 20.sp)
      Text("Ag", if (aligned) Modifier.alignBy(FirstBaseline).padding(top = 6.dp) else Modifier, fontSize = 36.sp)
      Box(Modifier.size(8.dp).align(Alignment.Bottom).background(Color.Red))
    }
    // Two lines: the first line's baseline on one side, the last line's on the other.
    Row {
      Text("Two lines\nof text", if (aligned) Modifier.alignBy(LastBaseline) else Modifier, fontSize = 14.sp)
      Text("last", if (aligned) Modifier.alignByBaseline() else Modifier, fontSize = 24.sp)
    }
    Card(Modifier.padding(4.dp)) {
      Row(Modifier.padding(8.dp)) {
        Text("Card", if (aligned) Modifier.weight(1f).alignByBaseline() else Modifier.weight(1f), fontSize = 18.sp)
        Text("9.75%", if (aligned) Modifier.alignByBaseline() else Modifier, fontSize = 28.sp)
      }
    }
    LazyRow {
      items(4) { index ->
        Row(Modifier.padding(end = 6.dp)) {
          Text("$index", if (aligned) Modifier.alignByBaseline() else Modifier, fontSize = 26.sp)
          Text("yr", if (aligned) Modifier.alignBy(FirstBaseline) else Modifier, fontSize = 11.sp)
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun FlowPanel(aligned: Boolean) {
  FlowRow(Modifier.width(120.dp)) {
    listOf(30, 12, 18, 24, 11).forEach { size ->
      Text("Ag$size", if (aligned) Modifier.alignByBaseline() else Modifier, fontSize = size.sp)
    }
    Text("x", if (aligned) Modifier.alignBy(LastBaseline) else Modifier, fontSize = 40.sp)
  }
}

/** Distances from a text's baseline: `paddingFromBaseline` and `paddingFrom`, in dp and in sp, with their defaults. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PaddingPanel() {
  Column {
    Text("Title", Modifier.background(Color.Yellow).paddingFromBaseline(top = 32.dp, bottom = 12.dp), fontSize = 18.sp)
    Text("In sp", Modifier.background(Color.Cyan).paddingFromBaseline(top = 28.sp, bottom = 10.sp))
    Text("Top only", Modifier.background(Color.Yellow).paddingFromBaseline(top = 26.dp))
    Text("Bottom only", Modifier.background(Color.Cyan).paddingFromBaseline(bottom = 16.sp))
    Text("Two lines\nfrom the first", Modifier.background(Color.Yellow).paddingFrom(FirstBaseline, before = 24.dp, after = 40.dp))
    Text("Two lines\nfrom the last", Modifier.background(Color.Cyan).paddingFrom(LastBaseline, before = 44.sp, after = 14.sp))
    // Less than the text needs: no padding is added.
    Text("Too little", Modifier.background(Color.Yellow).paddingFrom(FirstBaseline, before = 2.dp))
    Row {
      Card { Text("In a card", Modifier.paddingFromBaseline(top = 30.dp, bottom = 9.dp).padding(horizontal = 6.dp)) }
      LazyRow {
        items(3) { index -> Text("i$index", Modifier.paddingFromBaseline(top = (20 + 6 * index).dp).padding(end = 4.dp)) }
      }
    }
  }
}
