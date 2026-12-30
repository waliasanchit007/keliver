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
@file:OptIn(KeliverWidgetDecoratorApi::class)

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory
import dev.keliver.compose.core.composeui.KeliverWidgetDecoratorApi
import dev.keliver.compose.core.composeui.LocalWidgetDecorator
import dev.keliver.compose.core.composeui.ScopedChildren
import dev.keliver.compose.core.composeui.WidgetDecorator
import dev.keliver.compose.core.modifier.ExtraSemantics
import dev.keliver.compose.material3overlays.composeui.ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory
import dev.keliver.compose.material3pickers.composeui.ComposeUiKeliverComposeMaterial3PickersWidgetFactory
import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.portal.compose.render.CanvasComponent
import dev.keliver.portal.compose.render.CanvasEnv
import dev.keliver.portal.compose.render.CanvasHost
import dev.keliver.portal.compose.render.ComposeCanvas
import dev.keliver.portal.compose.render.EDITOR_NODE_TAG
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.render.AppPreviewEntry
import dev.keliver.portal.render.PreviewBindings
import dev.keliver.protocol.host.ProtocolMismatchHandler
import kotlinx.serialization.json.Json

/*
 * MS4-30 slice 2: the seam between the editor shell and its two canvases. A document read from
 * Compose-shaped code (its widgets are `<guest fq>#<tag>` nodes) is drawn by the GENERATED canvas:
 * portal-compose-render's ComposeCanvas in a guest composition on the product root's protocol, hosted
 * by the product groups' renderers under a ScopedChildren root. Every other document keeps the LEGACY
 * canvas (RenderNode, keliver-material). One kind per screen (owner decision 7, 2026-12-14): a document
 * mixing the two is not drawn, and says so. The shell keys its canvas on the kind, so a change of kind
 * recreates the guest composition and its host.
 */

/** Which canvas draws a document. */
internal enum class CanvasKind { Legacy, Generated, Mixed }

/** Nodes neither canvas draws as a widget of either kind: logic, slots, lazy-list blocks and code. */
private fun isLogicType(type: String): Boolean =
  type == "Repeat" || type == "Condition" || type == dev.keliver.portal.ELSE_TYPE || type.startsWith("slot:") || type.startsWith("lazy:")

/**
 * The kind of [root]: Generated when its widgets are all Compose nodes (`<fq>#<tag>`), Legacy when none is, Mixed when
 * it has both. A document with no widget at all (only code, or nothing loaded yet) is Legacy, as before MS4-30. An app
 * component's instance ([isComponent]) is of neither kind: a generated screen may use one (owner decision 8; the
 * generated canvas expands it, or draws a placeholder).
 */
internal fun canvasKindOf(root: DocNode?, isComponent: (String) -> Boolean = { editorComponents.spec(it) != null }): CanvasKind {
  var compose = false
  var legacy = false
  fun walk(n: DocNode) {
    if (n !is DocNode.Widget) return
    when {
      n.synthetic || isLogicType(n.type) || isComponent(n.type) -> Unit
      '#' in n.type -> compose = true
      else -> legacy = true
    }
    n.children.forEach(::walk)
  }
  root?.let(::walk)
  return when {
    compose && legacy -> CanvasKind.Mixed
    compose -> CanvasKind.Generated
    else -> CanvasKind.Legacy
  }
}

/**
 * The document the canvas draws, next to [portalTree] (its legacy projection): the generated canvas reads the document
 * itself. Set wherever [portalTree] is.
 */
internal val portalDoc = mutableStateOf<DocNode?>(null)

/** The simple names of Compose widgets that scroll vertically by themselves. */
private val GENERATED_VERTICAL_SCROLLERS = setOf("LazyColumn", "LazyVerticalGrid", "LazyVerticalStaggeredGrid", "VerticalPager")

/** Whether a generated document scrolls vertically by itself (a lazy column, a `verticalScroll`), as [screenScrollsItself]. */
internal fun generatedScrollsItself(n: DocNode?): Boolean {
  if (n !is DocNode.Widget) return false
  if (n.type.substringBefore('#').substringAfterLast('.') in GENERATED_VERTICAL_SCROLLERS) return true
  if (n.modifiers.keys.any { ':' in it && '.' !in it && it.substringAfter(':').substringBefore('#') == "verticalScroll" }) return true
  return n.children.any(::generatedScrollsItself)
}

