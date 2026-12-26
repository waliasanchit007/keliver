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
package dev.keliver.widget.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler

/**
 * The link handler of one root of rendered widgets: the `LocalUriHandler` around the root when it was first rendered (the host's,
 * which may refuse links). Compose sets `LocalUriHandler` back to the platform's in every new window (a dialog, sheet, menu,
 * tooltip, popup), so it travels in this local and [KeepRootUriHandler] puts it back.
 */
public val LocalKeliverUriHandler: androidx.compose.runtime.ProvidableCompositionLocal<UriHandler?> = compositionLocalOf { null }

/**
 * Gives [content] the root's link handler as its `LocalUriHandler`; at the root it is the one in scope here. Called by
 * [ComposeWidgetChildren.Render] and by the generated groups' slots, so no host can forget a window. A widget that wants links
 * handled differently below itself provides [LocalKeliverUriHandler] as well as `LocalUriHandler`.
 */
@Composable
public fun KeepRootUriHandler(content: @Composable () -> Unit) {
  val root = LocalKeliverUriHandler.current
  val here = LocalUriHandler.current
  // Every slot of every widget comes through here, and in nearly all of them the root's handler is in scope already: they provide
  // nothing, which saves a new map of locals per slot when a screen opens. It is the list that is empty and not the call that is left
  // out: a slot whose answer changes (the host swaps its link rules) must keep what its content remembers. Below the root only
  // Compose's own local is put back: a second [LocalKeliverUriHandler] would hold on to its handler for what is composed below it.
  val missing = when {
    root == null -> arrayOf(LocalKeliverUriHandler provides here, LocalUriHandler provides here)
    root !== here -> arrayOf(LocalUriHandler provides root)
    else -> NOTHING
  }
  CompositionLocalProvider(values = missing, content = content)
}

private val NOTHING = emptyArray<ProvidedValue<*>>()
