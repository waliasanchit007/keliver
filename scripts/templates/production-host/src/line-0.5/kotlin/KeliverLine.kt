/*
 * What this host's Keliver line has that an older line's libraries do not: the 0.5 line. The
 * scaffolders (keliver-new-production-host.sh, keliver-new-ios-host.sh) copy the files of the app's
 * line (this one, HostFeatures.kt and the optional groups' groups/ files: pickers and overlays, in the
 * form their --pickers / --overlays flags choose; appRuntime.keliverVersion, keliver-runtime-line.sh), so every
 * other file of the host is the same Kotlin on every line. The Android and iOS hosts ship the same
 * file.
 */
@file:OptIn(ExperimentalKeliverBackApi::class, ExperimentalKeliverHostFeaturesApi::class, ExperimentalKeliverSchemaMismatchApi::class)

package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import coil3.ImageLoader
import coil3.SingletonImageLoader
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory
import dev.keliver.compose.core.composeui.themeSnapshot
import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.DynamicContentWidgetFactory
import dev.keliver.treehouse.EventListener
import dev.keliver.treehouse.ExperimentalKeliverSchemaMismatchApi
import dev.keliver.treehouse.SchemaMismatch
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseContentSource
import dev.keliver.treehouse.composeui.LocalThemeSnapshot
import dev.keliver.treehouse.composeui.TreehouseContent
import dev.keliver.widget.WidgetSystem

/** Whether this host owns the process's Coil singleton: true for the standalone host, false for an `--embed` host. */
private val OWNS_COIL_SINGLETON: Boolean = @@OWNS_COIL_SINGLETON@@

/** The Keliver line this host was scaffolded for. */
internal const val KELIVER_LINE = "0.5"

/**
 * The widget system the host renders with (MS4-32's seam): the generated root's (docs/MS4_PLAN.md,
 * MS4-32 slice 2): core's renderers, coil, and the optional groups the scaffolder shipped (pickers and
 * overlays: the groups/ files, each null without its flag), with the icons-core names. It carries no legacy
 * Keliver Material system (Q17 (iii)). The line's `dependencies` file names the libraries it comes
 * from; every other file of the host asks this function and [LINE_HOST_PROTOCOL_FACTORY], never a
 * widget library.
 *
 * Coil's renderers draw through Coil's singleton loader. The standalone host owns its process, so its one
 * [imageLoader] is made that singleton here (the same instance on every call). An `--embed` host
 * ([OWNS_COIL_SINGLETON] false) never touches the singleton: it is the embedding app's (its own loader, or its
 * `Application`'s `SingletonImageLoader.Factory`), and the guest's images load through it (KNOWN_BUGS: the coil
 * renderers take no loader of the host's). Coil's `setSafe` does not serve: it replaces a factory that was set
 * before it and wins over the `Application`'s.
 */
internal fun lineWidgetSystem(imageLoader: ImageLoader): WidgetSystem<@Composable (Modifier) -> Unit> {
  if (OWNS_COIL_SINGLETON) SingletonImageLoader.setUnsafe(imageLoader)
  return keliverComposeWidgetSystem(
    coil = ComposeUiKeliverComposeCoilWidgetFactory(),
    material3Pickers = pickersFactory(),
    material3Overlays = overlaysFactory(),
  )
}

/** The protocol the host speaks to the guest's widgets: the generated root's, every group's. */
internal val LINE_HOST_PROTOCOL_FACTORY = KeliverComposeHostProtocol.Factory

/** The host's Treehouse spec: it hands the guest the host features this host implements (this line's HostFeatures.kt). */
internal abstract class KeliverSpec<A : AppService> : TreehouseApp.Spec<A>() {
  override val hostFeatures: Set<String>
    get() = HostFeatures.implemented
}

/**
 * The base of the host's code-load listener (KeliverHost.kt, MainViewController.kt). Treehouse
 * names each schema mismatch of the bundle a load runs once (an unknown widget, modifier, property,
 * children or event tag: `EventListener.schemaMismatch`, MS4-04), and this hands it to
 * [onSchemaMismatch] while this line's HostFeatures.kt declares schema-mismatch reports
 * (`KeliverHostFeatures.SCHEMA_MISMATCH_REPORTS_1`). Without the declaration, an unknown tag is
 * ignored silently, as on the 0.4 line.
 */
internal abstract class KeliverEventListener : EventListener() {
  /** One schema mismatch, once per tag for this load: [detail] names it by kind and tags only (`unknown widget 12`). */
  open fun onSchemaMismatch(detail: String) {}

  final override fun schemaMismatch(mismatch: SchemaMismatch) {
    if (KeliverHostFeatures.SCHEMA_MISMATCH_REPORTS_1 in HostFeatures.implemented) onSchemaMismatch(mismatch.toString())
  }
}

/**
 * Treehouse's content. [backEnabled] false: no back press reaches this content's guest (NF5 H0);
 * its back handlers are registered with the platform disabled, so a press goes to the content on
 * top of it, or to the activity. For content composed hidden, beneath the content on show.
 */
@Composable
internal fun <A : AppService> KeliverTreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  modifier: Modifier,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit>,
  backEnabled: Boolean,
) {
  // MS4-14: the host's theme as numbers for a guest that reads a theme value; the content sends it in its UiConfiguration.
  CompositionLocalProvider(LocalThemeSnapshot provides themeSnapshot()) {
    TreehouseContent(
      treehouseApp = treehouseApp,
      widgetSystem = widgetSystem,
      contentSource = contentSource,
      modifier = modifier,
      dynamicContentWidgetFactory = dynamicContentWidgetFactory,
      backEnabled = backEnabled,
    )
  }
}
