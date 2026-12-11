/*
 * The Material 3 overlays group, SHIPPED (the scaffolders' --overlays flag; MS4-32, D4): the host depends
 * on keliver-compose-material3-overlays-composeui (the line's dependencies-overlays) and renders the
 * group's widgets; overlays-level.kt declares its level. Without the flag the scaffolder writes
 * groups/no-overlays.kt in its place (the same name).
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.keliver.compose.material3overlays.composeui.ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory
import dev.keliver.compose.material3overlays.widget.KeliverComposeMaterial3OverlaysWidgetFactory

/** The group's renderers, for the widget system (KeliverLine.kt). */
internal fun overlaysFactory(): KeliverComposeMaterial3OverlaysWidgetFactory<@Composable (Modifier) -> Unit>? =
  ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory()