// ── Preview values ──────────────────────────────────────────────────────────

/** Each Repeat's source field in [root], with its item variable. */
internal fun repeatSources(root: DocNode?): Map<String, String> {
  val out = LinkedHashMap<String, String>()
  fun walk(n: DocNode) {
    if (n !is DocNode.Widget) return
    if (n.type == "Repeat") {
      val items = (n.props["items"] as? PropValue.Lit)?.s
      if (items != null) out[items] = (n.props["item"] as? PropValue.Lit)?.s ?: "it"
    }
    n.children.forEach(::walk)
  }
  root?.let(::walk)
  return out
}

/**
 * A binding's preview value from the editor's preview values ([PreviewBindings.mocks], text; Live writes the
 * presenter's there too): a Repeat's source is its rows ([PreviewBindings.rowCount] of them, as the legacy canvas
 * draws), each a [MockRow]; any other field its text, or `{field}` when it has none (as the legacy canvas shows it).
 */
internal fun previewValue(field: String, repeats: Map<String, String>, mocks: Map<String, String>): Any? {
  val itemVar = repeats[field]
  if (itemVar != null) {
    val rows = mocks[field]?.trim()?.toIntOrNull()?.coerceIn(0, 10) ?: 3
    return List(rows) { MockRow(field, itemVar, it, mocks) }
  }
  return mocks[field] ?: "{$field}"
}

/**
 * One preview row of the list [itemsField] (item variable [itemVar]): its field `x` is the [index]th of the `|`-separated
 * values of `<itemsField>.<itemVar>.x` (or `<itemVar>.x`), the last when there are fewer, as the legacy canvas's rows
 * (`resolveItemRow`); `{<itemVar>.x}` when there is none.
 */
internal class MockRow(
  private val itemsField: String,
  private val itemVar: String,
  private val index: Int,
  private val mocks: Map<String, String>,
) : AbstractMap<String, Any?>() {
  override fun get(key: String): Any? {
    val raw = mocks["$itemsField.$itemVar.$key"] ?: mocks["$itemVar.$key"]
    val rows = raw?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() }
    return if (rows.isNullOrEmpty()) "{$itemVar.$key}" else rows[minOf(index, rows.size - 1)]
  }

  override fun containsKey(key: String): Boolean = true

  override val entries: Set<Map.Entry<String, Any?>>
    get() {
      val prefixes = listOf("$itemsField.$itemVar.", "$itemVar.")
      val keys = mocks.keys.mapNotNull { k -> prefixes.firstOrNull { k.startsWith(it) }?.let { k.removePrefix(it) } }.distinct().sorted()
      return keys.associateWith { key -> get(key) }.entries
    }
}

/**
 * The editor's [CanvasEnv] for [root]: preview values ([previewValue]), actions to the editor's sink (the console, or
 * the real presenter in Live), problems to [CanvasProblems], and node tags on (selection).
 */
internal fun editorCanvasEnv(root: DocNode, mocks: Map<String, String> = PreviewBindings.mocks): CanvasEnv {
  val repeats = repeatSources(root)
  return CanvasEnv(
    object : CanvasHost {
      override val tagNodes: Boolean = true

      override fun bind(field: String): Any? = previewValue(field, repeats, mocks)

      override fun action(name: String, argument: Any?) = PreviewBindings.actionSink(name, argument?.toString())

      override fun problem(message: String) = CanvasProblems.report(describeProblem(message))

      override fun component(name: String): CanvasComponent? = canvasComponentOf(name)
    },
  )
}

private const val NOT_IN_CATALOG = " is not a widget of the generated catalog"

/**
 * The canvas's [problem] as the panel words it. An app component is drawn by the canvas (expanded, or as a placeholder
 * it reports as `<Name> is an app component drawn as a placeholder: <why>`); a name the canvas found in no catalog and
 * [isComponent] knows as one (a registry the canvas was not given) is named as a component, not as a missing widget.
 */
internal fun describeProblem(problem: String, isComponent: (String) -> Boolean = { editorComponents.spec(it) != null }): String {
  if (!problem.endsWith(NOT_IN_CATALOG)) return problem
  val name = problem.removeSuffix(NOT_IN_CATALOG)
  return if (isComponent(name)) "$name is an app component the canvas was not given a definition for" else problem
}

