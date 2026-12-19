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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect
import coil3.ImageLoader
import dev.keliver.portal.ComponentRegistry
import dev.keliver.portal.WidgetCatalog
import dev.keliver.portal.WidgetNode
import dev.keliver.portal.render.AppPreviewEntry
import dev.keliver.protocol.guest.ProtocolWidgetSystemFactory
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem

/*
 * MS4-53 slice 3: the seam legacy's canvas plugs into. The published editor draws the GENERATED canvas only; a
 * consumer that still edits legacy (keliver-material) screens, today only Keliver's own dogfood
 * (`portal-editor-legacy`, unpublished), passes a [LegacyEditorSupport] to `runPortalEditor`. Without one a legacy
 * screen is not drawn and says so, and documents are typed against an empty catalog (a generated `<fq>#<tag>`
 * document is typed against nothing in the catalog either way).
 */

/**
 * Click-to-select's geometry: where each node's widgets are on the canvas. Both canvases report into one
 * [EditorSelection]; the DOM chrome hit-tests taps and draws its overlays from it. The default is the editor's own
 * ([DefaultEditorSelection]); legacy's canvas reports into keliver-material's registry, so its support object returns
 * a view of that one.
 */
public interface EditorSelection {
  /** Each handle's bounds: the union of the rects of every widget drawing it (observable). */
  public val bounds: Map<Int, Rect>

  /** [reporter]'s current [rect] (of which [visible] is on screen), drawing [handle]. */
  public fun report(handle: Int, reporter: Any, rect: Rect, visible: Rect = rect)

  /** [reporter] left the composition. */
  public fun remove(reporter: Any)

  /** Forget every report. */
  public fun clear()

  /** Every non-empty rect currently drawing [handle]. */
  public fun rectsOf(handle: Int): List<Rect>

  /** The innermost (smallest-area) handle at ([x], [y]) that [accept]s, or null. */
  public fun hitTest(x: Float, y: Float, accept: (Int) -> Boolean): Int?
}

/** What the shell gives legacy's canvas: its state and the generic guest runner. Editor-internal: not for apps. */
public interface LegacyCanvasHost {
  public val entry: AppPreviewEntry

  /** The screen's tree (a snapshot-state read, so the canvas composition observes it). */
  public val tree: WidgetNode

  /** Bumped when something the canvas draws with changes outside [tree]; read inside the composition. */
  public val canvasGeneration: Int

  /** K2: whether [tree] is a component's body (drawn on its stage). */
  public val showsComponent: Boolean

  /** The project's component registry (current value). */
  public val components: ComponentRegistry

  /** The editor's widget version a guest is told. */
  public val widgetVersion: UInt

  /** The browser-fetch image loader (a broken image drawn as one). */
  public fun imageLoader(): ImageLoader

  /** A failure inside the guest composition; it never cancels the editor. */
  public fun compositionFailed(error: Throwable)

  /** Composed inside the canvas composition, BEFORE the tree reads the mocks it feeds: the live presenter. */
  @Composable
  public fun LivePresenterHost()

  /** The host side of the canvas: the app's host wrapper, scrolling like the phone ([scrollsItself] keeps its own). */
  @Composable
  public fun Viewport(scrollsItself: Boolean, render: @Composable () -> Unit)

  /** A guest composition of [content] rendered into [root] through the in-memory protocol, until cancelled. */
  public suspend fun <W : Any> runGuest(
    root: Widget.Children<W>,
    hostProtocol: HostProtocol,
    guestFactory: ProtocolWidgetSystemFactory,
    widgetSystem: WidgetSystem<W>,
    onError: (Throwable) -> Unit,
    content: @Composable () -> Unit,
  )
}

/** The legacy (keliver-material) half of the editor, supplied by `portal-editor-legacy`. */
public interface LegacyEditorSupport {
  /** The legacy widget grammar documents are decoded, read and exported under. */
  public val catalog: WidgetCatalog

  /** The playground's "Kotlin snippet" of [tree] under the legacy exporter. */
  public fun exportKotlin(tree: WidgetNode): String

  /** Where legacy's widgets report their bounds. */
  public val selection: EditorSelection

  /** The legacy canvas: keliver-material's protocol and renderers drawing [LegacyCanvasHost.tree]. */
  @Composable
  public fun Canvas(host: LegacyCanvasHost)

  /** The palette preview's canvas: [node] (null: nothing) drawn by the legacy renderer inside the app's frames. */
  @Composable
  public fun PalettePreview(host: LegacyCanvasHost, node: WidgetNode?, onFailure: () -> Unit)
}

/** The editor's own [EditorSelection]: what the generated canvas reports into without legacy. */
public class DefaultEditorSelection : EditorSelection {
  private class Part(val handle: Int, val rect: Rect, val visible: Rect)

  private val boundsState = mutableStateMapOf<Int, Rect>()
  private val parts = HashMap<Any, Part>()
  private val reportersOf = HashMap<Int, MutableSet<Any>>()

  override val bounds: Map<Int, Rect> get() = boundsState

  override fun report(handle: Int, reporter: Any, rect: Rect, visible: Rect) {
    val previous = parts.put(reporter, Part(handle, rect, visible))
    if (previous != null && previous.handle != handle) detach(previous.handle, reporter)
    reportersOf.getOrPut(handle) { LinkedHashSet() }.add(reporter)
    recompute(handle)
  }

  override fun remove(reporter: Any) {
    val previous = parts.remove(reporter) ?: return
    detach(previous.handle, reporter)
  }

  override fun clear() {
    parts.clear()
    reportersOf.clear()
    boundsState.clear()
  }

  override fun rectsOf(handle: Int): List<Rect> =
    reportersOf[handle].orEmpty().mapNotNull { parts[it]?.rect }.filter { !it.isEmpty }

  override fun hitTest(x: Float, y: Float, accept: (Int) -> Boolean): Int? =
    parts.values
      .filter { p -> !p.visible.isEmpty && x >= p.visible.left && x <= p.visible.right && y >= p.visible.top && y <= p.visible.bottom && accept(p.handle) }
      .minByOrNull { p -> p.rect.width * p.rect.height }
      ?.handle

  private fun detach(handle: Int, reporter: Any) {
    val set = reportersOf[handle] ?: return
    set.remove(reporter)
    if (set.isEmpty()) reportersOf.remove(handle)
    recompute(handle)
  }

  private fun recompute(handle: Int) {
    val rects = rectsOf(handle)
    if (rects.isEmpty()) {
      boundsState.remove(handle)
    } else {
      var u = rects[0]
      for (i in 1 until rects.size) {
        val r = rects[i]
        u = Rect(minOf(u.left, r.left), minOf(u.top, r.top), maxOf(u.right, r.right), maxOf(u.bottom, r.bottom))
      }
      if (boundsState[handle] != u) boundsState[handle] = u
    }
  }
}

/** The legacy half, once [runPortalEditor] was given one; null in the published editor. */
internal var legacySupport: LegacyEditorSupport? = null

/** The geometry both canvases report into and the chrome reads. */
internal var editorSelection: EditorSelection = DefaultEditorSelection()

/** The grammar documents are decoded and read under: legacy's when plugged in, else none ([WidgetCatalog.Empty]). */
internal val editorCatalog: WidgetCatalog get() = legacySupport?.catalog ?: WidgetCatalog.Empty
