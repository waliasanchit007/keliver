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
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.DropdownMenu
import dev.keliver.compose.material3.DropdownMenuItem
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.ModalBottomSheetProperties
import dev.keliver.compose.material3.SheetValue
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.rememberModalBottomSheetState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.DpOffset
import dev.keliver.compose.ui.unit.dp

/** A menu moved from its anchor's corner. */
@Composable
fun MovedMenu() = MenuAt(DpOffset(40.dp, 16.dp))

/** The same menu where Compose puts it. */
@Composable
fun PlainMenu() = MenuAt(DpOffset.Zero)

@Composable
private fun MenuAt(offset: DpOffset) {
  Box(Modifier.padding(20.dp).size(120.dp, 40.dp).background(Color(0xFFE0E0E0))) {
    Text("the anchor")
    DropdownMenu(expanded = true, onDismissRequest = {}, offset = offset) {
      DropdownMenuItem(text = { Text("Rename") }, onClick = {})
      DropdownMenuItem(text = { Text("Delete") }, onClick = {})
    }
  }
}

/** A sheet a tap outside does not close: Compose gives its scrim no "Close sheet" action. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun StayingSheet(onDismiss: () -> Unit = {}) {
  ModalBottomSheet(onDismissRequest = onDismiss, properties = ModalBottomSheetProperties(shouldDismissOnClickOutside = false)) { Text("inside") }
}

/** A sheet back does not close. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SheetWithoutBack(onDismiss: () -> Unit = {}) {
  ModalBottomSheet(onDismissRequest = onDismiss, properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false)) { Text("inside") }
}

/** The same sheet with Compose's own properties. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PlainSheet(onDismiss: () -> Unit = {}) {
  ModalBottomSheet(onDismissRequest = onDismiss) { Text("inside") }
}

/**
 * A form in a sheet, which does not close over a draft: `confirmValueChange` refuses, and asks (it reads one state and writes another).
 * "Keep" takes the question away, so that the next tap outside asks again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DraftSheet() {
  var open by remember { mutableStateOf(true) }
  var dirty by remember { mutableStateOf(true) }
  var asking by remember { mutableStateOf(false) }
  val state = rememberModalBottomSheetState(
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
  Text(if (open) "sheet: open" else "sheet: closed")
  if (open) {
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = state) {
      Column {
        Text("inside")
        if (asking) {
          Text("Discard the draft?")
          Button(onClick = { asking = false }) { Text("Keep") }
        }
        Button(onClick = { dirty = false }) { Text("Discard") }
      }
    }
  }
}
