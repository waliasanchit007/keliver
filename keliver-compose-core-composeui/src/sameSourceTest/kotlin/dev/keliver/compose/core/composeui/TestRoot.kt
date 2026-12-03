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

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.composeui.samples.native.generatedIconResolver
import dev.keliver.compose.root.widget.KeliverComposeWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetSystem
import dev.keliver.widget.Widget

/**
 * The generated root's widget system with only this group's renderers: the tests' own, so core's
 * tests never depend on keliver-compose-root-composeui, which depends on core (MS4-03).
 * keliverComposeWidgetSystem() there is the one a host uses. No sample here uses another group.
 */
internal fun coreWidgetSystem(): KeliverComposeWidgetSystem<@Composable (Modifier) -> Unit> {
  // The generated corpus's icons (MS4-05a): one name per allowlisted icon of icons-core.
  IconRegistry.install(listOf(testIcons, generatedIconResolver))
  return coreSystem()
}

/**
 * The icons the samples use, by their names. The product's icon groups (keliver-compose-icons-*-composeui)
 * depend on this module, so its tests resolve the few icons they draw themselves (each group's own
 * tests cover its resolver).
 */
private val testIcons = IconResolver { name ->
  when (name) {
    "Filled.Search" -> Icons.Filled.Search
    "Filled.Info" -> Icons.Filled.Info
    "Filled.Receipt" -> Icons.Filled.Receipt
    "Filled.ChevronRight" -> Icons.Filled.ChevronRight
    "AutoMirrored.Filled.ArrowBack" -> Icons.AutoMirrored.Filled.ArrowBack
    else -> null
  }
}

private fun coreSystem(): KeliverComposeWidgetSystem<@Composable (Modifier) -> Unit> = KeliverComposeWidgetSystem(
  KeliverCompose = TestRootWidgetFactory,
  KeliverComposeCore = ComposeUiKeliverComposeCoreWidgetFactory(),
  KeliverComposeCoil = null,
  absentWidget = {
    object : Widget<@Composable (Modifier) -> Unit> {
      override val value: @Composable (Modifier) -> Unit = {}
      override var modifier: KeliverModifier = KeliverModifier
    }
  },
)

/** The root has no widgets of its own: each group is a dependency. */
private object TestRootWidgetFactory : KeliverComposeWidgetFactory<@Composable (Modifier) -> Unit>
