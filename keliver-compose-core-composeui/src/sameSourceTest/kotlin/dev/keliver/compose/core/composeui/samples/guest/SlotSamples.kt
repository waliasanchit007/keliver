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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.BoxWithConstraints
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.filled.Search
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.FloatingActionButton
import dev.keliver.compose.material3.HorizontalDivider
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.ListItem
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TopAppBar
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

// MS4-09's same-source samples (slots that take a value, nullable slots, a slot that places a
// composable). The guest copy differs only in imports (SameSourceFilesTest.onlyImportsDiffer).

/** `Scaffold`: a top bar, a FAB, and content that applies the host's `innerPadding` (K6, no round trip). */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ScaffoldScreen(onOpen: () -> Unit) {
  Scaffold(
    topBar = { TopAppBar(title = { Text("Inbox") }) },
    floatingActionButton = {
      FloatingActionButton(onClick = onOpen) { Icon(Icons.Filled.Search, contentDescription = "Search") }
    },
  ) { innerPadding ->
    Column(Modifier.padding(innerPadding).fillMaxSize().background(Color(0xFFF3EDF7))) {
      Text("First line under the bar", Modifier.padding(16.dp))
      Text("Second line", Modifier.padding(horizontal = 16.dp))
    }
  }
}

/** `BoxWithConstraints`: content that reads the measured size (K6: one round trip for the constraints). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ConstraintsPanel() {
  BoxWithConstraints(Modifier.fillMaxSize()) {
    val width = maxWidth
    val height = maxHeight
    Column(Modifier.padding(8.dp)) {
      Text(if (width > 300.dp) "Wide: ${width.value.toInt()} x ${height.value.toInt()}" else "Narrow")
      Box(Modifier.width(width / 2).height(height / 8).background(Color(0xFF6750A4)))
    }
  }
}

/** `ListItem` with and without its optional slots (K4: the present flag decides the leading space). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ListItems() {
  Column(Modifier.fillMaxWidth()) {
    ListItem(headlineContent = { Text("Headline only") })
    HorizontalDivider()
    ListItem(
      headlineContent = { Text("All slots") },
      overlineContent = { Text("Overline") },
      supportingContent = { Text("Supporting text") },
      leadingContent = { Icon(Icons.Filled.Search, contentDescription = null) },
      trailingContent = { Text("12") },
    )
    HorizontalDivider()
    ListItem(headlineContent = { Text("Leading only") }, leadingContent = { Icon(Icons.Filled.Search, contentDescription = null) })
  }
}

/** `BasicTextField` with a `decorationBox` that places the real field (K8: a placeholder the host fills). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DecoratedField() {
  var text by remember { mutableStateOf("Hello") }
  BasicTextField(
    value = text,
    onValueChange = { text = it },
    modifier = Modifier.fillMaxWidth().padding(16.dp),
    decorationBox = { innerTextField ->
      Row(Modifier.border(1.dp, Color(0xFF79747E), RoundedCornerShape(8.dp)).padding(12.dp)) {
        Icon(Icons.Filled.Search, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.fillMaxWidth()) { innerTextField() }
      }
    },
  )
}

/** `Scaffold` whose content is a lazy list that takes `innerPadding` as its `contentPadding` (K6: resolved on the host, no prediction). */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ScaffoldList() {
  Scaffold(topBar = { TopAppBar(title = { Text("Lazy") }) }) { innerPadding ->
    LazyColumn(contentPadding = innerPadding) {
      items(12) { index -> Text("Row $index", Modifier.padding(16.dp)) }
    }
  }
}

/** Arithmetic on `innerPadding`: the guest reads the values the host reports (zero until then), and lays out with them. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ScaffoldArithmetic() {
  Scaffold(topBar = { TopAppBar(title = { Text("Bar") }) }) { innerPadding ->
    val top = innerPadding.calculateTopPadding()
    Column(Modifier.padding(innerPadding).fillMaxSize()) {
      Text("Top padding: ${top.value.toInt()}")
      Spacer(Modifier.height(top / 2))
      Box(Modifier.height(8.dp).fillMaxWidth().background(Color(0xFF6750A4)))
    }
  }
}
