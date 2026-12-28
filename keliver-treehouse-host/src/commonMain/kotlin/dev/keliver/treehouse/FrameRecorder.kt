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
@file:OptIn(KeliverFrameWidgetApi::class, KeliverFrameMarksApi::class)

package dev.keliver.treehouse

import dev.keliver.protocol.Change
import dev.keliver.protocol.Id
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.SnapshotChangeList
import dev.keliver.protocol.host.UiEvent
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.widget.FrameOrigin
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.LaidOutItems
import dev.keliver.widget.TextLines
import dev.keliver.widget.Widget
import kotlin.concurrent.Volatile
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The host widgets of a content, asked at the `ready` edge. `HostProtocolAdapter.widgetsUnder(id)`
 * is the real one; the recorder takes the answer as a map from node id to widget.
 */
@KeliverFrameFoldApi
public fun interface HostedWidgets {
  /** The host widgets of [id] and everything under it, by node id. A node with no widget is absent. */
  public fun widgetsUnder(id: Id): Map<Int, Widget<*>>
}

/**
 * Whether a retained container shows something other than its first entry (2.3, condition 3). The
 * retained container's renderer (B0) answers from its explicit entry state; until then nothing is
 * navigated.
 */
@KeliverFrameFoldApi
public fun interface RetainedNavigation {
  /** True when [container]'s group [childrenTag] shows an entry other than its first. */
  public fun isNavigatedInside(container: FoldNode, childrenTag: Int): Boolean

  public companion object {
    public val NeverNavigated: RetainedNavigation = RetainedNavigation { _, _ -> false }
  }
}

/**
 * Where the recorder runs the encode and the [FrameStore] write, off the UI thread. One executor, one
 * thread at a time, so writes of a content keep their order (A4a passes a single-thread executor).
 */
@KeliverFrameFoldApi
public fun interface FrameWriteExecutor {
  public fun execute(task: () -> Unit)

  public companion object {
    /** Runs the task on the calling thread: for tests that do not care about threads. */
    public val Inline: FrameWriteExecutor = FrameWriteExecutor { it() }
  }
}

/** What the recorder did: it writes at most once per content. */
@KeliverFrameFoldApi
public sealed interface FrameRecording {
  /** The frame was stored, [bytes] long. */
  public class Written(public val bytes: Int) : FrameRecording

  /** Nothing was stored, for [reason] (the first condition of 2.3 that failed). */
  public class Skipped(public val reason: String) : FrameRecording
}

/**
 * The recorder's two telemetry calls (`cachedFrame.written`, `cachedFrame.writeSkipped`). A call may
 * come from the recorder's writer thread (after a store write), or from the UI thread (a skip decided
 * there), so an implementation must be safe to call from any thread.
 */
@KeliverFrameFoldApi
public interface FrameRecorderListener {
  public fun written(bytes: Int) {}

  /** [reason] is a fixed code, never content: see [FrameRecorder]. */
  public fun writeSkipped(reason: String) {}

  public companion object {
    public val None: FrameRecorderListener = object : FrameRecorderListener {}
  }
}

/** The tag of a widget's `modifierEvent` property in every Keliver schema (`@Property(1000)`): modifiers' callbacks come back on it. */
private const val MODIFIER_EVENT_TAG = 1000

/**
 * The generated `<Schema>FrameRules` (docs/SHOW_BEFORE_COMPUTE.md 2.4) in one value. The generated
 * object carries the lists under these names, so wiring is one call:
 *
 * ```
 * RecordingRules(
 *   replayableWidgets = MyFrameRules.replayableWidgets,
 *   atOriginWidgets = MyFrameRules.atOriginWidgets,
 *   …
 * )
 * ```
 *
 * No parameter has a default, so a list the caller leaves out does not compile. What an empty list
 * means: empty `replayableWidgets` and `replayableModifiers` make everything block; an empty
 * `knownWidgetProperties` / `knownModifierProperties` makes every property block (they are the
 * allowlist); but an empty `urlWidgetProperties`, `positionKeyWidgetProperties` or
 * `neverCachedWidgetProperties` (and the modifier forms) is OPEN: a URL or a key is then stored as
 * it is, and a never-cached property too. An empty `blockingWidgetProperties` (and the modifier form)
 * means a `@BlocksFrameWhenTrue` property never blocks, and empty `atOriginWidgets` /
 * `atOriginModifiers` mean nothing has a recorded position. `textWidgetProperties` empty keeps every string. So pass
 * the generated object's lists whole, and never a subset.
 */
