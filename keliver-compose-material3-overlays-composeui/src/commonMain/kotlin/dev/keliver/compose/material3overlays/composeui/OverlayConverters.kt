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
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.keliver.compose.material3overlays.composeui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.ui.unit.DpOffset
import dev.keliver.compose.core.composeui.toCompose
import dev.keliver.compose.material3.ModalBottomSheetProperties as K_ModalBottomSheetProperties
import dev.keliver.compose.ui.unit.DpOffset as K_DpOffset

// The values only this group's widgets take; the others' converters are core's (Converters.kt).

internal fun K_ModalBottomSheetProperties.toCompose(): ModalBottomSheetProperties = ModalBottomSheetProperties(
  shouldDismissOnBackPress = shouldDismissOnBackPress,
  shouldDismissOnClickOutside = shouldDismissOnClickOutside,
)

/** A menu's distance from its anchor. */
internal fun K_DpOffset.toCompose(): DpOffset = DpOffset(x.toCompose(), y.toCompose())
