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
import androidx.compose.runtime.key
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

/**
 * A handler on the navigation event dispatcher, where Compose's own dialogs and popups listen on the desktop (Escape): the newest
 * enabled handler wins, and this one is newer than its window's. On iOS Compose's dialogs do not listen to the edge swipe: a dialog
 * and a modal sheet stay open on it. Nothing where there is no owner.
 */
@Composable
internal actual fun WindowBackHandler(enabled: Boolean, onBack: () -> Unit) {
  val owner = LocalNavigationEventDispatcherOwner.current ?: return
  key(owner) {
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = enabled, onBackCompleted = onBack)
  }
}
