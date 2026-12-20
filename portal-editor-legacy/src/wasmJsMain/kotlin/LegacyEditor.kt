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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import dev.keliver.material.composeui.ComposeUiKeliverMaterialWidgetSystem
import dev.keliver.material.composeui.SelectionRegistry
import dev.keliver.material.protocol.guest.KeliverMaterialProtocolWidgetSystemFactory
import dev.keliver.material.protocol.host.KeliverMaterialHostProtocol
import dev.keliver.portal.COMPONENT_SOURCE_HANDLE_PROP
import dev.keliver.portal.ComponentRegistry
import dev.keliver.portal.LegacyCatalog
import dev.keliver.portal.WidgetCatalog
import dev.keliver.portal.WidgetNode
import dev.keliver.portal.expandForPreview
import dev.keliver.portal.onDependencyCycle
import dev.keliver.portal.render.AppPreviewEntry
import dev.keliver.portal.render.AppScreenFrame
import dev.keliver.portal.render.RenderCompiledComponent
import dev.keliver.portal.render.RenderNode
import dev.keliver.portal.render.compiledComponentProbe
import dev.keliver.portal.render.componentPreviewInScope
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.widget.compose.ComposeWidgetChildren
import kotlinx.serialization.json.Json

/*
 * MS4-53 slice 3: legacy's canvas, split out of portal-editor. Keliver's own dogfood (web-spike, the generic editor
 * the tools bundle ships) passes [LegacyEditor] to `runPortalEditor`; the published editor draws the generated canvas
 * only. UNPUBLISHED (publishes only with -PkeliverLegacy); removed with the rest of legacy after MS6's ED3.
 *
 *   tree (MutableState) --RenderNode--> guest composition --protocol--> host (canvas)
 */

private val JSON = Json { ignoreUnknownKeys = true }

/** Legacy's half of the editor: its grammar, its selection geometry and its canvases. */
public object LegacyEditor : LegacyEditorSupport {
  override val catalog: WidgetCatalog = LegacyCatalog

  override val selection: EditorSelection = MaterialEditorSelection

  override fun exportKotlin(tree: WidgetNode): String = dev.keliver.portal.exportKotlin(tree)

  @Composable
  override fun Canvas(host: LegacyCanvasHost) {
    LegacyCanvas(host)
  }

  @Composable
  override fun PalettePreview(host: LegacyCanvasHost, node: WidgetNode?, onFailure: () -> Unit) {
    LegacyPalettePreview(host, node, onFailure)
  }
}

/** keliver-material's registry, seen as the editor's [EditorSelection]: legacy's widgets report into it directly. */
internal object MaterialEditorSelection : EditorSelection {
  override val bounds: Map<Int, Rect> get() = SelectionRegistry.bounds

  override fun report(handle: Int, reporter: Any, rect: Rect, visible: Rect) {
    SelectionRegistry.report(handle, reporter, rect, visible)
  }

  override fun remove(reporter: Any) {
    SelectionRegistry.remove(reporter)
  }

  override fun clear() {
    SelectionRegistry.clear()
  }

  override fun rectsOf(handle: Int): List<Rect> = SelectionRegistry.rectsOf(handle)

  override fun hitTest(x: Float, y: Float, accept: (Int) -> Boolean): Int? = SelectionRegistry.hitTest(x, y, accept)
}

/*
 * P3-11 click-to-select: every RENDERED node carries the portal-internal
 * SelectionTag modifier with its document handle (WidgetNode.id == handle in
 * editor mode). The ComposeUi host reports tagged bounds into
 * SelectionRegistry; the DOM chrome hit-tests taps against it. Logic nodes
 * aren't rendered directly — a Repeat's mock rows inherit the template's
 * handle, so clicking any row selects the template (the editable thing).
 */
private val UNRENDERED_TYPES = setOf("Repeat", "Condition", dev.keliver.portal.ELSE_TYPE, "RawCode")

/** Widgets that scroll vertically on their own; the canvas must not wrap them in another scroller. */
private val VERTICAL_SCROLLERS = setOf("ScrollableColumn", "LazyVerticalGrid", "VerticalPager")

/**
 * Whether [n] (with the bodies of the project components it uses) scrolls
 * vertically by itself: a vertical scroller, or a Column with overflow Scroll.
 */