// ── Problems ────────────────────────────────────────────────────────────────

/**
 * What the generated canvas did not draw in the document now shown, and why (ComposeCanvas reports each), for the
 * Preview fidelity panel. Reset when another document is drawn; the panel hears of a change once per frame.
 */
internal object CanvasProblems {
  private val seen = LinkedHashSet<String>()
  private var shown: DocNode? = null
  private var changed = false

  /** Called when the problems changed (the editor re-renders the panel). */
  var onChange: () -> Unit = {}

  fun problems(): List<String> = seen.toList()

  /** [root] is drawn now: another document's problems go. */
  fun begin(root: DocNode?) {
    if (root === shown) return
    shown = root
    if (seen.isNotEmpty()) {
      seen.clear()
      changed = true
    }
  }

  fun report(problem: String) {
    if (seen.add(problem)) changed = true
  }

  /** Tells [onChange] once if anything changed since the last call. */
  fun flush() {
    if (!changed) return
    changed = false
    onChange()
  }

  /** The generated canvas left (another kind of screen is shown): its problems go, and the panel hears so. */
  fun leave() {
    shown = null
    if (seen.isEmpty()) return
    seen.clear()
    changed = true
    flush()
  }

  internal fun clear() {
    seen.clear()
    shown = null
    changed = false
  }
}

/** How many of [CanvasProblems] the panel lists; the rest are counted. */
private const val PROBLEMS_SHOWN = 12

/** The Preview fidelity panel's part: what the generated canvas did not draw, and why. Nothing when it drew everything. */
internal fun appendCanvasProblems(panel: org.w3c.dom.Element) {
  val problems = CanvasProblems.problems()
  if (problems.isEmpty()) return
  val title = Ui.el("div", "", "⚠ Not drawn on the canvas: ${problems.size}")
  title.setAttribute("style", "font-weight:600; margin-top:7px; color:var(--warn, #e0a030);")
  panel.appendChild(title)
  problems.take(PROBLEMS_SHOWN).forEach { panel.appendChild(Ui.el("div", "muted", it)) }
  if (problems.size > PROBLEMS_SHOWN) panel.appendChild(Ui.el("div", "muted", "… and ${problems.size - PROBLEMS_SHOWN} more"))
  panel.appendChild(Ui.el("div", "muted", "The app's code is unchanged: the device draws the screen as compiled."))
}

// ── Selection ───────────────────────────────────────────────────────────────

private val EDITOR_TAG = Regex(Regex.escape(EDITOR_NODE_TAG) + "(-?[0-9]+)")

/** The document handle a widget's guest modifier names through the canvas's node tag (`testTag`, sent as `ExtraSemantics`), or null. */
internal fun editorHandleOf(modifier: KeliverModifier): Int? {
  var handle: Int? = null
  modifier.forEach { e -> if (handle == null && e is ExtraSemantics) handle = EDITOR_TAG.find(e.block)?.groupValues?.get(1)?.toIntOrNull() }
  return handle
}

/**
 * The host hook (keliver-compose-core-composeui's [WidgetDecorator]): a widget the generated canvas tagged reports its
 * bounds for its node to [editorSelection], as the legacy canvas's `SelectionTag` does, so click-to-select, hover and
 * the outline's reveal work on both canvases alike.
 */
internal object EditorSelectionDecorator : WidgetDecorator {
  override fun decorate(modifier: KeliverModifier): Modifier? = editorHandleOf(modifier)?.let(::SelectionBoundsElement)
}

/** Reports the widget's bounds for [handle] as its own reporter, and withdraws them when it leaves (as the legacy `SelectionTag`). */
private data class SelectionBoundsElement(val handle: Int) : ModifierNodeElement<SelectionBoundsNode>() {
  override fun create(): SelectionBoundsNode = SelectionBoundsNode(handle)

  override fun update(node: SelectionBoundsNode) {
    node.retag(handle)
  }
}

private class SelectionBoundsNode(private var handle: Int) :
  Modifier.Node(),
  GlobalPositionAwareModifierNode {
  override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
    val full = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
    editorSelection.report(handle, this, full, coordinates.boundsInRoot())
  }

  override fun onDetach() {
    editorSelection.remove(this)
  }

  fun retag(newHandle: Int) {
    if (newHandle != handle) {
      editorSelection.remove(this)
      handle = newHandle
    }
  }
}

