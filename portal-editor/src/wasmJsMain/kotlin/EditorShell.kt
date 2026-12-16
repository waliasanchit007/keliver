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
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeViewport
import coil3.ImageLoader
import coil3.PlatformContext
import dev.keliver.leaks.LeakDetector
import dev.keliver.material.composeui.ComposeUiKeliverMaterialWidgetSystem
import dev.keliver.material.protocol.guest.KeliverMaterialProtocolWidgetSystemFactory
import dev.keliver.material.protocol.host.KeliverMaterialHostProtocol
import dev.keliver.portal.COMPONENT_SOURCE_HANDLE_PROP
import dev.keliver.portal.onDependencyCycle
import dev.keliver.portal.render.AppPreviewEntry
import dev.keliver.portal.render.RenderNode
import dev.keliver.portal.render.resolvePersona
import dev.keliver.portal.render.validatePersonaCatalog
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChangesSink
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.ProtocolWidgetSystemFactory
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.UiChange
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import dev.keliver.widget.compose.ComposeWidgetChildren
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/*
 * portal-editor — the REUSABLE editor shell entry (item ②). Extracted verbatim
 * from web-spike's Main.kt: the app-agnostic wasm-canvas editor runtime. A
 * consumer app depends on this module and ships a thin executable whose main()
 * calls runPortalEditor(itsAppPreviewEntry). See docs/ROADMAP.md item ②.
 *
 *   tree (MutableState) --RenderNode--> guest composition --protocol--> host (canvas)
 *   edit the tree --recompose--> minimal changes --> live preview update
 */

private val JSON = Json { ignoreUnknownKeys = true }

/**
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
  n: dev.keliver.portal.WidgetNode,
  seen: MutableSet<String> = mutableSetOf(),
): Boolean {
  if (n.type in VERTICAL_SCROLLERS) return true
  if (n.type == "Column" && (n.props["overflow"] as? Number)?.toInt() == 1) return true
  val body = editorComponents.spec(n.type)?.body
  if (body != null && seen.add(n.type) && screenScrollsItself(body, seen)) return true
  return n.children.any { screenScrollsItself(it, seen) }
}

/** The selectable handle of a component instance being expanded on the canvas (see installComponentPreview). */
internal fun instanceHandle(node: dev.keliver.portal.WidgetNode): Int =
  (node.props["mod.SelectionTag.handle"] as? Int) ?: node.id

/**
 * K2: an opened component sits inset on the canvas, as it does inside a screen, not flush with the
 * frame's edges. The stage is no node of the document: it has no selection tag, so nothing selects it.
 */
internal fun componentStage(root: dev.keliver.portal.WidgetNode): dev.keliver.portal.WidgetNode =
  dev.keliver.portal.WidgetNode(
    "Column",
    mapOf("width" to 1, "margin.start" to 16.0, "margin.end" to 16.0, "margin.top" to 24.0, "margin.bottom" to 24.0),
    listOf(root),
    id = -1,
  )

