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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.material3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * State of a [BottomSheetScaffold], as Compose's: the sheet's own state and the snackbars' (design §58). What crosses to the host is
 * [bottomSheetState]; a [SnackbarHost] in the scaffold's `snackbarHost` slot shows [snackbarHostState] itself.
 */
@Stable
public class BottomSheetScaffoldState(
  public val bottomSheetState: SheetState,
  public val snackbarHostState: SnackbarHostState,
) {
  /** The state the scaffold binds to itself: the sheet's. */
  public val remote: RemoteObject get() = bottomSheetState.remote

  /** The scaffold's event: the host's report of the sheet. */
  public fun onHostReport(report: RemoteReport) {
    bottomSheetState.onHostReport(report)
  }
}

/** Creates and remembers a [BottomSheetScaffoldState]. */
@Composable
public fun rememberBottomSheetScaffoldState(
  bottomSheetState: SheetState = rememberStandardBottomSheetState(),
  snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
): BottomSheetScaffoldState = remember(bottomSheetState, snackbarHostState) { BottomSheetScaffoldState(bottomSheetState, snackbarHostState) }
