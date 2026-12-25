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
package dev.keliver.compose.material3overlays.composeui

import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import dev.keliver.compose.remote.RemoteObjectWire
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/*
 * NF5 (docs/SHOW_BEFORE_COMPUTE.md 2.3, condition 5; MS4-36 slice 2b): the origin of the state the group's `frameRules.origins`
 * records. The renderer keeps the host state it resolved and answers `FrameOrigin.atOrigin` with `atFrameOrigin(wire)` of it; the
 * replay builds a FRESH state from the stored wire, which must be the state that was drawn.
 */

/**
 * A scaffold whose sheet rests at its peek, where the guest's own state starts it, with no snackbar and no command on the wire. An open
 * or hidden sheet, and one that starts so, blocks: which one it is, is the screen's data.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun BottomSheetScaffoldState.atFrameOrigin(wire: RemoteObjectWire?): Boolean {
  val sheet = bottomSheetState
  return sheet.currentValue == SheetValue.PartiallyExpanded &&
    sheet.targetValue == SheetValue.PartiallyExpanded &&
    !sheet.isAnimationRunning &&
    snackbarHostState.currentSnackbarData == null &&
    (wire == null || (wire.commands.isEmpty() && startsAtItsPeek(wire)))
}

@OptIn(ExperimentalMaterial3Api::class)
private fun startsAtItsPeek(wire: RemoteObjectWire): Boolean {
  val start = wire.init["initialValue"]
  return start == null || start is JsonNull || (start is JsonPrimitive && start.content == SheetValue.PartiallyExpanded.name)
}
