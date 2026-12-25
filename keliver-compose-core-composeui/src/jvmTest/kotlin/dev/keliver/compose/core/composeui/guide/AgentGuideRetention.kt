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
package dev.keliver.compose.core.composeui.guide

// The agent guide's opt-in retention snippet (docs/AGENT_GUIDE.md): llms.json names this file (`appRetentionExample`), and
// the guide embeds the text between the region markers, so what it says compiles.
// region keliver-agent-guide-screen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavDefaults
import dev.keliver.nav.LocalKeliverNavDefaults
import dev.keliver.nav.core.CoreKeliverNavFrame

/** Opt-in: around the app, `KeepCoveredScreens { ShopApp(…) }`. */
@OptIn(ExperimentalKeliverNavApi::class)
@Composable
fun KeepCoveredScreens(content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalKeliverNavDefaults provides KeliverNavDefaults(hostFrame = CoreKeliverNavFrame), content = content)
}
// endregion
