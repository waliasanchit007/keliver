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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.BottomSheetScaffold
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.SheetValue
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.material3.rememberBottomSheetScaffoldState
import dev.keliver.compose.material3.rememberStandardBottomSheetState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** A sheet that is part of its screen: the screen's buttons move it, and the scaffold's own place shows a message. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SheetByButtons(start: SheetValue = SheetValue.PartiallyExpanded) {
  val scope = rememberCoroutineScope()
  val scaffoldState = rememberBottomSheetScaffoldState(
    bottomSheetState = rememberStandardBottomSheetState(initialValue = start, skipHiddenState = false),
  )
  val sheet = scaffoldState.bottomSheetState
  var answer by remember { mutableStateOf("none") }
  BottomSheetScaffold(
    scaffoldState = scaffoldState,
    sheetPeekHeight = 90.dp,
    sheetContent = {
      Column(Modifier.fillMaxWidth().height(200.dp)) {
        Text("inside")
        TextButton(onClick = { scope.launch { sheet.partialExpand() } }) { Text("Fold") }
      }
    },
  ) { padding ->
    Column(Modifier.padding(padding)) {
      Text("sheet: ${sheet.currentValue}, visible: ${sheet.isVisible}, going to ${sheet.targetValue}")
      TextButton(onClick = { scope.launch { sheet.expand() } }) { Text("Open") }
      TextButton(onClick = { scope.launch { sheet.hide() } }) { Text("Hide") }
      TextButton(
        onClick = {
          scope.launch {
            sheet.hide()
            answer = scaffoldState.snackbarHostState.showSnackbar("Saved", actionLabel = "Undo").name
          }
        },
      ) { Text("Save") }
      Text("answer: $answer")
    }
  }
}

/** Compose's own state, made by the scaffold itself, and one the screen only names. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SheetWithItsOwnState() {
  val scaffoldState = rememberBottomSheetScaffoldState()
  BottomSheetScaffold(
    scaffoldState = scaffoldState,
    sheetContent = { Text("inside", Modifier.fillMaxWidth().height(200.dp)) },
  ) { Text("sheet: ${scaffoldState.bottomSheetState.currentValue}") }
}

/** A sheet of the screen that stays open while it is locked: `confirmValueChange` refuses every other place. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun LockedSheet() {
  var locked by remember { mutableStateOf(true) }
  val scaffoldState = rememberBottomSheetScaffoldState(
    bottomSheetState = rememberStandardBottomSheetState(
      initialValue = SheetValue.Expanded,
      confirmValueChange = { !locked || it == SheetValue.Expanded },
    ),
  )
  BottomSheetScaffold(
    scaffoldState = scaffoldState,
    sheetPeekHeight = 90.dp,
    sheetContent = { Text("inside", Modifier.fillMaxWidth().height(200.dp)) },
  ) { padding ->
    Column(Modifier.padding(padding)) {
      Text("sheet: ${scaffoldState.bottomSheetState.currentValue}")
      TextButton(onClick = { locked = false }) { Text("Unlock") }
    }
  }
}

/** Starts hidden with `skipHiddenState` left at Compose's default, which Compose itself refuses. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SheetHiddenByMistake() {
  val scope = rememberCoroutineScope()
  val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = rememberStandardBottomSheetState(initialValue = SheetValue.Hidden))
  val sheet = scaffoldState.bottomSheetState
  BottomSheetScaffold(
    scaffoldState = scaffoldState,
    sheetPeekHeight = 90.dp,
    sheetContent = { Text("inside", Modifier.fillMaxWidth().height(200.dp)) },
  ) { padding ->
    Column(Modifier.padding(padding)) {
      Text("sheet: ${sheet.currentValue}")
      TextButton(onClick = { scope.launch { sheet.expand() } }) { Text("Open") }
      TextButton(onClick = { scope.launch { sheet.hide() } }) { Text("Hide") }
    }
  }
}
