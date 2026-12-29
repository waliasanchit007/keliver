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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import coil3.ImageLoader
import coil3.PlatformContext
import dev.keliver.leaks.LeakDetector
import dev.keliver.portal.ComponentRegistry
import dev.keliver.portal.WidgetNode
import dev.keliver.portal.render.AppPreviewEntry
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
import dev.keliver.protocol.host.TreeWeights
import dev.keliver.protocol.host.UiChange
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/*
 * portal-editor — the REUSABLE editor shell entry (item ②). Extracted verbatim
 * from web-spike's Main.kt: the app-agnostic wasm-canvas editor runtime. A
 * consumer app depends on this module and ships a thin executable whose main()
 * calls runPortalEditor(itsAppPreviewEntry). See docs/ROADMAP.md item ②.
 *
 *   tree (MutableState) --ComposeCanvas--> guest composition --protocol--> host (canvas)
 *   edit the tree --recompose--> minimal changes --> live preview update
 *
 * MS4-53 slice 3: this module draws the GENERATED canvas. Legacy's (keliver-material, RenderNode) lives in the
 * unpublished `portal-editor-legacy` and plugs in through [LegacyEditorSupport] (EditorLegacySeam.kt).
 */

/**
 * Separability seam (item ②): the reusable portal-editor SHELL entry. Everything
 * below is app-agnostic — it wires the DOM chrome, the wasm canvas guest/host,
 * and the live-preview host. A consumer app owns exactly ONE
 * thing: its [AppPreviewEntry] (its real presenters + capability impls compiled
 * in, since wasm has no dynamic linking). To ship a per-app editor, a consumer
 * builds a thin wasmJs executable whose `main()` calls `runPortalEditor(itsEntry)`.
 */
public fun runPortalEditor(entry: AppPreviewEntry, flows: dev.keliver.portal.render.AppFlowEntry? = null) {
  runPortalEditor(entry, flows, legacy = null)
}

/**
 * [runPortalEditor] with legacy's canvas plugged in ([legacy], from `portal-editor-legacy`, which Keliver's own
 * dogfood uses until MS6). Without it a legacy screen is not drawn and the canvas says so.
 */
@OptIn(ExperimentalComposeUiApi::class)
public fun runPortalEditor(
  entry: AppPreviewEntry,
  flows: dev.keliver.portal.render.AppFlowEntry? = null,
  legacy: LegacyEditorSupport?,
) {
  // The legacy half first: the chrome decodes documents and hit-tests against it from its first frame.
  legacySupport = legacy
  if (legacy != null) editorSelection = legacy.selection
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
        CanvasKind.Legacy -> {
          val support = legacy
          if (support != null) support.Canvas(EditorLegacyHost(entry)) else LegacyUnavailableNotice()
        }
        CanvasKind.Generated -> GeneratedCanvas(entry)
        CanvasKind.Mixed -> MixedKindNotice()
      }
    }
  }
  // Owner, 25 Oct: the palette's preview, drawn by the legacy renderer in a second canvas (legacy screens only).
  if (legacy != null) mountPalettePreview(entry, legacy)
}

/** What the shell gives legacy's canvas (see [LegacyCanvasHost]). */
internal class EditorLegacyHost(override val entry: AppPreviewEntry) : LegacyCanvasHost {
  override val tree: WidgetNode get() = portalTree.value
  override val canvasGeneration: Int get() = currentCanvasGeneration()
  override val showsComponent: Boolean get() = canvasShowsComponent.value
  override val components: ComponentRegistry get() = editorComponents
  override val widgetVersion: UInt = EDITOR_WIDGET_VERSION.toUInt()

  override fun imageLoader(): ImageLoader = editorImageLoader()

  override fun compositionFailed(error: Throwable) {
    LiveEngine.compositionFailed("live preview", error)
  }

  @Composable
  override fun LivePresenterHost() {
    HostLivePresenter()
  }

  @Composable
  override fun Viewport(scrollsItself: Boolean, render: @Composable () -> Unit) {
    CanvasViewport(entry, scrollsItself, render)
  }

  override suspend fun <W : Any> runGuest(
    root: Widget.Children<W>,
    hostProtocol: HostProtocol,
    guestFactory: ProtocolWidgetSystemFactory,
    widgetSystem: WidgetSystem<W>,
    onError: (Throwable) -> Unit,
    content: @Composable () -> Unit,
  ) {
    kotlinx.coroutines.coroutineScope {
      runGuest(root, hostProtocol, guestFactory, widgetSystem, onError, widgetVersion, content)
    }
  }
}

/** A legacy (keliver-material) screen in an editor with no legacy canvas: not drawn, and the canvas says why. */
@Composable
internal fun LegacyUnavailableNotice() {
  Box(Modifier.fillMaxSize().padding(24.dp)) {
    Text(LEGACY_UNAVAILABLE_NOTICE)
  }
}

private fun currentCanvasGeneration(): Int = canvasGeneration.value

@Composable
private fun HostLivePresenter() {
  LivePresenterHost()
}

internal const val LEGACY_UNAVAILABLE_NOTICE: String =
  "This screen uses Keliver's legacy widgets, which this editor does not draw (legacy is not published at 0.5.0). " +
    "Move it to Compose-generated widgets to see it here; its code is unchanged."

/** The web has no hardware back button; a guest that never adds a callback needs nothing here. */
private val NoBackPressedDispatcher = object : OnBackPressedDispatcher {
  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable =
    object : Cancellable {
      override fun cancel() {}
    }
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
 * MS4-30: [runGuest] on any protocol pair: [guestFactory]'s guest widgets, sent to [hostProtocol]'s
 * host widgets of [widgetSystem] under [root], through the in-memory protocol, ticked by the host's frames, until
 * the calling scope is cancelled. [onError]: a failure inside the composition (it never cancels the editor).
 * [widgetVersion] is the host's widget version the guest is told (the generated canvas's host is this build's, the
 * newest: [UInt.MAX_VALUE]).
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
    // A browser's stack is about 1 MB (V8's default is 984 KB), like an iPhone main thread's without a larger stack: the limit of a
    // stack that cannot be read (559), not the 1,134 of an 8 MB one. A screen between the two is refused here, as on such an iPhone.
    maxTreeWeight = TreeWeights.forStackBytes(null),
  )

  // Guest -> host: every batch of guest Changes is applied to the host tree in
  // memory (no JSON document; the Changes already carry encoded property values).
  guestAdapter.initChangesSink(
    object : ChangesSink {
      override fun sendChanges(changes: List<Change>) {
        try {
          hostAdapter.sendChanges(changes.mapNotNull { UiChange.fromProtocol(hostProtocol, it) })
        } catch (e: IllegalArgumentException) {
          val message = e.message
          if (message == null || "past this host's limit of" !in message) throw e
          throw IllegalArgumentException("$message. $EDITOR_LIMIT_NOTE", e)
        }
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

/** Added to the canvas's refusal of a tree too heavy: the setting the adapter's message names does not apply here. */
internal const val EDITOR_LIMIT_NOTE: String =
  "The editor's canvas uses a browser's limit (559, a stack of about 1 MB). Android and an iPhone app linked with an 8 MB main " +
    "stack draw up to 1,134, so the screen may draw there: try it on a device"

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
