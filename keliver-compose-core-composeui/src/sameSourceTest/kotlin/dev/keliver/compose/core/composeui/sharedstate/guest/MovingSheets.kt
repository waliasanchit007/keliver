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
@file:Suppress("ktlint:compose:modifier-missing-check")

package dev.keliver.compose.core.composeui.sharedstate.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.BottomSheetScaffold
import dev.keliver.compose.material3.BottomSheetScaffoldState
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.SheetValue
import dev.keliver.compose.material3.SnackbarDuration
import dev.keliver.compose.material3.SnackbarHost
import dev.keliver.compose.material3.SnackbarHostState
import dev.keliver.compose.material3.SnackbarVisuals
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.material3.rememberBottomSheetScaffoldState
import dev.keliver.compose.material3.rememberModalBottomSheetState
import dev.keliver.compose.material3.rememberStandardBottomSheetState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * Design §32.1 with §58: a sheet's state that asks before it changes, and a snackbar with the app's own look, on two widgets that take
 * turns or stand side by side.
 */

/** The sheet's state goes from one sheet to another at step 1, and the draft is discarded at step 2. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftSheetThatMoves(step: Int, read: (String) -> Unit) {
  var open by remember { mutableStateOf(true) }
  var dirty by remember { mutableStateOf(true) }
  var asking by remember { mutableStateOf(false) }
  val sheet = rememberModalBottomSheetState(
    skipPartiallyExpanded = true,
    confirmValueChange = { value ->
      if (value == SheetValue.Hidden && dirty) {
        asking = true
        false
      } else {
        true
      }
    },
  )
  LaunchedEffect(step) {
    asking = false
    if (step == 2) dirty = false
  }
  read("open: $open, asking: $asking")
  if (!open) return
  if (step == 0) {
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet) { Text("narrow", Modifier.height(200.dp)) }
  } else {
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet) { Text("wide", Modifier.height(200.dp)) }
  }
}

/** The same for a sheet that is part of its screen: it does not fold over a draft. The scaffold is another one from step 2 on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftScaffoldThatMoves(step: Int, read: (String) -> Unit) {
  var dirty by remember { mutableStateOf(true) }
  var asking by remember { mutableStateOf(false) }
  val sheet = rememberStandardBottomSheetState(
    initialValue = SheetValue.Expanded,
    confirmValueChange = { value ->
      if (value == SheetValue.PartiallyExpanded && dirty) {
        asking = true
        false
      } else {
        true
      }
    },
  )
  val scaffold = rememberBottomSheetScaffoldState(bottomSheetState = sheet)
  LaunchedEffect(step) {
    if (step != 2) asking = false
    if (step == 4) dirty = false
  }
  read("${sheet.currentValue}, asking: $asking")
  if (step < 2) {
    SheetScreen("narrow", scaffold)
  } else {
    Box { SheetScreen("wide", scaffold) }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetScreen(name: String, scaffold: BottomSheetScaffoldState) {
  BottomSheetScaffold(
    scaffoldState = scaffold,
    sheetPeekHeight = 90.dp,
    sheetContent = { Text("$name sheet", Modifier.fillMaxWidth().height(300.dp).testTag("sheet")) },
  ) { Text("$name page") }
}

/** The scaffold's sheet and its snackbar both go to another scaffold at step 2, open and with a message on show. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScaffoldStatesThatMove(step: Int, read: (String) -> Unit) {
  val scaffold = rememberBottomSheetScaffoldState()
  val scope = rememberCoroutineScope()
  var result by remember { mutableStateOf("none") }
  LaunchedEffect(step) {
    when (step) {
      1 -> {
        scope.launch { result = scaffold.snackbarHostState.showSnackbar("Saved", actionLabel = "Undo", duration = SnackbarDuration.Indefinite).name }
        scaffold.bottomSheetState.expand()
      }
      3 -> scaffold.bottomSheetState.partialExpand()
    }
  }
  read("${scaffold.bottomSheetState.currentValue}, result: $result")
  if (step < 2) {
    SheetScreen("narrow", scaffold)
  } else {
    Box { SheetScreen("wide", scaffold) }
  }
}

/** A message with more in it than Compose's four values. */
class RemovedItem(val item: String) : SnackbarVisuals {
  override val message = "$item removed"
  override val actionLabel = "Undo"
  override val withDismissAction = true
  override val duration = SnackbarDuration.Indefinite
}

@Composable
private fun OwnSnackbarHost(name: String, messages: SnackbarHostState) {
  SnackbarHost(messages) { data ->
    Column(Modifier.padding(12.dp)) {
      Text("$name: ${(data.visuals as? RemovedItem)?.item ?: data.visuals.message} is gone")
      TextButton(onClick = { data.performAction() }) { Text("$name: Bring back") }
      TextButton(onClick = { data.dismiss() }) { Text("$name: Fine") }
    }
  }
}

/** Two hosts of one state, each with the app's own look; the first one leaves at step 3, with the second message on show. */
@Composable
fun OwnSnackbarOnTwoHosts(step: Int, read: (String) -> Unit) {
  val messages = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var results by remember { mutableStateOf("") }
  LaunchedEffect(step) {
    when (step) {
      1 -> scope.launch { results += messages.showSnackbar(RemovedItem("Tea")).name }
      2 -> scope.launch { results += messages.showSnackbar(RemovedItem("Milk")).name }
    }
  }
  read("on show: ${(messages.currentSnackbarData?.visuals as? RemovedItem)?.item}, results: $results")
  Column {
    if (step < 3) OwnSnackbarHost("a", messages)
    OwnSnackbarHost("b", messages)
  }
}
