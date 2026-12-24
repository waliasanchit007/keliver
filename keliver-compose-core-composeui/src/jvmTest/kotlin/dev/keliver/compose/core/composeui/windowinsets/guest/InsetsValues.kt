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
package dev.keliver.compose.core.composeui.windowinsets.guest

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.WindowInsets
import dev.keliver.compose.foundation.layout.WindowInsetsSides
import dev.keliver.compose.foundation.layout.asPaddingValues
import dev.keliver.compose.foundation.layout.exclude
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.ime
import dev.keliver.compose.foundation.layout.navigationBars
import dev.keliver.compose.foundation.layout.only
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.safeDrawing
import dev.keliver.compose.foundation.layout.statusBars
import dev.keliver.compose.foundation.layout.windowInsetsPadding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.NavigationBarDefaults
import dev.keliver.compose.material3.ScaffoldDefaults
import dev.keliver.compose.material3.TopAppBarDefaults
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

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
