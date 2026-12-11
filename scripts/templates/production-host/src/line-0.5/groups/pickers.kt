/*
 * The Material 3 pickers group, SHIPPED (the scaffolders' --pickers flag; MS4-32, D4): the host depends
 * on keliver-compose-material3-pickers-composeui (the line's dependencies-pickers) and renders the
 * group's widgets; pickers-level.kt declares its level. Without the flag the scaffolder writes
 * groups/no-pickers.kt in its place (the same name): a host built without the group links none of the
 * time-picker code.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.keliver.compose.material3pickers.composeui.ComposeUiKeliverComposeMaterial3PickersWidgetFactory
import dev.keliver.compose.material3pickers.widget.KeliverComposeMaterial3PickersWidgetFactory

/** The group's renderers, for the widget system (KeliverLine.kt). */
internal fun pickersFactory(): KeliverComposeMaterial3PickersWidgetFactory<@Composable (Modifier) -> Unit>? =
  ComposeUiKeliverComposeMaterial3PickersWidgetFactory()