@KeliverFrameFoldApi
public class RecordingRules(
  public val replayableWidgets: Set<Int>,
  public val replayableModifiers: Set<Int>,
  public val atOriginWidgets: Set<Int>,
  public val atOriginModifiers: Set<Int>,
  public val blockingWidgetProperties: Map<Int, Set<Int>>,
  public val blockingModifierProperties: Map<Int, Set<String>>,
  public val textWidgetProperties: Map<Int, Set<Int>>,
  public val textModifierProperties: Map<Int, Set<String>>,
  public val neverCachedWidgetProperties: Map<Int, Set<Int>>,
  public val neverCachedModifierProperties: Map<Int, Set<String>>,
  public val urlWidgetProperties: Map<Int, Set<Int>>,
  public val urlModifierProperties: Map<Int, Set<String>>,
  public val positionKeyWidgetProperties: Map<Int, Set<Int>>,
  public val positionKeyModifierProperties: Map<Int, Set<String>>,
  public val knownWidgetProperties: Map<Int, Set<Int>>,
  public val knownModifierProperties: Map<Int, Set<String>>,
  public val textPathWidgetProperties: Map<Int, Map<Int, Set<String>>>,
  public val textPathModifierProperties: Map<Int, Map<String, Set<String>>>,
  /**
   * Per widget tag, its `@Report` event tags (the generated `reportEvents`): events the host widget
   * sends about its own state, which [FrameRecorder] does not count as input. Empty counts every event
   * as input, so a screen with a lazy list never records (fail closed, but no frame).
   */
  public val reportEvents: Map<Int, Set<Int>>,
  /**
   * Per `@HostReport` modifier tag, the name of its callback-handle property (the generated `reportModifierHandles`):
   * an event on a node's modifier channel that carries one of those handles, or the payload words sent before it, is
   * the host reporting a measurement and is not input. Empty counts every modifier event as input.
   */
  public val reportModifierHandles: Map<Int, Set<String>>,
  /**
   * Per widget tag, the drawing layers its host code nests (the generated `widgetLayers`, from the schema's `@DrawingLayers`; the
   * schema's host protocol answers from the same table): the fold weighs a path as the host adapter does. Empty weighs every widget
   * as plain, which is right only for a schema that declares no layers.
   */
  public val widgetLayers: Map<Int, Int>,
  /** The same per modifier tag (the generated `modifierLayers`). */
  public val modifierLayers: Map<Int, Int>,
  /**
   * Per widget the recorder refuses (the generated `notReplayableWidgetNames`), the name its author knows it by: words for a debug
   * log ([describeSkip]); nothing decides on them. Empty: a skip line carries the tag only.
   */
  public val notReplayableWidgetNames: Map<Int, String> = emptyMap(),
  /** The same for modifiers (the generated `notReplayableModifierNames`). */
  public val notReplayableModifierNames: Map<Int, String> = emptyMap(),
) {
  /**
   * A skip [reason] (`FrameRecorderListener.writeSkipped`'s) for a person reading a DEBUG log: `notReplayable:widget:100000001` becomes
   * `notReplayable:widget:100000001 (StyledText, not @Replayable)`; the first word is unchanged (what a log reader matches on). A reason that
   * names no widget or modifier, or one whose name is not known, comes back as it is. Never content: names are the schema's.
   */
  public fun describeSkip(reason: String): String {
    val parts = reason.split(':')
    if (parts.size != 3 || parts[0] != "notReplayable") return reason
    val tag = parts[2].toIntOrNull() ?: return reason
    val name = when (parts[1]) {
      "widget" -> notReplayableWidgetNames[tag]
      "modifier" -> notReplayableModifierNames[tag]
      else -> null
    } ?: return reason
    return "$reason ($name, not @Replayable)"
  }

  /** The lists [ChangeFolder] reads. */
  public fun foldRules(): FrameFoldRules = FrameFoldRules(
    replayableWidgets = replayableWidgets,
    replayableModifiers = replayableModifiers,
    textWidgetProperties = textWidgetProperties,
    textModifierProperties = textModifierProperties,
    neverCachedWidgetProperties = neverCachedWidgetProperties,
    neverCachedModifierProperties = neverCachedModifierProperties,
    urlWidgetProperties = urlWidgetProperties,
    urlModifierProperties = urlModifierProperties,
    positionKeyWidgetProperties = positionKeyWidgetProperties,
    positionKeyModifierProperties = positionKeyModifierProperties,
    knownWidgetProperties = knownWidgetProperties,
    knownModifierProperties = knownModifierProperties,
    textPathWidgetProperties = textPathWidgetProperties,
    textPathModifierProperties = textPathModifierProperties,
    widgetLayers = widgetLayers,
    modifierLayers = modifierLayers,
  )
}