internal fun screenScrollsItself(
  n: WidgetNode,
  components: ComponentRegistry,
  seen: MutableSet<String> = mutableSetOf(),
): Boolean {
  if (n.type in VERTICAL_SCROLLERS) return true
  if (n.type == "Column" && (n.props["overflow"] as? Number)?.toInt() == 1) return true
  val body = components.spec(n.type)?.body
  if (body != null && seen.add(n.type) && screenScrollsItself(body, components, seen)) return true
  return n.children.any { screenScrollsItself(it, components, seen) }
}

/** The selectable handle of a component instance being expanded on the canvas (see installComponentPreview). */
internal fun instanceHandle(node: WidgetNode): Int =
  (node.props["mod.SelectionTag.handle"] as? Int) ?: node.id

/**
 * K2: an opened component sits inset on the canvas, as it does inside a screen, not flush with the
 * frame's edges. The stage is no node of the document: it has no selection tag, so nothing selects it.
 */
internal fun componentStage(root: WidgetNode): WidgetNode =
  WidgetNode(
    "Column",
    mapOf("width" to 1, "margin.start" to 16.0, "margin.end" to 16.0, "margin.top" to 24.0, "margin.bottom" to 24.0),
    listOf(root),
    id = -1,
  )

internal fun selectionTagged(n: WidgetNode): WidgetNode {
  val tagged = if (n.type in UNRENDERED_TYPES) {
    n
  } else {
    n.copy(props = n.props + ("mod.SelectionTag.handle" to n.id))
  }
  return tagged.copy(children = tagged.children.map { selectionTagged(it) })
}

/**
 * Tag private component internals with the instance handle while preserving the
 * real document handles carried by slotted content. Nested slotted components
 * reset the inherited handle at their expansion root.
 */
internal fun tagWith(n: WidgetNode, handle: Int): WidgetNode {
  val sourceHandle = (n.props[COMPONENT_SOURCE_HANDLE_PROP] as? Int) ?: handle
  val cleanProps = n.props - COMPONENT_SOURCE_HANDLE_PROP
  val tagged = if (n.type in UNRENDERED_TYPES) {
    n
  } else {
    n.copy(props = cleanProps + ("mod.SelectionTag.handle" to sourceHandle))
  }
  return tagged.copy(
    props = if (tagged.type in UNRENDERED_TYPES) cleanProps else tagged.props,
    children = tagged.children.map { tagWith(it, sourceHandle) },
  )
}

/**
 * C3/K1 + compiled component preview: how the canvas draws a component
 * instance. Transparent expansion stays primary (the grammar view is the
 * editable one); an opaque component the [entry] has a compiled adapter for is
 * drawn by the app's own compiled composable; anything else is a placeholder
 * or a cycle chip. Whatever is drawn carries the INSTANCE handle, so
 * click-to-select picks the instance (one selectable unit).
 */
internal fun installComponentPreview(entry: AppPreviewEntry?, host: LegacyCanvasHost) {
  val adapters = entry?.compiledComponents.orEmpty()
  compiledComponentProbe = if (adapters.isEmpty()) null else DiscardingCompiledProbe(host.widgetVersion)
  componentPreviewInScope = { node, scope ->
    // A component the relay flagged as on a dependency cycle is never drawn
    // compiled: the canvas keeps its placeholder rather than risk recursing.
    val registry = host.components
    val compiled = adapters.filterKeys { name -> registry.spec(name)?.onDependencyCycle != true }
    // The handle the canvas selects for this instance: the one it was tagged
    // with (its screen handle, or, nested inside another component's
    // definition, the outer instance's). [node.id] is only right at screen
    // level: inside a definition it is the definition's own id, which can
    // equal an unrelated screen node's handle.
    val handle = instanceHandle(node)
    when (val e = expandForPreview(node, registry, compiled.keys)) {
      is dev.keliver.portal.Expansion.Transparent -> RenderNode(tagWith(e.tree, handle), scope)
      is dev.keliver.portal.Expansion.Opaque -> {
        val adapter = compiled[e.name]
        if (adapter == null) {
          RenderNode(tagWith(dev.keliver.portal.placeholder(e.name, e.reason), handle), scope)
        } else {
          // [node] is already tagged (selectionTagged / tagWith): the tag rides
          // on the compiled root through the component's `modifier` parameter.
          RenderCompiledComponent(node, scope, adapter) { reason ->
            RenderNode(tagWith(dev.keliver.portal.placeholder(e.name, reason), handle), scope)
          }
        }
      }
      is dev.keliver.portal.Expansion.Cycle -> RenderNode(tagWith(dev.keliver.portal.cycleChip(e.path), handle), scope)
    }
  }
}

