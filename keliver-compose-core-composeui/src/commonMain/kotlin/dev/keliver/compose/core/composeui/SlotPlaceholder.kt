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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.widget.ExtraSlotPlaceholder

/**
 * K8 (MS4-09): the real composable a slot that places one was given (`innerTextField`), drawn where the
 * guest put its placeholder.
 */
internal class ComposeUiExtraSlotPlaceholder :
  ExtraSlotPlaceholder<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier = KeliverModifier
  override var modifierEventSink: ((Int) -> Unit)? = null
  private var slot: String by mutableStateOf("")

  override fun slot(slot: String) {
    this.slot = slot
  }

  override val value: @Composable (Modifier) -> Unit = { LocalSlotPlaceholders.current[slot]?.invoke() }
}
