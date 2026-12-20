/*
 * What this host's Keliver line has that an older line's libraries do not: the 0.4 line (and the
 * 0.3.x libraries, which build as 0.4 does). The scaffolders (keliver-new-production-host.sh,
 * keliver-new-ios-host.sh) copy the files of the app's line (this one and HostFeatures.kt;
 * appRuntime.keliverVersion, keliver-runtime-line.sh), so every other file of the host is the same
 * Kotlin on every line. The Android and iOS hosts ship the same file.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import coil3.ImageLoader
import dev.keliver.material.composeui.ComposeUiKeliverMaterialWidgetSystem
import dev.keliver.material.protocol.host.KeliverMaterialHostProtocol
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.DynamicContentWidgetFactory
import dev.keliver.treehouse.EventListener
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseContentSource
import dev.keliver.treehouse.composeui.TreehouseContent
import dev.keliver.widget.WidgetSystem

/** The Keliver line this host was scaffolded for. */
internal const val KELIVER_LINE = "0.4"

/**
 * The widget system the host renders with (MS4-32's seam): this line's legacy Keliver Material
 * widgets. The line's `dependencies` file names the libraries it comes from; every other file of the
 * host asks this function and [LINE_HOST_PROTOCOL_FACTORY], never a widget library.
 */
internal fun lineWidgetSystem(imageLoader: ImageLoader) = ComposeUiKeliverMaterialWidgetSystem(imageLoader)

/** The protocol the host speaks to the guest's widgets: the legacy Keliver Material schema's. */
internal val LINE_HOST_PROTOCOL_FACTORY = KeliverMaterialHostProtocol.Factory

/**
 * The host's Treehouse spec. The 0.4 line's Treehouse has no host features: its guests see none,
 * and this line's HostFeatures.kt declares none (from 0.5 the spec hands them over).
 */
internal abstract class KeliverSpec<A : AppService> : TreehouseApp.Spec<A>()

/**
 * The base of the host's code-load listener (KeliverHost.kt, MainViewController.kt). The 0.4
 * line's Treehouse does not name a schema mismatch once per tag, and this line declares no
 * schema-mismatch reports, so [onSchemaMismatch] is never called: an unknown tag is ignored
 * silently, as it always was on this line (from 0.5 it is reported, MS4-04).
 */
internal abstract class KeliverEventListener : EventListener() {
  open fun onSchemaMismatch(detail: String) {}
}

/**
 * Treehouse's content. The 0.4 line's TreehouseContent has no back gate, so [backEnabled] changes
 * nothing here: a hidden content's guest registers its back handlers with the activity as it binds,
 * and a back press in an update swap's short window goes to the new app (from 0.5 it does not).
 */
@Composable
internal fun <A : AppService> KeliverTreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  modifier: Modifier,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit>,
  @Suppress("UNUSED_PARAMETER") backEnabled: Boolean,
) {
  TreehouseContent(
    treehouseApp = treehouseApp,
    widgetSystem = widgetSystem,
    contentSource = contentSource,
    modifier = modifier,
    dynamicContentWidgetFactory = dynamicContentWidgetFactory,
  )
}
