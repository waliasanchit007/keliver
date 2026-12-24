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
import dev.keliver.compose.foundation.layout.add
import dev.keliver.compose.foundation.layout.consumeWindowInsets
import dev.keliver.compose.foundation.layout.displayCutout
import dev.keliver.compose.foundation.layout.exclude
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.ime
import dev.keliver.compose.foundation.layout.imePadding
import dev.keliver.compose.foundation.layout.navigationBars
import dev.keliver.compose.foundation.layout.navigationBarsPadding
import dev.keliver.compose.foundation.layout.only
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.safeDrawing
import dev.keliver.compose.foundation.layout.safeDrawingPadding
import dev.keliver.compose.foundation.layout.statusBars
import dev.keliver.compose.foundation.layout.statusBarsPadding
import dev.keliver.compose.foundation.layout.systemBars
import dev.keliver.compose.foundation.layout.systemBarsPadding
import dev.keliver.compose.foundation.layout.union
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.layout.windowInsetsBottomHeight
import dev.keliver.compose.foundation.layout.windowInsetsEndWidth
import dev.keliver.compose.foundation.layout.windowInsetsPadding
import dev.keliver.compose.foundation.layout.windowInsetsStartWidth
import dev.keliver.compose.foundation.layout.windowInsetsTopHeight
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.rememberModalBottomSheetState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/**
 * Window insets with Compose's own names (docs/COMPOSE_GENERATOR_DESIGN.md §46): the inset modifiers, the combinators, the inset
 * spacers, consumption and a Scaffold's contentWindowInsets. The guest copy differs from the native one in its imports only
 * (`WindowInsetsTest`): the pixels equal Compose's, with the insets the harness injects.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InsetsPanel() {
  Column(Modifier.fillMaxSize().background(Color.LightGray)) {
    Row(Modifier.weight(1f)) {
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).statusBarsPadding().background(Color.Red))
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).navigationBarsPadding().background(Color.Green))
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).systemBarsPadding().background(Color.Blue))
    }
    Row(Modifier.weight(1f)) {
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).imePadding().background(Color.Yellow))
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).safeDrawingPadding().background(Color.Magenta))
      Box(
        Modifier.weight(1f).fillMaxSize().background(Color.Gray)
          .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars)).background(Color.Cyan),
      )
    }
    Row(Modifier.weight(1f)) {
      Box(
        Modifier.weight(1f).fillMaxSize().background(Color.Gray)
          .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).background(Color.Red),
      )
      Box(
        Modifier.weight(1f).fillMaxSize().background(Color.Gray)
          .windowInsetsPadding(WindowInsets.statusBars.add(WindowInsets(left = 6.dp, top = 4.dp))).background(Color.Green),
      )
      Box(
        Modifier.weight(1f).fillMaxSize().background(Color.Gray)
          .windowInsetsPadding(WindowInsets.systemBars.exclude(WindowInsets.statusBars)).background(Color.Blue),
      )
    }
    Row(Modifier.weight(1f)) {
      // Consumed insets are not applied twice below.
      Box(
        Modifier.weight(1f).fillMaxSize().background(Color.Gray)
          .consumeWindowInsets(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.systemBars).background(Color.Yellow),
      )
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).windowInsetsPadding(WindowInsets(left = 5, top = 7, right = 3, bottom = 9)).background(Color.Magenta))
      Box(Modifier.weight(1f).fillMaxSize().background(Color.Gray).windowInsetsPadding(WindowInsets.displayCutout).background(Color.Cyan))
    }
    Row(Modifier.height(30.dp).fillMaxWidth()) {
      Box(Modifier.windowInsetsStartWidth(WindowInsets.displayCutout).fillMaxSize().background(Color.Red))
      Box(Modifier.weight(1f).fillMaxSize().background(Color.White))
      Box(Modifier.windowInsetsEndWidth(WindowInsets.displayCutout).fillMaxSize().background(Color.Green))
    }
    Row(Modifier.fillMaxWidth()) {
      Box(Modifier.width(60.dp).windowInsetsTopHeight(WindowInsets.statusBars).background(Color.Blue))
      Box(Modifier.width(60.dp).windowInsetsBottomHeight(WindowInsets.navigationBars).background(Color.Red))
      Box(Modifier.width(60.dp).windowInsetsBottomHeight(WindowInsets.ime).background(Color.Green))
    }
  }
}

/** A sheet whose content takes the navigation bar's insets (or none): `contentWindowInsets` is a composable lambda. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InsetsSheet(zero: Boolean) {
  ModalBottomSheet(
    onDismissRequest = {},
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    contentWindowInsets = { if (zero) WindowInsets(0) else WindowInsets.navigationBars.union(WindowInsets.ime) },
  ) {
    Box(Modifier.fillMaxWidth().height(80.dp).background(Color.Red))
  }
}

/**
 * A Scaffold under the system bars. Compose's Scaffold does NOT consume the insets it turns into padding: the content says so,
 * with `consumeWindowInsets(padding)` (Compose's own sample), or a `systemBarsPadding` below it pads a second time. The left half
 * does not consume, the right half is the standard line with the keyboard on top.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InsetsScaffold(contentInsets: Boolean) {
  Scaffold(
    contentWindowInsets = if (contentInsets) WindowInsets(0) else WindowInsets.safeDrawing,
    topBar = { Box(Modifier.fillMaxWidth().height(20.dp).background(Color.Red)) },
    content = { padding ->
      Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).padding(padding).fillMaxSize().systemBarsPadding().background(Color.Blue)) { Text("x") }
        Box(Modifier.weight(1f).padding(padding).consumeWindowInsets(padding).fillMaxSize().imePadding().background(Color.Green))
      }
    },
  )
}