internal fun selectionTagged(n: dev.keliver.portal.WidgetNode): dev.keliver.portal.WidgetNode {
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
internal fun tagWith(n: dev.keliver.portal.WidgetNode, handle: Int): dev.keliver.portal.WidgetNode {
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
internal fun installComponentPreview(entry: AppPreviewEntry?) {
  val adapters = entry?.compiledComponents.orEmpty()
  dev.keliver.portal.render.compiledComponentProbe = if (adapters.isEmpty()) null else DiscardingCompiledProbe
  dev.keliver.portal.render.componentPreviewInScope = { node, scope ->
    // A component the relay flagged as on a dependency cycle is never drawn
    // compiled: the canvas keeps its placeholder rather than risk recursing.
    val registry = editorComponents
    val compiled = adapters.filterKeys { name -> registry.spec(name)?.onDependencyCycle != true }
    // The handle the canvas selects for this instance: the one it was tagged
    // with (its screen handle, or, nested inside another component's
    // definition, the outer instance's). [node.id] is only right at screen
    // level: inside a definition it is the definition's own id, which can
    // equal an unrelated screen node's handle.
    val handle = instanceHandle(node)
    when (val e = dev.keliver.portal.expandForPreview(node, registry, compiled.keys)) {
      is dev.keliver.portal.Expansion.Transparent -> RenderNode(tagWith(e.tree, handle), scope)
      is dev.keliver.portal.Expansion.Opaque -> {
        val adapter = compiled[e.name]
        if (adapter == null) {
          RenderNode(tagWith(dev.keliver.portal.placeholder(e.name, e.reason), handle), scope)
        } else {
          // [node] is already tagged (selectionTagged / tagWith): the tag rides
          // on the compiled root through the component's `modifier` parameter.
          dev.keliver.portal.render.RenderCompiledComponent(node, scope, adapter) { reason ->
            RenderNode(tagWith(dev.keliver.portal.placeholder(e.name, reason), handle), scope)
          }
        }
      }
      is dev.keliver.portal.Expansion.Cycle -> RenderNode(tagWith(dev.keliver.portal.cycleChip(e.path), handle), scope)
    }
  }
}

/** The web has no hardware back button; a guest that never adds a callback needs nothing here. */
private val NoBackPressedDispatcher = object : OnBackPressedDispatcher {
  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable =
    object : Cancellable {
      override fun cancel() {}
    }
}

/**
 * Separability seam (item ②): the reusable portal-editor SHELL entry. Everything
 * below is app-agnostic — it wires the DOM chrome, the wasm canvas guest/host,
 * component preview, and the live-preview host. A consumer app owns exactly ONE
 * thing: its [AppPreviewEntry] (its real presenters + capability impls compiled
 * in, since wasm has no dynamic linking). To ship a per-app editor, a consumer
 * builds a thin wasmJs executable whose `main()` calls `runPortalEditor(itsEntry)`.
 */
@OptIn(ExperimentalComposeUiApi::class)
public fun runPortalEditor(entry: AppPreviewEntry, flows: dev.keliver.portal.render.AppFlowEntry? = null) {
  // #16: validate and register the app entry BEFORE mounting the DOM chrome;
  // the top bar needs its persona catalog synchronously.
  entry.validatePersonaCatalog()
  dev.keliver.portal.render.appPreviewEntry = entry
  LiveEngine.selectPersona(entry.resolvePersona(null)?.id)
  // #13 F2: register flows BEFORE the chrome mounts (the Flow select reads them).
  dev.keliver.portal.render.appFlowEntry = flows
  mountPortalChrome()
  // ComposeViewport sizes the composition to the device-frame host div (and
  // observes its size), unlike CanvasBasedWindow which fills the window.
  ComposeViewport(viewportContainer = kotlinx.browser.document.getElementById(PREVIEW_HOST_ID)!!) {
    // E42: a glyph the canvas font lacks (✓ ✕ ★ …) falls back to the relay's symbol font — a box
    // ("tofu") in its place said nothing about what the app shows. Without a relay: no fallback.
    val fonts = androidx.compose.ui.platform.LocalFontFamilyResolver.current
    LaunchedEffect(fonts) {
      val bytes = fetchBytes("$SERVER/editor-font") ?: return@LaunchedEffect
      fonts.preload(
        androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.Font("KeliverSymbolFallback", bytes)),
      )
      canvasGeneration.value++ // text already laid out is drawn again, with the fallback
      androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }
    // MS4-30: one canvas per document kind (EditorCanvasSeam.kt). A change of kind recreates the
    // guest composition and its host: the two speak different protocols.
    // canvasGeneration is read first: the component registry (fetchComponents) bumps it, and a components-only change
    // can turn a generated screen Mixed (an app component it used is renamed or gone).
    canvasGeneration.value
    val kind = canvasKindOf(portalDoc.value)
    androidx.compose.runtime.key(kind) {
      when (kind) {
        CanvasKind.Legacy -> LegacyCanvas(entry)
        CanvasKind.Generated -> GeneratedCanvas(entry)
        CanvasKind.Mixed -> MixedKindNotice()
      }
    }
  }
  // Owner, 25 Oct: the palette's preview, drawn by this same renderer in a second canvas.
  mountPalettePreview(entry)
}

/** The legacy canvas: keliver-material's protocol and renderers, drawing [portalTree] with RenderNode. */
@Composable
private fun LegacyCanvas(entry: AppPreviewEntry) {
  val widgetSystem = remember { editorWidgetSystem() }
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
    installComponentPreview(entry)
    runGuest(root, widgetSystem, onError = { LiveEngine.compositionFailed("live preview", it) }) {
      // P3-12: the per-app preview entry (the app's REAL presenters are compiled in) hosts the
      // live presenter INSIDE the guest composition, before RenderNode reads the mocks it feeds.
      LivePresenterHost()
      // K5: inside the app's own screen wrapper (its Theme), as on a device.
      dev.keliver.portal.render.AppScreenFrame(entry) {
        androidx.compose.runtime.key(canvasGeneration.value) {
          val tree = selectionTagged(portalTree.value)
          RenderNode(if (canvasShowsComponent.value) componentStage(tree) else tree)
        }
      }
    }
  }

  CanvasViewport(entry, scrollsItself = screenScrollsItself(portalTree.value)) { root.Render() }
}

