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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.animation.AnimatedContent
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.filled.Home
import dev.keliver.compose.material.icons.filled.Menu
import dev.keliver.compose.material.icons.filled.Person
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.HorizontalDivider
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.IconButton
import dev.keliver.compose.material3.NavigationBar
import dev.keliver.compose.material3.NavigationBarItem
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.material3.TopAppBar
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.clip
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.window.Dialog

// Three screens of the shapes real apps have, as ordinary guest Compose code, for HonestWeightsTest: the depth a screen reaches
// when its author nests sections, and when navigation, a scaffold, a pager and a list of cards stack up, with a dialog on top.
// Not in `samples/guest`: that directory holds exactly the files the portal's ingest test checks.

/** A settings-like screen whose deepest path is about 25 widgets, each with two or three modifiers: sections nested in sections. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DeepSectionsScreen() {
  Surface(Modifier.fillMaxSize().padding(8.dp)) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
      Card(Modifier.fillMaxWidth().padding(4.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
          Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF6750A4)))
            Column(Modifier.width(240.dp).padding(start = 8.dp)) {
              Section("Account") {
                Section("Profile") {
                  Section("Contact") {
                    Section("Addresses") {
                      Section("Home") {
                        Section("Delivery") {
                          Section("Instructions") {
                            Section("Gate") {
                              Row(Modifier.fillMaxWidth().padding(4.dp)) {
                                Box(Modifier.size(16.dp).clip(CircleShape).background(Color(0xFF7D5260)))
                                Text("Ring twice", Modifier.padding(start = 8.dp).clickable {})
                              }
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
  Card(Modifier.fillMaxWidth().padding(4.dp).border(1.dp, Color(0xFFCAC4D0), RoundedCornerShape(8.dp))) {
    Column(Modifier.fillMaxWidth().padding(8.dp).background(Color(0xFFF7F2FA))) {
      Text(title, Modifier.fillMaxWidth().padding(bottom = 4.dp))
      content()
    }
  }
}

/**
 * A navigated screen: the destinations switch in an `AnimatedContent` (what a navigation host does on the guest; the protocol has no
 * widget of its own for it), around a `Scaffold` with a top bar and a navigation bar, around a `HorizontalPager` of tabs, each a
 * `LazyColumn` of cards with nested rows and columns.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun NavigatedPagerScreen() {
  var destination by remember { mutableIntStateOf(0) }
  AnimatedContent(targetState = destination, modifier = Modifier.fillMaxSize(), label = "destinations") { shown ->
    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text("Orders, tab $shown") },
          navigationIcon = { IconButton(onClick = { destination = 0 }) { Icon(Icons.Filled.Menu, contentDescription = "Menu") } },
        )
      },
      bottomBar = {
        NavigationBar {
          NavigationBarItem(selected = shown == 0, onClick = { destination = 0 }, icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Home") })
          NavigationBarItem(selected = shown == 1, onClick = { destination = 1 }, icon = { Icon(Icons.Filled.Person, null) }, label = { Text("Me") })
        }
      },
    ) { innerPadding ->
      HorizontalPager(state = rememberPagerState { 3 }, modifier = Modifier.padding(innerPadding).fillMaxSize()) { page ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          items(20) { index -> OrderCard(page, index) }
        }
      }
    }
  }
}

@Composable
private fun OrderCard(page: Int, index: Int) {
  Card(Modifier.fillMaxWidth().clickable {}) {
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF625B71)))
        Column(Modifier.padding(start = 12.dp)) {
          Text("Order ${page * 100 + index}", Modifier.padding(bottom = 2.dp))
          Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("3 items")
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFFE8DEF8)).padding(horizontal = 6.dp)) { Text("Shipped") }
          }
        }
      }
      HorizontalDivider(Modifier.padding(vertical = 8.dp))
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Total")
        Text("42.00")
      }
    }
  }
}

/** [NavigatedPagerScreen] with a confirmation dialog open over it. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DialogOverPagerScreen() {
  Box(Modifier.fillMaxSize()) {
    NavigatedPagerScreen()
    Dialog(onDismissRequest = {}) {
      Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(24.dp)) {
          Text("Cancel this order?", Modifier.padding(bottom = 8.dp))
          Text("The items go back to the shelf.", Modifier.padding(bottom = 16.dp))
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = {}) { Text("Keep") }
            Button(onClick = {}, modifier = Modifier.padding(start = 8.dp)) { Text("Cancel order") }
          }
        }
      }
    }
  }
}
