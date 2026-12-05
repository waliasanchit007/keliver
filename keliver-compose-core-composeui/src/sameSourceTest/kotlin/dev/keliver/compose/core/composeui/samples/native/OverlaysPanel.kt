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
package dev.keliver.compose.core.composeui.samples.native

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * MS4-18: an open `DropdownMenu` with every styling argument that crosses, anchored in a 200 dp box (the corpus's
 * explicit sample is closed, so its styling is seen here), with an enabled and a disabled item.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3OpenMenu() {
  Box(Modifier.size(200.dp, 200.dp)) {
    DropdownMenu(
      expanded = true,
      onDismissRequest = {},
      shape = RoundedCornerShape(8.dp),
      containerColor = Color(0xFFFFE0B2),
      tonalElevation = 16.dp,
      shadowElevation = 16.dp,
      border = BorderStroke(1.dp, Color(0xFF3366CC)),
    ) {
      DropdownMenuItem(text = { Text("Edit") }, onClick = {})
      DropdownMenuItem(text = { Text("Delete") }, onClick = {}, enabled = false)
    }
  }
}

/**
 * MS4-18: a `ModalBottomSheet` on a `SheetState` the screen holds. The sheet's button sends `hide()` and the page's
 * sends `show()`, each through the state; the page shows what the state reads (`isVisible`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SheetCommands() {
  val state = rememberModalBottomSheetState()
  val scope = rememberCoroutineScope()
  Column {
    Text("visible: ${state.isVisible}")
    Button(onClick = { scope.launch { state.show() } }) { Text("Show") }
  }
  ModalBottomSheet(onDismissRequest = {}, sheetState = state) {
    Text("Sheet body")
    Button(onClick = { scope.launch { state.hide() } }) { Text("Hide") }
  }
}