/**
 * NF5 A3c: the only writer of the cached first frame (docs/SHOW_BEFORE_COMPUTE.md 2.3; I1, I11). It
 * watches one content's change batches, folds them with [ChangeFolder], and writes to [store] once,
 * at the first `ready` edge, if and only if the content is in a clean state. Otherwise it records why
 * not, as [listener]'s `writeSkipped(reason)` and in [recording].
 *
 * **Feeding it, in the order a batch travels** (all on the UI dispatcher):
 * 1. [batchReceived] with the guest's raw batch, before `HostProtocolAdapter` gets it;
 * 2. the adapter applies the batch;
 * 3. [batchApplied]: the recorder only detects the `ready` edge (and the cases that end the recording
 *    with no widget to read: `noMark`, `inconsistent`). [onBatch] does 1 to 3 for a sink that applies
 *    at once;
 * 4. **[laidOut], called after the layout pass that follows a batch which [batchApplied] saw ready**:
 *    only then do the host widgets' `FrameOrigin` and `TextLines` hold the values of this batch, so
 *    only then does the recorder read them and decide. If another batch was received in between
 *    ([batchReceived] without its [batchApplied]), [laidOut] does nothing and A4a calls it again after
 *    the next layout; a batch that arrived and was applied re-checks the edge, so the decision is
 *    always on the latest state.
 *
 * The decision and the fold run on the calling (UI) thread, because they read widget state. The
 * encode and the [FrameStore] write run on [writer]; `listener` and [recording] then report from that
 * thread.
 *
 * Input comes from the root observer through [inputSeen] and from the content's event sink, wrapped by
 * [eventSink]. A4a wires both into `TreehouseContent`; this class has no lifecycle hook, so nothing is
 * ever written at `ON_STOP` or at any other time but the first `ready` edge.
 *
 * **The decision** (first failure wins; every reason is a fixed code):
 * - `noMark`: the content's first batch carries no `cachedFrame` marker (the content never opted in;
 *   this is silent: [recording] says it, the listener is not called), `inconsistent`: a batch the fold
 *   could not follow;
 * - `multipleMarks`: not exactly one node carries the marker (hidden entries count);
 * - `notVisible`: the content is hidden ([contentVisible]) or the marked node is in a hidden entry;
 * - `notRootChild`: the marked node is not a direct child of the root;
 * - `navigatedInside`: [navigation] says a retained container in the marked subtree shows another
 *   than its first entry;
 * - `input`: [inputSeen], or an event that is not a report ([reportEvents]), came before the edge;
 * - `noFrameOrigin:<tag>`: a node the rules list as scrolling has a widget that is not
 *   [FrameOrigin] (fail closed); `notAtOrigin`: one is not at its origin;
 * - `notReplayable:widget:<tag>` or `notReplayable:modifier:<tag>`: the fold's, a widget or modifier
 *   the rules do not list (a dialog, a sheet, a skeleton), `notCachedRoot`;
 * - `refreshing`: a `@BlocksFrameWhenTrue` property is true, or a `@BlocksFrameWhenPresent` one (a host-state handle) is present;
 * - `notMeasured:<tag>`: in `Shell`, a widget with a text to replace is not [TextLines], or returns
 *   null (or too few strings) for a text property (fail closed); `notMeasured:height:<tag>`: the
 *   widget did lay the text out, but no placeholder of its lines would come out as tall (a script
 *   whose font has taller metrics than the placeholder's: Devanagari under Material's line height),
 *   so the frame is not stored rather than moving what is below it at the swap;
 *   `notMeasured:noListening`: the UI layer never called [listeningProvided], so no text hooked its layout
 *   (fail closed: a text without hooks would answer as one never composed);
 * - `layoutStarved`: the UI layer gave up waiting for a quiet layout after the ready edge ([layoutStarved]);
 * - `readyWithdrawn`: the waiting `ready` edge was taken back (or its marker removed) by a later batch
 *   before its layout. That edge was the only one that could write (condition 1), so the recording
 *   ends and a later edge does not write;
 * - `sizeCap`, `noSession`, `sessionChanged`, `io`: the store's refusals (`io` too when [writer]
 *   refuses the task, as a shut-down executor does).
 *
 * Once it has decided (or the first batch showed it never can) it drops the fold and ignores
 * everything after, so a content that lives for hours pays nothing.
 */