/** The canvas's host widgets: Keliver material, with the browser's fetch for images. */
internal fun editorWidgetSystem(host: LegacyCanvasHost): EditorWidgetSystem = ComposeUiKeliverMaterialWidgetSystem(host.imageLoader())

/** The canvas's host widgets. */
internal typealias EditorWidgetSystem = dev.keliver.material.widget.KeliverMaterialWidgetSystem<@Composable (Modifier) -> Unit>

/** The legacy canvas: keliver-material's protocol and renderers, drawing the host's tree with RenderNode. */
@Composable
private fun LegacyCanvas(host: LegacyCanvasHost) {
  val entry = host.entry
  val widgetSystem = remember { editorWidgetSystem(host) }
  val root = remember { ComposeWidgetChildren() }

  // Stand up the fat client: a guest composition + a host renderer, talking via
  // the in-memory protocol. Runs while the shown document is of the legacy kind.
  LaunchedEffect(Unit) {
    // C3: component instances render via transparent expansion; the whole
    // expansion carries the INSTANCE handle so click-to-select picks the
    // instance (one selectable unit), never an internal expanded primitive.
    // K1: the instance's parent scope (RowScope/…) rides along, so the expanded
    // root sits in its parent exactly as the compiled component call does.
    // Compiled component preview: an OPAQUE instance the app's editor has an
    // adapter for draws the app's own compiled component instead of a
    // placeholder (docs/COMPILED_COMPONENT_PREVIEW.md).
    installComponentPreview(entry, host)
    host.runGuest(
      root = root,
      hostProtocol = KeliverMaterialHostProtocol.Factory.create(JSON, ProtocolMismatchHandler.Throwing),
      guestFactory = KeliverMaterialProtocolWidgetSystemFactory,
      widgetSystem = widgetSystem,
      onError = { host.compositionFailed(it) },
    ) {
      // P3-12: the per-app preview entry (the app's REAL presenters are compiled in) hosts the
      // live presenter INSIDE the guest composition, before RenderNode reads the mocks it feeds.
      host.LivePresenterHost()
      // K5: inside the app's own screen wrapper (its Theme), as on a device.
      AppScreenFrame(entry) {
        key(host.canvasGeneration) {
          val tree = selectionTagged(host.tree)
          RenderNode(if (host.showsComponent) componentStage(tree) else tree)
        }
      }
    }
  }

  host.Viewport(scrollsItself = screenScrollsItself(host.tree, host.components)) { root.Render() }
}

/** The palette's preview (owner, 25 Oct): [node] drawn by the canvas's own renderer, centred in its card. */
@Composable
private fun LegacyPalettePreview(host: LegacyCanvasHost, node: WidgetNode?, onFailure: () -> Unit) {
  val entry = host.entry
  val widgetSystem = remember { editorWidgetSystem(host) }
  val root = remember { ComposeWidgetChildren() }
  val current = rememberUpdatedState(node)
  val failed = rememberUpdatedState(onFailure)
  LaunchedEffect(Unit) {
    host.runGuest(
      root = root,
      hostProtocol = KeliverMaterialHostProtocol.Factory.create(JSON, ProtocolMismatchHandler.Throwing),
      guestFactory = KeliverMaterialProtocolWidgetSystemFactory,
      widgetSystem = widgetSystem,
      onError = { _: Throwable -> failed.value() },
    ) {
      AppScreenFrame(entry) { current.value?.let { RenderNode(it) } }
    }
  }
  // Centred: a small widget alone in a corner of the card read as missing.
  val content: @Composable () -> Unit = {
    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) { root.Render() }
  }
  val wrapper = entry.hostWrapper
  if (wrapper != null) wrapper.Wrap { content() } else content()
}
