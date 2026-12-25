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
package dev.keliver.compose.core.composeui.windows.guest

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.BottomSheetDefaults
import dev.keliver.compose.material3.BottomSheetScaffold
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/** Compose's own handle written by the app, with a title under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TitledHandle() {
  ModalBottomSheet(
    onDismissRequest = {},
    dragHandle = {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BottomSheetDefaults.DragHandle()
        Text("The title")
      }
    },
  ) { Text("inside") }
}

/** The handle with the app's own size, shape and colour. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun OwnHandle() {
  ModalBottomSheet(
    onDismissRequest = {},
    dragHandle = {
      BottomSheetDefaults.DragHandle(
        modifier = Modifier.padding(6.dp),
        width = 80.dp,
        height = 10.dp,
        shape = RoundedCornerShape(3.dp),
        color = Color(0xFF8E24AA),
      )
    },
  ) { Text("inside") }
}

/** The handle on a sheet that is part of its screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ScaffoldHandle() {
  BottomSheetScaffold(
    sheetContent = { Text("inside") },
    sheetDragHandle = { BottomSheetDefaults.DragHandle(width = 60.dp, color = Color(0xFF00897B)) },
  ) { Text("the screen") }
}