/**
 * The host side of either canvas: the DOM chrome (mountPortalChrome) drives edits to the document; the canvas just
 * shows the live preview. K5: inside the app's host wrapper (its MaterialTheme), as the native host does on a device.
 * The canvas scrolls like the phone: a screen taller than the frame scrolls (wheel, trackpad), as the app's route
 * scrolls it on a device. A screen that [scrollsItself] keeps its own scrolling: a vertical scroller measured inside
 * another one fails.
 */
@Composable
internal fun CanvasViewport(entry: AppPreviewEntry, scrollsItself: Boolean, render: @Composable () -> Unit) {
  val hostWrapper = entry.hostWrapper
  val canvasScroll = rememberScrollState()
  // E25: the outline reveals an off-screen node by scrolling the canvas.
  val scrollScope = rememberCoroutineScope()
  DisposableEffect(scrollsItself) {
    canvasScroller = if (scrollsItself) null else { dy -> scrollScope.launch { canvasScroll.animateScrollBy(dy) } }
    onDispose { canvasScroller = null }
  }
  val content: @Composable () -> Unit = {
    Box(if (scrollsItself) Modifier.fillMaxSize() else Modifier.fillMaxSize().verticalScroll(canvasScroll)) { render() }
  }
  if (hostWrapper != null) hostWrapper.Wrap { content() } else content()
}

/**
 * A guest composition of [content] rendered into [root] (host widgets of [widgetSystem]) through
 * the in-memory protocol, ticked by the host's frames — until the calling scope is cancelled.
 * [onError]: a failure inside the composition (it never cancels the editor). The legacy canvas's
 * protocols (keliver-material).
 */
internal suspend fun CoroutineScope.runGuest(
  root: ComposeWidgetChildren,
  widgetSystem: EditorWidgetSystem,
  onError: (Throwable) -> Unit,
  content: @Composable () -> Unit,
) = runGuest(
  root = root,
  hostProtocol = KeliverMaterialHostProtocol.Factory.create(JSON, ProtocolMismatchHandler.Throwing),
  guestFactory = KeliverMaterialProtocolWidgetSystemFactory,
  widgetSystem = widgetSystem,
  onError = onError,
  widgetVersion = EDITOR_WIDGET_VERSION.toUInt(),
  content = content,
)

/**
 * MS4-30: [runGuest] on any protocol pair: [guestFactory]'s guest widgets, sent to [hostProtocol]'s
 * host widgets of [widgetSystem] under [root]. [widgetVersion] is the host's widget version the guest
 * is told (the generated canvas's host is this build's, the newest: [UInt.MAX_VALUE]).
 */