@KeliverFrameFoldApi
public class FrameRecorder(
  private val rules: RecordingRules,
  private val store: FrameStore,
  private val cacheName: String,
  /** Read in [laidOut], when the recorder decides: route, configuration and variant are the ones in force then. */
  private val key: () -> FrameKey,
  private val widgets: HostedWidgets,
  /**
   * What hides entries of a retained container (2.3, condition 3). Required: a recorder with nothing
   * hidden would record hidden entries and condition 3 could never fail.
   */
  entryPolicy: HiddenEntryPolicy,
  /** Required: a navigation the guest makes before the edge must be seen ([RetainedNavigation]). */
  private val navigation: RetainedNavigation,
  /**
   * Whether the content is on screen to the user (not backgrounded, not covered). Required. It must
   * NOT mean "not under the cached frame": a launch that showed a frame has the real content under
   * it until the swap, and that would record `notVisible` on every such launch.
   */
  private val contentVisible: () -> Boolean,
  /** Where the encode and the store write run, off the UI thread. */
  private val writer: FrameWriteExecutor,
  /**
   * Per widget tag, the event tags that are reports and not input (the lazy layouts' viewport reports).
   * By default the rules' generated `reportEvents`.
   */
  private val reportEvents: Map<Int, Set<Int>> = rules.reportEvents,
  private val listener: FrameRecorderListener = FrameRecorderListener.None,
  /**
   * Whether the session this recorder started under is still the app's (the host captures its session counter when the recorder is made).
   * Asked at the `ready` edge, when the frame is captured, in the writer before the store is called, and by the store itself right
   * before the frame goes to disk. False: the content is another user's now, and nothing is recorded (`sessionChanged`).
   */
  private val sessionCurrent: () -> Boolean = { true },
) : FrameObserver {
  private val measured = MeasuredText()

  // The fold's path limit is the process's one (TreeWeightLimit), read at the first batch, on the UI thread: the content's adapter
  // and a cached frame's replay use the same, so a frame recorded here is never refused when it is replayed.
  private var folder: ChangeFolder? = ChangeFolder(rules.foldRules(), entryPolicy, measured, measured)
  private var receivedAny = false
  private var pending = false
  private var awaitingLayout = false
  private var input = false

  /** True from the moment the UI thread has decided to write until the write's outcome is known. */
  @Volatile private var deciding = false

  @Volatile private var outcome: FrameRecording? = null

  /** Set by the writer's task as it starts, so a refusal of the task itself is told from a failure in it. */
  @Volatile private var writeStarted = false

  /** What the recorder did, or null while it has not decided (or while the write is in flight). */
  public val recording: FrameRecording? get() = outcome

  /** True once the recorder has decided and stopped watching. */
  override val finished: Boolean get() = outcome != null || deciding

  /**
   * Set again whenever the UI layer re-attaches: a ready edge that came while nothing was listening
   * asked for a layout in vain, so the wish is raised again once a listener is there.
   */
  override var layoutWanted: (() -> Unit)? = null
    set(value) {
      field = value
      if (value != null && awaitingLayout && folder != null) value()
    }

  override var onFinished: (() -> Unit)? = null

  /** Whether the UI layer said its texts hook their layouts for this recorder ([listeningProvided]). */
  private var listening = false

  override fun listeningProvided() {
    listening = true
  }

  /** The UI layer's wait for a quiet layout never ended: nothing is stored, and [recording] says why. */
  override fun layoutStarved() {
    if (folder == null || !awaitingLayout) return
    awaitingLayout = false
    finish("layoutStarved")
  }

  /** Feeds the guest's raw batch, before the adapter applies it. */
  public fun batchReceived(changes: List<Change>) {
    val folder = folder ?: return
    folder.apply(changes)
    pending = true
  }

  /**
   * The adapter has applied the batch given to [batchReceived]: look for the `ready` edge. This only
   * detects; it reads no widget. [laidOut] decides.
   */
  public fun batchApplied() {
    val folder = folder ?: return
    if (!pending) return
    pending = false
    val first = !receivedAny
    receivedAny = true

    if (folder.isInconsistent) return finish("inconsistent")
    val marks = folder.marks()
    if (marks.isEmpty()) {
      if (first) return finish("noMark", silent = true)
      // The marker went away while an edge waited for its layout: that edge was the first one.
      if (awaitingLayout) return finish("readyWithdrawn")
      return
    }
    val ready = marks.any { it.ready }
    if (ready && !sessionCurrent()) return finish("sessionChanged")
    // Spec 2.3, condition 1: only the first ready edge may write. One that a later batch takes back
    // before its layout was that edge; a later edge is a refresh and must not write.
    if (awaitingLayout && !ready) return finish("readyWithdrawn")
    awaitingLayout = ready
    if (ready) layoutWanted?.invoke()
  }

  /**
   * The layout pass after a batch that [batchApplied] saw ready has finished: the widgets now hold
   * this batch's scroll positions and text lines. Reads them and decides. Does nothing when no ready
   * edge is waiting, or when a newer batch was received and not yet applied (call again after its
   * layout).
   */
  override fun laidOut() {
    val folder = folder ?: return
    if (!awaitingLayout || pending) return
    awaitingLayout = false
    val marks = folder.marks()
    if (marks.none { it.ready }) return
    decide(folder, marks)
  }

  /** [batchReceived], [apply], [batchApplied], for a sink that applies a batch before it returns. */
  public inline fun onBatch(changes: List<Change>, apply: () -> Unit) {
    batchReceived(changes)
    apply()
    batchApplied()
  }

  /** A touch, scroll, focus, key or text input has reached the content (2.3, condition 4). */
  override fun inputSeen() {
    noteInput()
  }

  /**
   * Condition 4 makes the first input a skip whatever comes, so no write is possible any more: the UI
   * layer stops listening now (kept layouts are released, texts drop their hook) and the skip itself
   * is still reported at the edge, with the reason it would have had.
   */
  private fun noteInput() {
    if (finished || input) return
    input = true
    onFinished?.invoke()
  }

  /**
   * [delegate] wrapped so that every event the content sends before the edge counts as input, except
   * the ones [reportEvents] lists (2.3, condition 4: accessibility actions send events and not touches).
   */
  public fun eventSink(delegate: UiEventSink): UiEventSink = UiEventSink { event ->
    if (!finished && !isReport(event)) noteInput()
    delegate.sendEvent(event)
  }

  private fun isReport(event: UiEvent): Boolean {
    if (reportEvents.isEmpty() && rules.reportModifierHandles.isEmpty()) return false
    val folder = folder ?: return false
    val protocol = event.toProtocol()
    val widgetTag = folder.widgetTagOf(protocol.id) ?: return false
    if (protocol.tag.value in reportEvents[widgetTag.value].orEmpty()) return true
    return when (protocol.tag.value) {
      MODIFIER_EVENT_TAG -> isModifierReport(folder, protocol.id, protocol.args.singleOrNull())
      // A report that crosses as one event (§57): the tag negated, the words and then the handle, which says whose it is.
      -MODIFIER_EVENT_TAG -> isModifierReport(folder, protocol.id, protocol.args.lastOrNull())
      else -> false
    }
  }

  /**
   * MS4-36 slice 2: an event on a widget's modifier channel (`modifierEvent`, tag 1000 in every schema) is the host
   * reporting a measurement when the node has a `@HostReport` modifier and [arg] is that modifier's handle (a report's last
   * argument, §57). The handle of any other modifier on the node (a click) is input.
   */
  private fun isModifierReport(folder: ChangeFolder, id: Id, arg: JsonElement?): Boolean {
    val value = (arg as? JsonPrimitive)?.content?.toLongOrNull() ?: return false
    val reporters = folder.modifierElementsOf(id).orEmpty().filter { it.tag.value in rules.reportModifierHandles }
    if (reporters.isEmpty()) return false
    return reporters.any { reporter ->
      val fields = reporter.value as? JsonObject ?: return@any false
      rules.reportModifierHandles.getValue(reporter.tag.value).any { name ->
        (fields[name] as? JsonPrimitive)?.content?.toLongOrNull() == value
      }
    }
  }

  /** Ends the recording with a skip. [silent]: only [recording] says it, the listener is not called. */
  private fun finish(reason: String, silent: Boolean = false) {
    folder = null
    measured.clear()
    outcome = FrameRecording.Skipped(reason)
    if (!silent) listener.writeSkipped(reason)
    onFinished?.invoke()
  }

  /** On the UI thread: reads the widgets, folds, and hands the write to [writer]. */
  private fun decide(folder: ChangeFolder, marks: List<MarkedNode>) {
    when (val decision = evaluate(folder, marks)) {
      is Decision.Skip -> finish(decision.reason)
      is Decision.Store -> {
        // The fold is done and holds no widget state any more: drop it, then write off this thread.
        this.folder = null
        measured.clear()
        deciding = true
        // The snapshot is built: the widgets' kept layouts are no longer needed.
        onFinished?.invoke()
        try {
          writer.execute { runWrite(decision) }
        } catch (e: Exception) {
          // A shut-down executor refuses the task. Finish here, or `finished` would stay true with no
          // outcome for ever. A failure inside a task that did start is not ours to hide.
          if (writeStarted) throw e
          outcome = FrameRecording.Skipped("io")
          deciding = false
          listener.writeSkipped("io")
        }
      }
    }
  }

  /** On the [writer]: encodes and stores, then reports. */
  private fun runWrite(decision: Decision.Store) {
    writeStarted = true
    if (!sessionCurrent()) {
      outcome = FrameRecording.Skipped("sessionChanged")
      listener.writeSkipped("sessionChanged")
      return
    }
    when (val write = store.write(cacheName, decision.key, decision.snapshot, decision.content, decision.maxAgeMillis, sessionCurrent)) {
      is FrameWrite.Stored -> {
        outcome = FrameRecording.Written(write.bytes)
        listener.written(write.bytes)
      }

      is FrameWrite.Rejected -> {
        val reason = when (write.reason) {
          FrameReject.Closed -> "noSession"
          FrameReject.TooLarge -> "sizeCap"
          FrameReject.SessionChanged -> "sessionChanged"
          FrameReject.Io -> "io"
        }
        outcome = FrameRecording.Skipped(reason)
        listener.writeSkipped(reason)
      }
    }
  }

  private sealed interface Decision {
    class Store(
      val key: FrameKey,
      val snapshot: SnapshotChangeList,
      val content: FrameFoldContent,
      val maxAgeMillis: Long,
    ) : Decision

    class Skip(val reason: String) : Decision
  }

  private fun evaluate(folder: ChangeFolder, marks: List<MarkedNode>): Decision {
    if (marks.size > 1) return Decision.Skip("multipleMarks")
    val mark = marks.single()
    if (!sessionCurrent()) return Decision.Skip("sessionChanged")
    if (!contentVisible() || !mark.shown) return Decision.Skip("notVisible")
    if (!mark.rootChild) return Decision.Skip("notRootChild")

    // The widgets first: which rows of a lazy list the host laid out decides what the fold shows.
    val hosted = widgets.widgetsUnder(mark.id)
    measured.widgets = hosted
    val subtree = folder.shownSubtree(mark.id)
    for (node in subtree) {
      for (tag in node.childrenTags) {
        if (navigation.isNavigatedInside(node, tag)) return Decision.Skip("navigatedInside")
      }
    }

    if (input) return Decision.Skip("input")

    for (node in subtree) {
      if (!hasRecordedPosition(node)) continue
      val origin = hosted[node.id.value] as? FrameOrigin
        ?: return Decision.Skip("noFrameOrigin:${node.widgetTag.value}")
      if (!origin.atOrigin) return Decision.Skip("notAtOrigin")
    }

    val result = folder.fold()
    if (result is FoldResult.Blocked) return Decision.Skip(result.reason)
    result as FoldResult.Folded

    if (subtree.any { blocksFrame(it) }) return Decision.Skip("refreshing")
    measured.checkNoExtraStrings()
    measured.unmeasuredTag?.let { return Decision.Skip("notMeasured:$it") }

    return Decision.Store(key(), result.snapshot, result.content, result.maxAgeMillis)
  }

  private fun hasRecordedPosition(node: FoldNode): Boolean =
    node.widgetTag.value in rules.atOriginWidgets ||
      node.modifierElements.any { it.tag.value in rules.atOriginModifiers }

  /**
   * A `@BlocksFrameWhenTrue` property of the node (or of one of its modifiers) is true, or a `@BlocksFrameWhenPresent`
   * one (a nullable host-state handle) is present. One list holds both: a Boolean is a JSON primitive and a handle a
   * JSON object, so the value tells which rule it was.
   */
  private fun blocksFrame(node: FoldNode): Boolean {
    for (propertyTag in rules.blockingWidgetProperties[node.widgetTag.value].orEmpty()) {
      if (blocks(node.property(propertyTag))) return true
    }
    for (element in node.modifierElements) {
      val names = rules.blockingModifierProperties[element.tag.value] ?: continue
      val value = element.value as? JsonObject ?: continue
      if (names.any { blocks(value[it]) }) return true
    }
    return false
  }

  private fun blocks(value: JsonElement?): Boolean = value == JsonPrimitive(true) || value is JsonObject

  /** The fold's window onto the widgets' `TextLines`, and which widget could not say. */
  private inner class MeasuredText :
    TextLineShapes,
    LaidOutRows {
    var widgets: Map<Int, Widget<*>> = emptyMap()

    /** The suffix of `notMeasured:`: the first widget that could not say (`<tag>`, or `height:<tag>`). */
    var unmeasuredTag: String? = null

    /** The rows of a lazy list the host laid out, as that widget says; null keeps every row. */
    override fun laidOut(nodeId: Id, childrenTag: Int): IntRange? =
      (widgets[nodeId.value] as? LaidOutItems)?.laidOutItems(childrenTag)

    /** How many strings the fold asked about, per (node, property): the value's own count. */
    private val asked = mutableMapOf<Pair<Int, Int>, Int>()

    fun clear() {
      widgets = emptyMap()
      asked.clear()
    }

    /** A widget that reports more strings than its value holds was measured in another order: block. */
    fun checkNoExtraStrings() {
      if (unmeasuredTag != null) return
      for ((key, count) in asked) {
        val reported = (widgets[key.first] as? TextLines)?.lines(key.second)?.size ?: continue
        if (reported > count) {
          unmeasuredTag = (folder?.widgetTagOf(Id(key.first))?.value ?: -1).toString()
          return
        }
      }
    }

    override fun lineLengths(nodeId: Id, propertyTag: Int, stringIndex: Int, text: String): List<Int>? {
      val key = nodeId.value to propertyTag
      asked[key] = maxOf(asked[key] ?: 0, stringIndex + 1)
      if (!listening) {
        // No listening was provided: no text hooked its layout, and a text without hooks answers as one never
        // composed (its own line lengths). Fail closed: say nothing about any text.
        if (unmeasuredTag == null) unmeasuredTag = "noListening"
        return null
      }
      val widget = widgets[nodeId.value] as? TextLines
      val perString = widget?.lines(propertyTag)
      val lines = perString?.getOrNull(stringIndex)
      if (lines == null) {
        // Not TextLines, no lines for the property, or fewer strings than the value holds: fail closed.
        if (unmeasuredTag == null) {
          val tag = (folder?.widgetTagOf(nodeId)?.value ?: -1).toString()
          // A text that was laid out but whose placeholder would not match its height says so apart.
          val why = if (perString == null) widget?.unmeasuredReason(propertyTag) else null
          unmeasuredTag = if (why != null) "$why:$tag" else tag
        }
        return null
      }
      return lines.map { it.placeholderChars }
    }
  }
}
