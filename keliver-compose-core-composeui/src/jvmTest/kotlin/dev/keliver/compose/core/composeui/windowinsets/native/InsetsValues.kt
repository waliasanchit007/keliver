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
package dev.keliver.compose.core.composeui.windowinsets.native

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * The `*Defaults` insets as values (with `only` and `exclude`) and `asPaddingValues()` as a list's `contentPadding` and a modifier's
 * padding (docs/COMPOSE_GENERATOR_DESIGN.md §46). The guest copy differs from the native one in its imports only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InsetsValues() {
  Column(Modifier.fillMaxSize().background(Color.LightGray)) {
    Row(Modifier.weight(1f)) {
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).windowInsetsPadding(TopAppBarDefaults.windowInsets).background(Color.Red))
      Box(
        Modifier.weight(1f).fillMaxSize().background(Color.Gray)
          .windowInsetsPadding(ScaffoldDefaults.contentWindowInsets.exclude(WindowInsets.statusBars)).background(Color.Green),
      )
      Box(
        Modifier.weight(1f).fillMaxSize().background(Color.Gray)
          .windowInsetsPadding(NavigationBarDefaults.windowInsets.only(WindowInsetsSides.Bottom)).background(Color.Blue),
      )
    }
    Row(Modifier.weight(1f)) {
      LazyColumn(Modifier.weight(1f).fillMaxSize().background(Color.Gray), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        items(30) { Box(Modifier.fillMaxWidth().height(10.dp).padding(1.dp).background(Color.Magenta)) }
      }
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).padding(WindowInsets.safeDrawing.asPaddingValues()).background(Color.Cyan))
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).padding(WindowInsets.ime.asPaddingValues()).background(Color.Yellow))
    }
  }
}