internal suspend fun <W : Any> CoroutineScope.runGuest(
  root: Widget.Children<W>,
  hostProtocol: HostProtocol,
  guestFactory: ProtocolWidgetSystemFactory,
  widgetSystem: WidgetSystem<W>,
  onError: (Throwable) -> Unit,
  widgetVersion: UInt = UInt.MAX_VALUE,
  content: @Composable () -> Unit,
) {
  val guestAdapter = DefaultGuestProtocolAdapter(
    hostVersion = guestRedwoodVersion,
    widgetSystemFactory = guestFactory,
  )

  // Host side. Its event sink is the REVERSE CHANNEL: a tap on a rendered widget
  // becomes a UiEvent, which we hand straight back to the guest as a protocol Event.
  val hostAdapter = HostProtocolAdapter(
    guestVersion = guestRedwoodVersion,
    container = root,
    protocol = hostProtocol,
    widgetSystem = widgetSystem,
    eventSink = UiEventSink { uiEvent -> guestAdapter.sendEvent(uiEvent.toProtocol()) },
    leakDetector = LeakDetector.none(),
  )

  // Guest -> host: every batch of guest Changes is applied to the host tree in
  // memory (no JSON document; the Changes already carry encoded property values).
  guestAdapter.initChangesSink(
    object : ChangesSink {
      override fun sendChanges(changes: List<Change>) {
        hostAdapter.sendChanges(changes.mapNotNull { UiChange.fromProtocol(hostProtocol, it) })
      }
    },
  )

  // The guest composition runs on its own frame clock, which we tick from the
  // host's real frames — so guest recomposition AND animations stay in sync.
  val guestClock = BroadcastFrameClock()
  // Keep a bad consumer presenter/render from cancelling the editor shell.
  // Compose does not permit a try/catch directly around @Composable calls;
  // its recomposer reports the failure through this isolated child scope.
  val guestErrors = CoroutineExceptionHandler { _, error -> onError(error) }
  val guestScope = CoroutineScope(
    this.coroutineContext + SupervisorJob(this.coroutineContext[Job]) + guestClock + guestErrors,
  )
  val composition = ProtocolRedwoodComposition(
    scope = guestScope,
    guestAdapter = guestAdapter,
    widgetVersion = widgetVersion,
    onBackPressedDispatcher = NoBackPressedDispatcher,
    saveableStateRegistry = null,
    uiConfigurations = MutableStateFlow(UiConfiguration()),
  )
  composition.setContent(content)
  guestAdapter.emitChanges() // initial render

  while (true) {
    withFrameNanos { nanos -> guestClock.sendFrame(nanos) }
    guestAdapter.emitChanges() // flush whatever the recomposition produced
  }
}

/** The canvas's host widgets. */
internal typealias EditorWidgetSystem = dev.keliver.material.widget.KeliverMaterialWidgetSystem<@Composable (Modifier) -> Unit>

/** The canvas's host widgets: Keliver material, with the browser's fetch for images. */
internal fun editorWidgetSystem(): EditorWidgetSystem = ComposeUiKeliverMaterialWidgetSystem(editorImageLoader())

/** The canvas's image loader: the browser's fetch, and a broken image drawn as one. */
internal fun editorImageLoader(): ImageLoader =
  ImageLoader.Builder(PlatformContext.INSTANCE)
    // wasm has no built-in Coil network stack — register the browser-fetch one.
    .components { add(BrowserFetchFetcher.Factory()) }
    // E29: an image that did not load is drawn as one, never as empty space.
    .error { brokenImage }
    .build()

/**
 * MS4-30: the generated canvas's images. coil's renderers call Coil's `AsyncImage`, which takes the singleton loader:
 * the editor's, set once (a loader set before, by an app's editor entry, is kept).
 */
internal fun installEditorImageLoader() {
  coil3.SingletonImageLoader.setSafe { editorImageLoader() }
}
