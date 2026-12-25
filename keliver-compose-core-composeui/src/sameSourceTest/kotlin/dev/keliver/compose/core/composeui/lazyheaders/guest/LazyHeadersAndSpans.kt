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
package dev.keliver.compose.core.composeui.lazyheaders.guest

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.lazy.LazyRow
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.GridItemSpan
import dev.keliver.compose.foundation.lazy.grid.LazyGridState
import dev.keliver.compose.foundation.lazy.grid.LazyHorizontalGrid
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

// Sticky headers and grid spans (design §56) as same-source pairs. The native copy differs only in its imports.

/** [sections] of one sticky header and [rows] rows of 40 dp; [top] of content padding before them. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SectionedList(state: LazyListState, sections: Int, rows: Int, top: Int) {
  LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(top = top.dp)) {
    item(contentType = "intro") { Text("Intro", Modifier.height(40.dp)) }
    repeat(sections) { s ->
      stickyHeader(key = "header $s", contentType = "header") { index ->
        Text("Header $s at $index", Modifier.fillMaxWidth().height(40.dp).background(Color.LightGray))
      }
      items(rows, key = { "$s.$it" }, contentType = { "row" }) { Text("Row $s.$it", Modifier.height(40.dp)) }
    }
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SectionedRow(state: LazyListState, sections: Int, cards: Int) {
  LazyRow(Modifier.fillMaxSize(), state = state) {
    repeat(sections) { s ->
      stickyHeader { Text("Header $s", Modifier.width(80.dp).height(40.dp).background(Color.LightGray)) }
      items(cards) { Text("Card $s.$it", Modifier.width(80.dp).height(40.dp)) }
    }
  }
}

/** A grid of sections: a sticky header over [cells] items of 40 dp, the first of them two cells wide. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SectionedGrid(state: LazyGridState, sections: Int, cells: Int) {
  LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), state = state) {
    repeat(sections) { s ->
      stickyHeader { Text("Header $s", Modifier.height(40.dp).background(Color.LightGray)) }
      items(cells, span = { GridItemSpan(if (it == 0) 2 else 1) }) { Text("Cell $s.$it", Modifier.fillMaxWidth().height(40.dp)) }
    }
  }
}

/** Every kind of span in one grid: a whole line, a number, the rest of the line, and none. [wide] items of 7 take two cells. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SpanGrid(state: LazyGridState, columns: GridCells, items: Int, wide: Int) {
  LazyVerticalGrid(columns, Modifier.fillMaxSize(), state = state) {
    item(span = { GridItemSpan(maxLineSpan) }) { Text("Title", Modifier.fillMaxWidth().height(40.dp)) }
    items(items, span = { GridItemSpan(if (it % 7 < wide) 2 else 1) }) { Text("Cell $it", Modifier.fillMaxWidth().height(40.dp)) }
    item { Text("Total", Modifier.fillMaxWidth().height(40.dp)) }
    item(span = { GridItemSpan(maxCurrentLineSpan) }) { Text("Rest", Modifier.fillMaxWidth().height(40.dp)) }
    item(span = { GridItemSpan(maxOf(1, maxLineSpan / 2)) }) { Text("Half", Modifier.fillMaxWidth().height(40.dp)) }
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SpanColumns(state: LazyGridState, items: Int) {
  LazyHorizontalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), state = state) {
    items(items, span = { GridItemSpan(if (it % 5 == 0) maxLineSpan else 1) }) { Text("Cell $it", Modifier.width(70.dp).height(40.dp)) }
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SpanStaggered(items: Int) {
  LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2), Modifier.fillMaxSize()) {
    item(span = StaggeredGridItemSpan.FullLine) { Text("Title", Modifier.fillMaxWidth().height(40.dp)) }
    items(items, span = { if (it % 5 == 0) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane }) {
      Text("Cell $it", Modifier.fillMaxWidth().height(if (it % 3 == 0) 60.dp else 40.dp))
    }
  }
}