// ── The generated canvas ────────────────────────────────────────────────────

private val GENERATED_JSON = Json { ignoreUnknownKeys = true }

/** The optional features this canvas has as a host: its renderers draw recordings, and move them with an animation. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
internal val CANVAS_HOST_FEATURES: Set<String> = setOf(KeliverHostFeatures.RECORDED_DRAW_1, KeliverHostFeatures.RECORDED_DRAW_2)

/**
 * The generated canvas: the product root's guest and host protocols, a [ScopedChildren] root, every product group's
 * renderers (owner decision 6: core, coil, pickers, overlays, icons-core; icons-extended draws its placeholder), and the
 * selection hook. The guest composition hosts the Live presenter, then draws [portalDoc] with [ComposeCanvas].
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun GeneratedCanvas(entry: AppPreviewEntry) {
  val root = remember { ScopedChildren() }
  LaunchedEffect(Unit) {
    installEditorImageLoader()
    runGuest(
      root = root,
      hostProtocol = KeliverComposeHostProtocol.create(GENERATED_JSON, ProtocolMismatchHandler.Throwing),
      guestFactory = KeliverComposeProtocolWidgetSystemFactory,
      widgetSystem = keliverComposeWidgetSystem(
        coil = ComposeUiKeliverComposeCoilWidgetFactory(),
        iconsExtended = null,
        material3Pickers = ComposeUiKeliverComposeMaterial3PickersWidgetFactory(),
        material3Overlays = ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory(),
      ),
      onError = { LiveEngine.compositionFailed("live preview", it) },
    ) {
      CompositionLocalProvider(LocalHostFeatures provides CANVAS_HOST_FEATURES) {
        LivePresenterHost()
        // The app's screen wrapper (K5) is a legacy guest's: a generated app's comes with its own editor entry (MS4-53).
        GeneratedDocument()
      }
    }
  }
  DisposableEffect(Unit) { onDispose { CanvasProblems.leave() } }
  CompositionLocalProvider(LocalWidgetDecorator provides EditorSelectionDecorator) {
    CanvasViewport(entry, scrollsItself = generatedScrollsItself(portalDoc.value)) { root.Render(null) }
  }
}

/** Inside the guest composition: the document now shown, redrawn whole on [canvasGeneration]. */
@Composable
private fun GeneratedDocument() {
  val doc = portalDoc.value ?: return
  androidx.compose.runtime.key(canvasGeneration.value) {
    val env = remember(doc) { editorCanvasEnv(doc) }
    CanvasProblems.begin(doc)
    ComposeCanvas(componentStaged(doc, canvasShowsComponent.value), env)
    SideEffect { CanvasProblems.flush() }
  }
}

/** The stage's handle: no document node has it (the stage is selectable by no click; a hit on an absent node is passed over). */
private const val STAGE_HANDLE = Int.MAX_VALUE.toLong()

/**
 * K2, as the legacy canvas's `componentStage`: an opened component ([showsComponent]) sits inset (16 dp at the sides, 24
 * above and below), not flush with the frame's edges, so the selection tag of its root fits above it. A screen is
 * [doc] unchanged. The stage is a Box the canvas draws, no node of the document.
 */
internal fun componentStaged(doc: DocNode, showsComponent: Boolean): DocNode {
  if (!showsComponent) return doc
  fun dp(v: Int) = PropValue.Lit("c", s = v.toString())
  return DocNode.Widget(
    handle = dev.keliver.portal.document.Handle(STAGE_HANDLE),
    type = "dev.keliver.compose.foundation.layout.Box#1",
    modifiers = mapOf(
      "0:padding#2" to PropValue.Lit("b", b = true),
      "0:padding#2.horizontal" to dp(16),
      "0:padding#2.vertical" to dp(24),
    ),
    children = listOf(doc),
  )
}

/** Owner decision 7: a screen mixing legacy and generated widgets is not drawn; the canvas says why. */
@Composable
internal fun MixedKindNotice() {
  Box(Modifier.fillMaxSize().padding(24.dp)) {
    Text(MIXED_KIND_NOTICE)
  }
}

internal const val MIXED_KIND_NOTICE: String =
  "This screen mixes Keliver's legacy widgets with Compose-generated ones, and the canvas draws one kind per screen. " +
    "Move it to one kind (0.5 apps are generated-only) to see it here; its code is unchanged."
