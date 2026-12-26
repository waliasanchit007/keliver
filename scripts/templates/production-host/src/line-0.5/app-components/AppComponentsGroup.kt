/*
 * This app's OWN components (key 100; MS4-32 slice 3, design 27 and 33.1). Written by the scaffolders ONLY for an app
 * that has app components (keliver-app-components.py), which also points KeliverLine.kt at it: the widget system is
 * the app ROOT's, the app's generated @@APP_ROOT_NAME@@WidgetSystem (core, the groups the root lists, and the app's
 * group), and the host protocol is the root's. The app's modules come from its own build (this build's settings.gradle).
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import coil3.ImageLoader
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.composeui.IconRegistry
import dev.keliver.compose.icons.core.composeui.IconsCore
import dev.keliver.widget.Widget
@@APP_IMPORTS@@

/**
 * The app root's widget system. Like the Keliver root's (`keliverComposeWidgetSystem`), it installs the icons-core
 * names; a group the app's root does not list is not here, and a guest built on this root cannot send its widgets.
 * [imageLoader] is the host's, for the guest's images (lineWidgetSystem; null: the app's own); a root without coil has no use for it.
 */
internal fun appRootWidgetSystem(imageLoader: ImageLoader?): @@APP_ROOT_NAME@@WidgetSystem<@Composable (Modifier) -> Unit> {
  IconRegistry.install(listOf(IconsCore))
  return @@APP_ROOT_NAME@@WidgetSystem(
@@APP_ROOT_ARGUMENTS@@
  )
}

/** Stands in for a widget of an absent group: it draws nothing. */
private class AbsentWidget : Widget<@Composable (Modifier) -> Unit> {
  override val value: @Composable (Modifier) -> Unit = {}
  override var modifier: KeliverModifier = KeliverModifier
}
