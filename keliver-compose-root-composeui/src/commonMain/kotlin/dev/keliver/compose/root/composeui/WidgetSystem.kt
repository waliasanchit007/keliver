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
package dev.keliver.compose.root.composeui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.coil.widget.KeliverComposeCoilWidgetFactory
import dev.keliver.compose.core.composeui.ComposeUiKeliverComposeCoreWidgetFactory
import dev.keliver.compose.core.composeui.IconRegistry
import dev.keliver.compose.core.composeui.IconResolver
import dev.keliver.compose.icons.core.composeui.IconsCore
import dev.keliver.compose.material3overlays.widget.KeliverComposeMaterial3OverlaysWidgetFactory
import dev.keliver.compose.material3pickers.widget.KeliverComposeMaterial3PickersWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetSystem
import dev.keliver.widget.Widget

/**
 * The generated root's widget system on Compose UI: the core group's generated renderers, and each
 * optional group a host ships (docs/MS4_PLAN.md, MS4-03; Q1).
 *
 * [coil] is the coil group's renderers, `ComposeUiKeliverComposeCoilWidgetFactory()` from
 * keliver-compose-coil-composeui, or null for a host built without Coil. A group left out is
 * absent: a guest's widget from it is reported as unknown once per tag (the host protocol's
 * [ProtocolMismatchHandler][dev.keliver.protocol.host.ProtocolMismatchHandler], which a Treehouse
 * app passes to its EventListener), draws nothing, and the rest of the tree renders.
 *
 * [material3Pickers] and [material3Overlays] are the optional Material 3 groups (SIZE_OPTIONS step 3): TimeInput and the
 * picker states; the sheet and tooltip states (their widgets come with MS4-18). Each is
 * `ComposeUiKeliverComposeMaterial3<Group>WidgetFactory()` from its composeui module, or null for a host built without it:
 * such a host links none of the time-picker code or Material 3's strings, and a guest's node from the group is reported once
 * and draws nothing. Today that is all there is: the guest's state of the group (`TimePickerState`) still queues its
 * commands, and nobody acknowledges them (a suspend command waits until cancelled). MS4-23 (not built yet) will count a
 * group the host lacks as level 0, so that a bundle that needs it is refused with `compose-missing` instead.
 *
 * The icons (MS4-19) are not widgets: a guest sends an icon's name and the host looks it up in the
 * icon groups installed here. `icons-core` ([IconsCore], material-icons-core's names) is always
 * installed. [iconsExtended] is the opt-in `icons-extended` group, `IconsExtended` from
 * keliver-compose-icons-extended-composeui, which resolves the app's allowlist; null for a host built
 * without it, which then links none of material-icons-extended. An icon no installed group has draws a
 * placeholder and is reported once. The installation is process-wide ([IconRegistry]).
 *
 * Unlike the prototype's, it takes no legacy keliver-material system: the generated root does not
 * depend on the legacy schemas (MS4-01).
 */
public fun keliverComposeWidgetSystem(
  coil: KeliverComposeCoilWidgetFactory<@Composable (Modifier) -> Unit>? = null,
  iconsExtended: IconResolver? = null,
  material3Pickers: KeliverComposeMaterial3PickersWidgetFactory<@Composable (Modifier) -> Unit>? = null,
  material3Overlays: KeliverComposeMaterial3OverlaysWidgetFactory<@Composable (Modifier) -> Unit>? = null,
): KeliverComposeWidgetSystem<@Composable (Modifier) -> Unit> {
  IconRegistry.install(listOfNotNull(IconsCore, iconsExtended))
  return KeliverComposeWidgetSystem(
    KeliverCompose = RootWidgetFactory,
    KeliverComposeCore = ComposeUiKeliverComposeCoreWidgetFactory(),
    KeliverComposeCoil = coil,
    KeliverComposeMaterial3Pickers = material3Pickers,
    KeliverComposeMaterial3Overlays = material3Overlays,
    absentWidget = ::AbsentWidget,
  )
}

/** The root has no widgets of its own: each group is a dependency. */
private object RootWidgetFactory : KeliverComposeWidgetFactory<@Composable (Modifier) -> Unit>

/** Stands in for a widget of an absent group: it draws nothing. */
private class AbsentWidget : Widget<@Composable (Modifier) -> Unit> {
  override val value: @Composable (Modifier) -> Unit = {}
  override var modifier: KeliverModifier = KeliverModifier
}
