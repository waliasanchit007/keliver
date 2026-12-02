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
package dev.keliver.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import dev.keliver.compose.ui.focus.FocusManager
import dev.keliver.compose.ui.focus.FocusManagerHolder
import dev.keliver.compose.ui.focus.FocusManagerProxy

/**
 * `LocalFocusManager.current` (MS4-44): the guest's focus manager, whose `clearFocus` and `moveFocus` run
 * on the host's. Its wire rides on one widget of the composition (see `rememberModifierEvents`).
 */
public object LocalFocusManager {
  public val current: FocusManager
    @Composable get() {
      val p = FocusManagerHolder.proxy ?: FocusManagerProxy().also { FocusManagerHolder.proxy = it }
      // Published once composed, so the widgets that can carry it recompose and one takes it.
      SideEffect { if (FocusManagerHolder.manager !== p) FocusManagerHolder.manager = p }
      return p
    }
}
