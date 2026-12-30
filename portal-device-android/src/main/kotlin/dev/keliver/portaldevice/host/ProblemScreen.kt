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
package dev.keliver.portaldevice.host

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.treehouse.Crashed
import dev.keliver.treehouse.DynamicContentWidgetFactory
import dev.keliver.treehouse.Loading

/** [problem] in place of the app. [retry] loads the app again, and [retrying] is while it does; null when that cannot help. */
@Composable
internal fun ProblemScreen(problem: HostProblem, retrying: Boolean = false, retry: (() -> Unit)? = null) {
  Column(
    modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    SelectionContainer {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(problem.title, style = MaterialTheme.typography.titleLarge)
        problem.hint?.let { Text(it) }
      }
    }
    // Above the error, which can be longer than the screen.
    if (retry != null) {
      Button(onClick = retry, enabled = !retrying) { Text(if (retrying) "Loading…" else "Retry") }
    }
    SelectionContainer { Text(problem.detail, style = MaterialTheme.typography.bodySmall) }
  }
}

/** Until the app's first screen: that it is loading. What went wrong is MainActivity's to show, over this. */
internal class WaitingContent : DynamicContentWidgetFactory<@Composable (Modifier) -> Unit> {
  override fun Loading(): Loading<@Composable (Modifier) -> Unit> = object : Loading<@Composable (Modifier) -> Unit> {
    override var modifier: RedwoodModifier = RedwoodModifier
    override val value: @Composable (Modifier) -> Unit = { modifier ->
      Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Loading the app…") }
    }
  }

  override fun Crashed(): Crashed<@Composable (Modifier) -> Unit> = object : Crashed<@Composable (Modifier) -> Unit> {
    override var modifier: RedwoodModifier = RedwoodModifier
    override val value: @Composable (Modifier) -> Unit = {}

    override fun uncaughtException(uncaughtException: Throwable) {}

    override fun restart(restart: () -> Unit) {}
  }
}
