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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class, dev.keliver.calls.runtime.InternalCallApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.compose.ExperimentalKeliverBackApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.RecomposeScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.currentRecomposeScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.Modifier
import dev.keliver.calls.runtime.reportTextsReadInPart
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.compose.ExtraFocusManagerImpl
import dev.keliver.compose.core.compose.ExtraInteractionImpl
import dev.keliver.compose.core.compose.ExtraPlatformCommandsImpl
import dev.keliver.compose.foundation.interaction.InteractionSlot
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.interaction.readMask
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.perframe.PerFrameTurn
import dev.keliver.compose.perframe.rememberPerFrameTurn
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.compose.wire.RecordingPlace
import dev.keliver.compose.wire.eventIsAReport
import dev.keliver.compose.wire.placeIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.JsonNull

/**
 * A lambda modifier (`Modifier.clickable { … }`) before it reaches the protocol: the lambda stays
 * in the guest, and [factory] builds the wire element from the handle the widget assigns
 * (docs/COMPOSE_GENERATOR_DESIGN.md §8). Never sent: [splitModifierEvents] replaces it.
 *
 * Equal when the lambda is the same instance (as Compose's own `ClickableElement` compares its
 * `onClick`) AND the wire element is equal: a generated stub takes the modifier as a parameter, so a
 * modifier equal to the old one skips the stub, and then neither a new lambda (a tap would act on stale
 * captures) nor a changed value the factory captures (`clickable(enabled)`, `selectable(selected)`)
 * would reach the widget. A new lambda recomposes the stub, which replaces the lambda in its table;
 * the wire modifier (the [factory]'s element, the handle by position) is unchanged, so nothing is
 * resent. A changed value changes the wire element, and that is sent.
 *
 * The wire element is compared as `factory(0)`: two small allocations, made only when the lambdas
 * are already the same instance (the skip case), and the generated wire elements have value
 * equality. (An explicit key from the emitter would avoid the allocations but could be forgotten at
 * a hand-written site; this cannot.) The hash is the lambda's, which equal elements share.
 *
 * [identity]: what stands for the user's callback when [lambda] is an adapter built on each call
 * (`toggleable`'s `{ onValueChange(!value) }`), so the adapter does not make every call unequal.
 * Cost: with strong skipping the compiler memoizes a lambda by its captures (stable captures are
 * compared with `==`, unstable ones by instance identity), so a new instance appears only when a
 * capture changes. A modifier built outside composition
 * (a plain helper function) is a new lambda on each call, which recomposes the stub (no wire change).
 */
public class ModifierEventElement(
  public val lambda: () -> Unit,
  public val identity: Any? = null,
  public val factory: (handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean =
    other is ModifierEventElement && other.key === key && other.factory(0) == factory(0)

  override fun hashCode(): Int = key.hashCode()

  private val key: Any get() = identity ?: lambda
}

/**
 * A lambda modifier with two lambdas (the press signal's press and cancel): as
 * [ModifierEventElement], with [factory] given both handles; equal when both lambdas are the same
 * instances and the wire element (`factory(0, 1)`) is equal.
 */
public class ModifierEventPairElement(
  public val first: () -> Unit,
  public val second: () -> Unit,
  public val factory: (first: Int, second: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean =
    other is ModifierEventPairElement && other.first === first && other.second === second && other.factory(0, 1) == factory(0, 1)

  override fun hashCode(): Int = 31 * first.hashCode() + second.hashCode()
}

/**
 * A lambda modifier with several lambdas, some of them optional (`combinedClickable`'s long click, double click and click; design §46):
 * [lambdas] has one entry per EVENT, null where the event is absent, and [factory] is given one handle per entry, at the same index (an
 * absent event's handle is not sent: the wire element's flag says it is absent). So a handler's slot belongs to its event, not to its
 * place among the present ones: when `onLongClick` becomes null while a long press is in flight, the event finds its own slot vacated
 * and is dropped, instead of running `onClick` (U64 (6)). Equal when the same lambda instances (or nulls) are at the same indices and
 * the wire element (`factory` with zero handles) is equal, as for [ModifierEventPairElement].
 */
public class ModifierEventListElement(
  public val lambdas: List<(() -> Unit)?>,
  public val factory: (handles: IntArray) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean =
    other is ModifierEventListElement &&
      other.lambdas.size == lambdas.size &&
      other.lambdas.indices.all { other.lambdas[it] === lambdas[it] } &&
      other.factory(IntArray(lambdas.size)) == factory(IntArray(lambdas.size))

  override fun hashCode(): Int = lambdas.fold(1) { h, l -> 31 * h + l.hashCode() }
}

/**
 * A guest `interactionSource` on a click, gesture or focus modifier or a widget (design §46b): the host gives the element its own
 * source and reports what the guest reads of it (`ExtraInteraction`). [widget] true: the widget's own `interactionSource`
 * (`Button`); false: the modifier that FOLLOWS this element in the chain. The wire says which by the place alone: a widget's own
 * is sent as the LAST element of its chain, after what the split appends. Never sent itself: [splitModifierEvents] replaces it.
 * Equal when it is the same source in the same place.
 */
public class ModifierInteractionElement(
  public val source: MutableInteractionSource,
  public val widget: Boolean,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierInteractionElement && other.source === source && other.widget == widget
  override fun hashCode(): Int = source.hashCode()
}

/** The element a click, gesture or focus modifier's stub adds before itself for its `interactionSource`. */
public fun interactionReport(source: MutableInteractionSource?): Modifier =
  if (source == null) Modifier else ModifierInteractionElement(source, widget = false)

/** The element a widget stub adds at the end of its chain for its `interactionSource`. */
public fun widgetInteraction(source: MutableInteractionSource?): Modifier =
  if (source == null) Modifier else ModifierInteractionElement(source, widget = true)

/** `ExtraInteraction.target`: the element or the widget itself (1 and 2 are kept for a `RangeSlider`'s two thumbs, §46b). */
private const val INTERACTION_SELF = 0

/** One recording of a guest block: the wire's JSON text, and whether the block read `size` while it ran. */
public class BlockRecording(public val json: String, public val readSize: Boolean)

/**
 * [record], for a draw block run before the host has reported a size, or null when it has to wait for that report. Compose
 * draws only after layout, so a draw block may rely on a real size (`x.coerceIn(left, size.width - labelWidth)` throws at
 * the size zero): one that read `size` and then failed at zero has no recording yet. A failure that is not about the size
 * (the block had not read it), or at a real size, is thrown as before. Not for `graphicsLayer {}`: Compose itself runs that block
 * before layout (for the semantics), at the size zero, and a block that throws there ends the screen in Compose too.
 */
internal inline fun <T : Any> recordUnlessItNeedsASize(widthPx: Float, heightPx: Float, sizeRead: () -> Boolean, record: () -> T): T? =
  try {
    record()
  } catch (e: Throwable) { // On Kotlin/JS the engine's own errors (`FloatArray(-1)`: a RangeError) are no `Exception`.
    if ((widthPx > 0f && heightPx > 0f) || !sizeRead()) throw e
    null
  }

/** What a block that waits for the host's size report has recorded: nothing, and that report is what it waits for. */
internal val WaitsForSize: BlockRecording = BlockRecording("", readSize = true)

/**
 * A guest block recorded for the host (MS4-22, G3): `Modifier.drawBehind {}` and its kin. [json] is the
 * block recorded at the size the host last reported, as the wire's JSON text, or "" while there is none
 * (for a block that waits for the real size: [recordAtZero] false). Reading [json] is what subscribes
 * to the state the block reads, so the reader is the widget stub that sends the modifier: a state change
 * recomposes that stub alone, not the screen that wrote the modifier. [derivedStateOf] keeps a
 * recording identical to the last from being sent again.
 */
public class RecordedBlock(
  private var record: (widthPx: Float, heightPx: Float) -> BlockRecording,
  private val recordAtZero: Boolean,
) {
  private var version by mutableIntStateOf(0)
  private var width by mutableIntStateOf(0)
  private var height by mutableIntStateOf(0)
  private var usedIn: Place? = null
  private var recorded = derivedStateOf { recordNow() }

  private fun recordNow(): String {
    version // a new block from the caller's recomposition
    return if (!recordAtZero && (width <= 0 || height <= 0)) {
      // No size yet (M6): record at zero. A block that never read `size` does not depend on it, so that
      // recording is sent at once; one that did waits for the host's report, so it never draws at a wrong size.
      val first = record(0f, 0f)
      if (first.readSize) "" else first.json
    } else if (recordAtZero) {
      // A block recorded at once (`graphicsLayer`, whose probe runs the block more than once: review of #471, item 4): the size is
      // read WITHOUT subscribing, and subscribed to only when the block read `size`. One that did not is recorded once, not
      // again at the host's report, and still follows every other state it reads (those reads are this evaluation's).
      val (w, h) = Snapshot.withoutReadObservation { width to height }
      val rec = record(w.toFloat(), h.toFloat())
      if (rec.readSize) {
        width
        height
      }
      rec.json
    } else {
      record(width.toFloat(), height.toFloat()).json
    }
  }

  /** The recording, read by the stub that sends it. */
  public val json: String get() = recorded.value

  /**
   * [json], for a widget in [place]: a colour of the block that was read further out says so (design §51, "Places"). A modifier used by
   * widgets in two places is recorded for each.
   */
  public fun jsonIn(place: Place): String {
    if (usedIn !== place) {
      usedIn = place
      recorded = derivedStateOf { RecordingPlace.recordIn(place) { recordNow() } }
    }
    return recorded.value
  }

  /** The caller recomposed with [record] (not read in composition: only the stub's read subscribes). */
  public fun update(record: (widthPx: Float, heightPx: Float) -> BlockRecording) {
    if (this.record !== record) {
      this.record = record
      version++
    }
  }

  /** The host's report: the laid-out size in pixels. */
  public fun onSize(widthPx: Int, heightPx: Int) {
    width = widthPx
    height = heightPx
  }
}

/** The block, made once per call site and kept up to date by the caller's recomposition. */
@androidx.compose.runtime.Composable
public fun rememberRecordedBlock(recordAtZero: Boolean, record: (widthPx: Float, heightPx: Float) -> BlockRecording): RecordedBlock {
  val features = LocalHostFeatures.current
  // A host of Keliver 0.5.0 that declares the audit (a debug build that chose to; no scaffolded host does): what it draws otherwise in a
  // text is said. The recording is the same with and without.
  val told = if (KeliverHostFeatures.ANIMATION_AUDIT_1 in features && KeliverHostFeatures.DRAWN_TEXT_1 !in features) {
    remember(record) { { w: Float, h: Float -> reportTextsReadInPart { record(w, h) } } }
  } else {
    record
  }
  val block = remember { RecordedBlock(told, recordAtZero) }
  block.update(told)
  return block
}

/**
 * A recorded draw modifier before it reaches the protocol: [block] supplies the JSON and takes the
 * host's size reports; [factory] builds the wire element from the JSON and the handle the widget
 * assigns for the size event. Never sent: [splitModifierEvents] replaces it. Equal when it is the same
 * block: a changed recording is the stub's own read, not a new chain.
 */
public class ModifierRecordedElement(
  public val block: RecordedBlock,
  public val factory: (json: String, handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierRecordedElement && other.block === block
  override fun hashCode(): Int = block.hashCode()
}

/**
 * A modifier element only a host that declares [feature] renders (MS4-44: the focus modifiers). On any
 * other host [rememberModifierEvents] leaves it out of the chain and says so once, naming [what].
 * A null [feature]: every host renders it (MS4-46's size callbacks), and it is never left out.
 */
public interface ModifierNeedsFeature {
  public val feature: String?
  public val what: String
}

/** A report of [what] whose [kind] (its first word) only a newer host knows: said once, and left out (§57). */
internal fun reportUnknownKind(what: String, kind: Int) {
  AnimationMismatches.report("$what: a report of kind $kind, from a newer host, that this app does not know; it is left out")
}

/**
 * A lambda modifier whose host event carries values (MS4-44: `onFocusChanged`'s `FocusState`; MS4-46, K11:
 * `onSizeChanged`'s size, `onGloballyPositioned`'s coordinates, `onVisibilityChanged`'s visibility): the host
 * sends them as payload words (`-1 - word`, never a handle; the same channel as the size report of a
 * [ModifierRecordedElement]) and then the handle, and [lambda] is given the words, in order. The host sends
 * a value's words and its handle in one burst, so no guest frame comes between them. Equal to another of
 * the same [what] (the modifier's name) with the same callback ([identity], else [lambda]) instance and an
 * equal wire element (`factory(0)`), as [ModifierEventElement]: a changed callback recomposes the stub so
 * the split's table calls the new one, and the wire chain is not resent; a changed value the factory
 * captures (`onVisibilityChanged`'s thresholds) is sent. Two different modifiers are never equal. [feature] null (the size callbacks): every host.
 */
public class ModifierWordsEventElement(
  override val feature: String?,
  override val what: String,
  public val lambda: (IntArray) -> Unit,
  /** The user's callback, when [lambda] is an adapter built on each call: compared in its place. */
  public val identity: Any? = null,
  /**
   * MS4-47: when set, called instead of [lambda] with a scope of the composition of the widget that carries the modifier
   * (the scope of [rememberModifierEvents], with the guest's frame clock, cancelled when the modifier leaves the chain):
   * for a callback that launches the user's suspend lambdas (`draggable`'s). Not part of equality (the callback's own
   * identity is, as for [lambda]). Called outside composition ([splitModifierEvents]), the scope is a global one.
   */
  public val scopedLambda: ((IntArray, CoroutineScope) -> Unit)? = null,
  public val factory: (handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement,
  ModifierNeedsFeature {
  override fun equals(other: Any?): Boolean =
    other is ModifierWordsEventElement && other.what == what && other.key === key && other.factory(0) == factory(0)

  override fun hashCode(): Int = 31 * what.hashCode() + key.hashCode()

  private val key: Any get() = identity ?: scopedLambda ?: lambda
}

/**
 * A modifier that carries a remote object (MS4-44: `Modifier.focusRequester(requester)`): the widget that
 * sends the chain binds [remote] ([rememberModifierEvents]), sends its wire through [factory] with the
 * handle of its acknowledgements, and re-sends it whenever the wire changes (a new command). The host
 * acknowledges a command by sending a payload word, then the handle: the word is the command's sequence
 * number times 4, plus 0 when it ran, 1 when it failed and 2 when it was cancelled (3 is not used: a guest that gets it says
 * so and takes the command as cancelled). Equal when it is the same object: a new command is the stub's own read, not a new chain.
 */
public class ModifierRemoteElement(
  /** The host feature the element needs; null (MS4-47 slice 3: `anchoredDraggable`): every host, as [ModifierWordsEventElement]. */
  override val feature: String?,
  override val what: String,
  public val remote: RemoteObject,
  /** Told (the message) when the host could not run a command: said once by the owner of [remote], not thrown. */
  public val onFailed: (String) -> Unit = {},
  /**
   * MS4-47 slice 3: when set, the host's events carry a KIND as word 0: 0 the acknowledgements of commands (the words after it,
   * as always), anything else a report of the object's fields, which is given to this callback whole (kind first). Without it
   * every word is an acknowledgement (the focus objects').
   */
  public val onReport: ((IntArray) -> Unit)? = null,
  /** The element's own settings (`anchoredDraggable`'s orientation, enabled): equal settings, equal element, so a changed one is sent. */
  public val settings: Any? = null,
  // Last, so a trailing lambda is always the factory (review of #369).
  public val factory: (wire: RemoteObjectWire, handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement,
  ModifierNeedsFeature {
  override fun equals(other: Any?): Boolean =
    other is ModifierRemoteElement && other.remote === remote && other.what == what && other.settings == settings

  override fun hashCode(): Int = remote.hashCode()
}

/** A plain wire element that needs a host feature ([ModifierNeedsFeature]): `focusProperties`, `focusRestorer`. */
public class ModifierFeatureElement(
  override val feature: String,
  override val what: String,
  public val element: Modifier.Element,
) : Modifier.UnscopedElement,
  ModifierNeedsFeature {
  override fun equals(other: Any?): Boolean = other is ModifierFeatureElement && other.element == element
  override fun hashCode(): Int = element.hashCode()
}

/**
 * What `Modifier.nestedScroll` leaves in the chain for a connection the guest implemented (MS4-47, K13): never sent.
 * [rememberModifierEvents], which runs in the stub's composition, fails it there: a debug host (one that declares
 * `keliver.animationAudit@1`) throws, any other reports [message] once; the split drops the element either way.
 */
public class ModifierGuestConnectionElement(public val message: String) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierGuestConnectionElement && other.message == message
  override fun hashCode(): Int = message.hashCode()
}

/**
 * The scope a [ModifierWordsEventElement.scopedLambda] gets when the split was not made by [rememberModifierEvents]
 * (no frame clock, never cancelled). A split in a composition always passes its own scope when the chain has such an
 * element, so this is used only by [splitModifierEvents], called outside composition.
 */
private val outsideCompositionScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

/** A widget's chain without lambdas, and the event sink that calls them by handle. */
public class SplitModifier(public val modifier: Modifier, public val events: ((Int) -> Unit)?)

/**
 * U64 (6), design §41.3: the generation of each event slot of one widget's chain, kept across the widget's recompositions.
 * A handle is `generation shl 16 or index` (a non-negative Int; the host only echoes it, so a host that has never heard of
 * generations works). A slot's generation changes when the element at its index changes kind or leaves, so an event the host
 * sent for the OLD element (in flight while the guest recomposed) no longer matches the table and is dropped by the sink,
 * where position-only handles would have delivered it to whichever element has that index now. A slot never used has
 * generation 0, so a chain that never changes has the handles 0, 1, 2… as before.
 */
internal class ChainGenerations {
  // Allocated on the first claim: a widget whose chain never had an event element costs only this object.
  private var kinds: ArrayList<Any?>? = null
  private var gens: ArrayList<Int>? = null
  private var counter = 0

  /** The widget itself: `ChannelHolder.rerunWidgets` finds this object in the slot table and runs the widget once more. */
  var widget: RecomposeScope? = null

  /** The window the widget is in, as `ChannelHolder.watches` found it when the widget last ran; null on the screen. */
  var window: WindowBack? = null

  private fun nextGeneration(): Int {
    counter = (counter + 1) and MAX_GENERATION
    return counter
  }

  /** The handle the slot [index] has now, for [kind] unknown (a provisional handle). */
  fun handleAt(index: Int): Int {
    require(index <= INDEX_MASK) { "a widget's modifier chain has more than $INDEX_MASK event slots" }
    return ((gens?.getOrNull(index) ?: 0) shl GENERATION_SHIFT) or index
  }

  /** The slot [index] now holds an element of [kind]: its handle (a new generation when another kind or a removed element was there). */
  fun claim(index: Int, kind: Any): Int {
    val kinds = kinds ?: ArrayList<Any?>().also { kinds = it }
    val gens = gens ?: ArrayList<Int>().also { gens = it }
    while (kinds.size <= index) {
      kinds += null
      gens += 0
    }
    val held = kinds[index]
    if (held != null && held != kind) gens[index] = nextGeneration()
    kinds[index] = kind
    return handleAt(index)
  }

  /** The chain has [used] slots now: the ones after them are vacated, with a new generation each. */
  fun finish(used: Int) {
    val kinds = kinds ?: return
    val gens = gens ?: return
    for (i in used until kinds.size) {
      if (kinds[i] != null) {
        kinds[i] = null
        gens[i] = nextGeneration()
      }
    }
  }

  companion object {
    const val GENERATION_SHIFT = 16
    const val INDEX_MASK = 0xFFFF
    const val MAX_GENERATION = 0x7FFF
  }
}

/** Events the sinks dropped because their handle's generation was not the table's (U64 (6)): a count for tests and debugging, never an error. */
internal object StaleModifierEvents {
  var dropped: Int = 0
}

/**
 * The host's size report arrives as three events in a row (the sink takes one Int each): two payload
 * words, `-1 - width` and `-1 - height` (a negative value is never a handle), then the size element's
 * handle, which takes the two words. A [ModifierWordsEventElement]'s value arrives the same way, with as
 * many words as its type needs.
 *
 * Outside composition (a hand-written stub that has not moved to [rememberModifierEvents]) a remote
 * element's object is sent unbound, an element that needs a host feature is sent as if the host had it, a
 * per-frame lambda is probed at once ([ModifierPerFrameElement]), and a value read in another place ([ModifierPlacedElement]) as if it had been read by this widget.
 */
public fun splitModifierEvents(modifier: Modifier): SplitModifier {
  val held = chainContents(modifier)
  var chain = modifier
  if (held and (HOLDS_PLACED or HOLDS_PER_FRAME) != 0) {
    chain = Modifier
    modifier.forEach {
      chain = chain then when (it) {
        is ModifierPlacedElement -> it.element
        is ModifierPerFrameElement -> it.make(null, null)
        else -> it
      }
    }
  }
  return split(chain, hasEvents = held and NOT_EVENTS.inv() != 0, features = null, append = emptyList())
}

/**
 * The generated stubs' split (MS4-44), in the stub's composition: as [splitModifierEvents], and also
 * - binds each remote object a modifier carries ([ModifierRemoteElement]: a `FocusRequester`), so its
 *   commands can be sent while this widget is composed, and reads its wire here, so a new command
 *   recomposes this stub alone;
 * - leaves out the elements a host feature they need is missing for ([ModifierNeedsFeature]), and says so once;
 * - when this widget is the one that watches its composition's channels (`ChannelHolder.watches`), puts the wires of the
 *   composition's `FocusManager` and platform commands at the end of its chain.
 */
@Composable
public fun rememberModifierEvents(modifier: Modifier = Modifier): SplitModifier {
  // EVERY widget with a modifier runs this, and most chains hold nothing for it: such a widget pays for this function's group,
  // the generations, one walk and one lookup, and leaves before anything that takes a group or reads state
  // (ModifierEventsCostTest holds the counts).
  //
  // U64 (6): the generations of this widget's event slots, kept while the widget is composed (only a chain with events has one).
  // Taken by every stub, a chain with no events included: the removal of the last event element must reach it (one small
  // object per widget that takes a modifier; its tables are allocated on the first claim).
  val generations = remember { ChainGenerations() }
  // How this widget runs again when the one that watches the channels is gone (ChannelHolder.rerunWidgets): no group, no read.
  generations.widget = currentRecomposeScope
  val held = chainContents(modifier)
  val composer = currentComposer
  val watched = ChannelHolder.watches(composer, generations)
  // Design §51: where this widget is, for a value read in another place (almost no chain has one). No group either.
  val place = if (held and NEEDS_PLACE != 0) placeIn(composer) else null
  val chain = if (place != null && held and HOLDS_PLACED != 0) resolvePlaced(modifier, place) else modifier
  if (watched == 0 && held and NEEDS_COMPOSITION == 0 && !dev.keliver.compose.perframe.perFrameRefusalsPending()) {
    return split(chain, held and NOT_EVENTS.inv() != 0, features = null, append = emptyList(), generations = generations, place = place)
  }
  return rememberComposedModifierEvents(held, watched, generations, place, chain)
}

/**
 * A modifier with a value that means something else in another place (design §51, "Places": `background(LocalContentColor.current)`)
 * before it reaches the protocol. A modifier is made outside a composition and may be passed down into another widget's slot, so
 * [resolve] is called where the widget that carries it is emitted ([rememberModifierEvents]). Never sent. [element] is the same modifier
 * with the value as it was read: two are equal when those are.
 */
public class ModifierPlacedElement(
  public val element: Modifier.Element,
  public val resolve: (Place) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierPlacedElement && other.element == element
  override fun hashCode(): Int = element.hashCode()
}

/**
 * A modifier with a per-frame lambda (`Modifier.offset { … }`) before it reaches the protocol. [make] probes the lambda and builds
 * the wire element. A modifier is made outside a composition, so that waits for the widget that carries it: [rememberModifierEvents]
 * knows the host's build there, and the place that may send the value at rest first ([PerFrameTurn], design §37.6). Never sent.
 * Equal for the same [lambda] instance in the same modifier ([what]): what the lambda reads is the widget's own read.
 */
public class ModifierPerFrameElement(
  public val what: String,
  public val lambda: Any,
  public val make: (debug: Boolean?, turn: PerFrameTurn?) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierPerFrameElement && other.lambda === lambda && other.what == what
  override fun hashCode(): Int = lambda.hashCode()
}

/** Replaces each [ModifierPerFrameElement] of [modifier] by its wire element, in the composition of the widget that carries it. */
@Composable
private fun resolvePerFrame(modifier: Modifier = Modifier): Modifier {
  val debug = KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current
  // The turns first: a chain's `forEach` cannot call a composable.
  val elements = ArrayList<ModifierPerFrameElement>()
  modifier.forEach { if (it is ModifierPerFrameElement) elements += it }
  val turns = elements.mapIndexed { i, e -> key(i, e.what) { rememberPerFrameTurn(debug) } }
  var out: Modifier = Modifier
  var index = 0
  modifier.forEach { out = out then (if (it is ModifierPerFrameElement) it.make(debug, turns[index++]) else it) }
  return out
}

// What a chain holds, one bit each: see chainContents.

/** Lambdas or payload words that the split alone serves, with no composition. */
private const val HOLDS_EVENTS = 1

/** An element only a host with a feature renders ([ModifierNeedsFeature]). */
private const val HOLDS_FEATURE = 1 shl 1

/** A [ModifierRemoteElement]: its object is bound in the widget's composition. */
private const val HOLDS_REMOTE = 1 shl 2

/** A [ModifierWordsEventElement.scopedLambda]: it is given a scope of the widget's composition. */
private const val HOLDS_SCOPED = 1 shl 3

/** A [ModifierInteractionElement], whether or not anything reads its source now: a reader may come. */
private const val HOLDS_INTERACTION = 1 shl 4

/** A [ModifierGuestConnectionElement]: refused in the widget's composition. */
private const val HOLDS_GUEST_CONNECTION = 1 shl 5

/** A [ModifierSharedElement]: its distances are measured from the widget's place in the composition. */
private const val HOLDS_SHARED = 1 shl 6

/** A [ModifierPlacedElement]: made for the widget's place. What it makes has its own bits besides. */
private const val HOLDS_PLACED = 1 shl 7

/** A [ModifierRecordedElement]: a colour of its block that was read further out says so, from the widget's place. */
private const val HOLDS_RECORDED = 1 shl 8

/** A [ModifierPerFrameElement]: probed in the widget's composition. */
private const val HOLDS_PER_FRAME = 1 shl 9

/** What a widget cannot serve on the short path of [rememberModifierEvents]. */
private const val NEEDS_COMPOSITION =
  HOLDS_FEATURE or HOLDS_REMOTE or HOLDS_SCOPED or HOLDS_INTERACTION or HOLDS_GUEST_CONNECTION or HOLDS_SHARED or HOLDS_PER_FRAME

private const val NEEDS_PLACE = HOLDS_PLACED or HOLDS_RECORDED

/** What is gone once the chain is resolved, so that the split has nothing to do for it. */
private const val NOT_EVENTS = HOLDS_SHARED or HOLDS_PLACED or HOLDS_PER_FRAME

/**
 * What [modifier] holds for the split, in ONE walk: the `HOLDS_` bits, 0 for a chain of wire elements only. Decided by each
 * element's TYPE (and what it was built with), never by state: this is not a snapshot read, so nothing would run the widget
 * again when the answer changed. A new kind of guest-side element gets its case in [contentsOf].
 */
private fun chainContents(modifier: Modifier): Int {
  var held = 0
  modifier.forEach { held = held or contentsOf(it) }
  return held
}

private fun contentsOf(e: Modifier.Element): Int = when (e) {
  is ModifierEventElement, is ModifierEventPairElement, is ModifierEventListElement -> HOLDS_EVENTS

  is ModifierRecordedElement -> HOLDS_EVENTS or HOLDS_RECORDED

  is ModifierWordsEventElement -> HOLDS_EVENTS or featureBit(e) or (if (e.scopedLambda != null) HOLDS_SCOPED else 0)

  is ModifierRemoteElement -> HOLDS_REMOTE or featureBit(e)

  is ModifierInteractionElement -> HOLDS_INTERACTION

  is ModifierGuestConnectionElement -> HOLDS_GUEST_CONNECTION

  is ModifierSharedElement -> HOLDS_SHARED

  is ModifierPerFrameElement -> HOLDS_PER_FRAME

  // The value's place changes nothing else of the element, so [ModifierPlacedElement.element] says what the resolved one holds.
  is ModifierPlacedElement -> HOLDS_PLACED or contentsOf(e.element)

  is ModifierNeedsFeature -> HOLDS_EVENTS or featureBit(e)

  else -> 0
}

private fun featureBit(e: ModifierNeedsFeature): Int = if (e.feature != null) HOLDS_FEATURE else 0

/**
 * A shared-element modifier before it reaches the protocol (MS4-48, design §42.2): it names the guest scopes it needs as OBJECTS
 * ([layout], the `SharedTransitionScope`; [visibility], the `AnimatedVisibilityScope` or null), and [factory] builds the wire
 * element from their DISTANCES up the chains of enclosing scopes, which [rememberModifierEvents] computes where the widget that
 * carries the modifier is emitted (the modifier may have been built higher up and passed down through another scope). Never sent.
 * Equal when it names the same scopes and builds an equal element, so a modifier equal to the old one skips the stub.
 */
public class ModifierSharedElement(
  public val layout: Any,
  public val visibility: Any?,
  public val factory: (layoutDistance: Int, visibilityDistance: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean =
    other is ModifierSharedElement && other.layout === layout && other.visibility === visibility && other.factory(0, 0) == factory(0, 0)

  override fun hashCode(): Int = 31 * layout.hashCode() + factory(0, 0).hashCode()
}

private const val SHARED_NOT_AN_ANCESTOR =
  "Keliver: a shared-element modifier names a scope that does not enclose the widget it is applied to (a " +
    "SharedTransitionLayout or an AnimatedVisibility / AnimatedContent scope captured elsewhere and passed down to a " +
    "sibling). It was left out, so the element is not shared. Apply the modifier inside the scopes it names. " +
    "(docs/COMPOSE_GENERATOR_DESIGN.md §42.2)"

/**
 * A generated modifier with a colour, a shape or the like: [make]'s element, given the place of the widget that carries it only when one of
 * the values [isPlaced]. Inlined: an ordinary modifier makes its element and nothing else.
 */
@KeliverGeneratedApi
public inline fun placedElement(isPlaced: Boolean, crossinline make: (Place?) -> Modifier.Element): Modifier.Element {
  val element = make(null)
  return if (isPlaced) ModifierPlacedElement(element) { place -> make(place) } else element
}

/** Replaces each [ModifierPlacedElement] of [modifier] by its element for a widget in [place]. */
private fun resolvePlaced(modifier: Modifier, place: Place): Modifier {
  var out: Modifier = Modifier
  modifier.forEach { out = out then (if (it is ModifierPlacedElement) it.resolve(place) else it) }
  return out
}

/**
 * Replaces each [ModifierSharedElement] of [modifier] by its wire element, the distances measured from this composition's place
 * in the chains of enclosing scopes. A scope that is not an ancestor fails here (design §37): a debug host (one that declares
 * `keliver.animationAudit@1`) throws, any other reports the message once and leaves the modifier out.
 */
@Composable
private fun resolveSharedElements(modifier: Modifier = Modifier): Modifier {
  val layouts = dev.keliver.compose.animation.LocalSharedTransitionScopes.current
  val visibilities = dev.keliver.compose.animation.LocalVisibilityScopes.current
  val debug = KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current
  var out: Modifier = Modifier
  modifier.forEach { e ->
    if (e is ModifierSharedElement) {
      val layout = layouts?.distanceTo(e.layout) ?: -1
      val visibility = if (e.visibility == null) -1 else visibilities?.distanceTo(e.visibility) ?: -1
      if (layout < 0 || (e.visibility != null && visibility < 0)) {
        if (debug) throw IllegalStateException(SHARED_NOT_AN_ANCESTOR)
        AnimationMismatches.report(SHARED_NOT_AN_ANCESTOR)
      } else {
        out = out then e.factory(layout, visibility)
      }
    } else {
      out = out then e
    }
  }
  return out
}

/** The elements of [modifier] that only the composition of the widget that carries them can turn into wire elements. */
@Composable
private fun resolveInComposition(held: Int, modifier: Modifier = Modifier): Modifier {
  val shared = if (held and HOLDS_SHARED != 0) resolveSharedElements(modifier) else modifier
  return if (held and HOLDS_PER_FRAME != 0) resolvePerFrame(shared) else shared
}

/**
 * [rememberModifierEvents] for a widget that needs the composition: its chain holds something of [NEEDS_COMPOSITION], or it is
 * the one that watches its composition's channels, or its window's ([watched]: see [ChannelHolder.watches]). [held]: [chainContents]
 * of [modifier], whose values from another place are resolved for [place].
 */
@Composable
private fun rememberComposedModifierEvents(held: Int, watched: Int, generations: ChainGenerations, place: Place?, modifier: Modifier = Modifier): SplitModifier {
  // The channels (design §45.8): `LocalFocusManager` and the platform locals, one scope and one widget for a composition, and one of
  // each for a window in it (its focus and its keyboard). First, so that the widget that took the watch gives it back when it leaves,
  // or when this composition fails below.
  val ofScreen = if (watched and ChannelHolder.SCREEN != 0) rememberWatchedChannels(window = null, generations) else null
  val ofWindow = if (watched and ChannelHolder.WINDOW != 0) rememberWatchedChannels(generations.window, generations) else null
  val carried = if (ofScreen == null && ofWindow == null) null else listOfNotNull(ofScreen, ofWindow)
  // The elements it leaves are wire elements, so [held] is right for what follows, but for HOLDS_SHARED and HOLDS_PER_FRAME.
  // One condition for both: each costs every chain a slot-table group.
  val chain = if (held and (HOLDS_SHARED or HOLDS_PER_FRAME) != 0) resolveInComposition(held, modifier) else modifier
  // MS4-51b: a per-frame modifier's refusal (`Modifier.offset { … }`, made outside a composable call) waits for this, the
  // widget stub it is passed to: a debug host throws it here, a release host reports it (verify review of #422).
  if (dev.keliver.compose.perframe.perFrameRefusalsPending()) {
    dev.keliver.compose.perframe.settlePerFrameRefusals(KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current)
  }
  val hasEvents = held and NOT_EVENTS.inv() != 0
  // MS4-47 slice 3: a remote element that needs no feature (`anchoredDraggable`) still has its object bound here.
  val hasRemote = held and HOLDS_REMOTE != 0
  // Design §46: the chain's interaction elements (almost no chain has one, so the list is made only for those that do).
  var interactions: ArrayList<ModifierInteractionElement>? = null
  if (held and HOLDS_INTERACTION != 0) {
    val found = ArrayList<ModifierInteractionElement>(1)
    chain.forEach { if (it is ModifierInteractionElement) found += it }
    interactions = found
  }
  var guestConnection: ModifierGuestConnectionElement? = null
  if (held and HOLDS_GUEST_CONNECTION != 0) chain.forEach { if (it is ModifierGuestConnectionElement) guestConnection = it }
  guestConnection?.let { e ->
    // K13: debug builds fail where the connection is passed; release builds say so once (MS4-04's channel, as the
    // per-frame refusals) and go on without it.
    if (KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current) throw IllegalStateException(e.message)
    AnimationMismatches.report(e.message)
  }
  // MS4-47: the scope of the callbacks that launch the user's suspend lambdas (`draggable`); only while the chain has one,
  // so it is cancelled when the last such modifier leaves.
  val gestureScope = if (held and HOLDS_SCOPED != 0) rememberCoroutineScope() else null
  val plain = held and HOLDS_FEATURE == 0 && !hasRemote && carried == null
  // A chain with no source leaves here, before the block below, which costs a slot-table group.
  if (plain && interactions == null) {
    return split(chain, hasEvents, features = null, append = emptyList(), scope = gestureScope, generations = generations, place = place)
  }
  // Design §46b: each interaction element's slot. What a slot reported is released when the element leaves the chain (another
  // source, the widget gone) or nobody reads the source any more.
  var slots: ArrayList<InteractionSlot>? = null
  interactions?.let { found ->
    val made = ArrayList<InteractionSlot>(found.size).also { slots = it }
    for (e in found) {
      key(e.source, e.widget) {
        val slot = remember { InteractionSlot(e.source) }
        made += slot
        if (e.source.readMask != 0) DisposableEffect(slot) { onDispose { slot.release() } }
      }
    }
  }
  if (plain) {
    return split(chain, hasEvents, features = null, append = emptyList(), scope = gestureScope, generations = generations, slots = slots, place = place)
  }
  val focus = KeliverHostFeatures.FOCUS_1 in LocalHostFeatures.current
  val remotes = ArrayList<RemoteObject>()
  // The objects whose commands the focus feature carries (a host without it never acknowledges them).
  val focusRemotes = ArrayList<RemoteObject>()
  chain.forEach { e ->
    if (e is ModifierRemoteElement) {
      remotes += e.remote
      if (e.feature != null) focusRemotes += e.remote
    }
  }
  val channels = ArrayList<RemoteObject>()
  carried?.forEach { scope ->
    scope.focus?.let {
      channels += it.remote
      focusRemotes += it.remote
    }
    // The platform commands need no host feature (the extras level gates them).
    scope.platform?.let { channels += it.remote }
  }
  remotes += channels
  // A requester on a screen that is not seen holds its commands until it is (design §45.8).
  val presence = if (focusRemotes.isNotEmpty()) LocalKeliverScreenPresence.current else null
  for (remote in remotes) {
    key(remote) {
      if (remote.type == HandWrittenRemoteTypes.FocusRequester) {
        remote.gateSource = { presence.gateNow() }
      }
      remote.bind()
      // The channels (the focus manager's and the platform commands') have no target: a command waits for the next widget
      // that carries them, and the host runs each once (design §45.8).
      if (remote !in channels) {
        // A command waiting for a target that left composition must not run when the object is bound again.
        // Only when the LAST widget the object is bound to leaves: one requester may be on several targets.
        DisposableEffect(remote) {
          remote.targetEntered()
          onDispose { remote.targetLeft() }
        }
      }
    }
  }
  if (!focus) {
    ReportMissingFeature(chain)
    carried?.forEach { scope ->
      if (scope.focus != null && !scope.missingFeatureSaid) {
        scope.missingFeatureSaid = true
        println("keliver: `LocalFocusManager` needs the host feature ${KeliverHostFeatures.FOCUS_1}, which this host has not declared; its commands are not sent, so they have no effect.")
      }
    }
    for (remote in focusRemotes) DropCommandsOnce(remote)
  }
  val features = if (focus) setOf(KeliverHostFeatures.FOCUS_1) else emptySet()
  val append = ArrayList<ModifierRemoteElement>(2)
  carried?.forEach { scope ->
    scope.focus?.takeIf { focus }?.let { manager ->
      append += ModifierRemoteElement(KeliverHostFeatures.FOCUS_1, "FocusManager", manager.remote, factory = { wire, handle ->
        ExtraFocusManagerImpl(manager = wire, onReport = handle)
      }, onFailed = manager.reports::say)
    }
    scope.platform?.let { platform ->
      append += ModifierRemoteElement(null, "PlatformCommands", platform.remote, factory = { wire, handle ->
        ExtraPlatformCommandsImpl(commands = wire, onReport = handle)
      }, onFailed = platform.reports::say)
    }
  }
  return split(chain, hasEvents, features, append, gestureScope, generations, slots, place)
}

/**
 * The channels of this composition, or of a [window] in it, when some screen has asked for one (the widget that calls this carries
 * them); else null. The one state read a widget makes for its chain, made by the watcher alone ([ChannelHolder.watches]).
 */
@Composable
private fun rememberWatchedChannels(window: WindowBack?, widget: ChainGenerations): ChannelScope? {
  val composer = currentComposer
  remember(composer, window) { ChannelHolder.watch(composer, window, widget) }
  val scope = ChannelHolder.published[window ?: composer] ?: return null
  scope.epoch // a channel came or went
  // A held command's screen may be gone by now (the wire's read of its gate recomposes this widget).
  SideEffect { scope.release() }
  return scope.takeIf { it.focus != null || it.platform != null }
}

/** Says once per name that this host lacks what the chain's elements need: they are not sent, so they have no effect. */
@Composable
private fun ReportMissingFeature(modifier: Modifier = Modifier) {
  modifier.forEach { e ->
    if (e is ModifierNeedsFeature && e.feature != null && reportedMissing.add(e.what)) {
      println("keliver: `${e.what}` needs the host feature ${e.feature}, which this host has not declared; it is not sent, so it has no effect.")
    }
  }
}

private val reportedMissing = HashSet<String>()

/**
 * A host without the feature never acknowledges a command, so the guest does it after the composition
 * that read the wire, and the command does nothing (a requester's `requestFocus` on such a host).
 */
@Composable
private fun DropCommandsOnce(remote: RemoteObject) {
  val pending = remote.wire.commands
  if (pending.isEmpty()) return
  SideEffect {
    remote.onHostReport(RemoteReport(done = pending.associate { it.seq to JsonNull }))
  }
}

/** The [ModifierWordsEventElement]s that tell what the host's layout did, whoever caused it. `onFirstVisible` comes once: left as it is. */
private val LAYOUT_REPORTS = setOf("Modifier.onSizeChanged", "Modifier.onGloballyPositioned", "Modifier.onPlaced", "Modifier.onVisibilityChanged")

/**
 * The split itself. [features]: the host features the stub's host declares, or null to send every
 * element as if declared. [append]: an element for the end of the chain (the composition's FocusManager).
 */
private fun split(
  modifier: Modifier,
  /** Whether the chain holds an element the split replaces or leaves out ([chainContents], but for shared elements). */
  hasEvents: Boolean,
  features: Set<String>?,
  append: List<ModifierRemoteElement>,
  scope: CoroutineScope? = null,
  // U64 (6): null outside composition (splitModifierEvents keeps nothing between calls: every slot is generation 0 then).
  generations: ChainGenerations? = null,
  // Design §46: the slot of each interaction element, in chain order; null outside composition.
  slots: List<InteractionSlot>? = null,
  // Design §51: where the widget is, for what a recorded block says of its colours; null outside composition.
  place: Place? = null,
): SplitModifier {
  if (!hasEvents && append.isEmpty()) {
    generations?.finish(0) // every slot it had is vacated: an event still in flight for one is dropped
    return SplitModifier(modifier, null)
  }
  val gens = generations ?: ChainGenerations()
  val lambdas = ArrayList<() -> Unit>()
  // The generation each slot of THIS table has (the sink compares a handle's against it).
  val tableGens = ArrayList<Int>()
  val payload = ArrayList<Int>(2)
  // The slots whose event is the host's own report and not a touch: a size, a position, a visibility, a command that has run.
  val reports = ArrayList<Int>(0)
  var interactionIndex = 0
  var out: Modifier = Modifier

  /** The table's entry for an absent event: nothing is delivered. */
  val dropStale: () -> Unit = {
    payload.clear()
    StaleModifierEvents.dropped++
  }

  /** Adds [lambda] as the next slot, held by an element of [kind]; returns its handle. */
  fun slot(kind: Any, lambda: () -> Unit): Int {
    val handle = gens.claim(lambdas.size, kind)
    lambdas += lambda
    tableGens += handle ushr ChainGenerations.GENERATION_SHIFT
    return handle
  }

  /** The kind of a wire element: its class (built once with the slot's current handle; rebuilt only when that handle changes). */
  fun elementSlot(lambda: () -> Unit, build: (handle: Int) -> Modifier.Element): Modifier.Element {
    val index = lambdas.size
    val provisional = gens.handleAt(index)
    var element = build(provisional)
    val handle = slot(element::class, lambda)
    if (handle != provisional) element = build(handle)
    return element
  }

  /** Hands the payload words received since the last handle to [take], and clears them. */
  fun words(take: (IntArray) -> Unit): () -> Unit = {
    val w = payload.toIntArray()
    payload.clear()
    take(w)
  }

  fun remote(e: ModifierRemoteElement): Modifier.Element {
    if (e.onReport == null) reports += lambdas.size
    val handle = slot(
      // The object itself (identity): a new FocusRequester / AnchoredDraggableState at this index is a new element, so
      // an acknowledgement or report the old one was owed is dropped, not given to the new one.
      "remote" to e.remote,
      words { received ->
        // With a report callback word 0 is the kind: 0 the acknowledgements that follow, else the object's fields (MS4-47 slice 3).
        val report = e.onReport
        if (report != null && received.isNotEmpty() && received[0] != 0) {
          report(received)
          return@words
        }
        val acks = if (report != null && received.isNotEmpty()) received.copyOfRange(1, received.size) else received
        if (acks.isNotEmpty()) {
          val done = HashMap<Int, kotlinx.serialization.json.JsonElement>()
          val failed = HashMap<Int, String>()
          val cancelled = ArrayList<Int>()
          for (a in acks) {
            val seq = a shr 2
            when (a and 3) {
              // Not used by any host yet. The command is over, the outcome unknown: cancelled, so no caller waits for ever.
              3 -> {
                AnimationMismatches.report(
                  "${e.what}: an acknowledgement of status 3, from a newer host, that this app does not know; the command is taken as cancelled",
                )
                cancelled += seq
              }
              1 -> {
                val name = e.remote.memberOf(seq)?.let { m -> e.remote.memberNames?.invoke(m) }
                failed[seq] = "the host could not run the command" + (if (name == null) "" else " `$name`") +
                  " (a focus target no element has taken yet, or a keyboard, link, clipboard or haptic request this host refused?)"
              }
              2 -> cancelled += seq
              else -> done[seq] = JsonNull
            }
          }
          failed.values.forEach(e.onFailed)
          e.remote.onHostReport(RemoteReport(done = done, failed = failed, cancelled = cancelled))
        }
      },
    )
    return e.factory(e.remote.wire, handle)
  }

  var appended = false

  /** Puts [append]'s elements into the chain, once. */
  fun appendNow() {
    if (appended) return
    appended = true
    for (e in append) out = out then remote(e)
  }

  modifier.forEach { e ->
    if (e is ModifierNeedsFeature && features != null && e.feature.let { it != null && it !in features }) return@forEach
    // A widget's own source is the last element of its chain (the host tells it from a modifier's by that): what the split
    // appends goes before it.
    if (e is ModifierInteractionElement && e.widget) appendNow()
    out = out then when (e) {
      is ModifierEventElement -> elementSlot(e.lambda, e.factory)
      is ModifierEventPairElement -> {
        val index = lambdas.size
        val provisionalFirst = gens.handleAt(index)
        val provisionalSecond = gens.handleAt(index + 1)
        var element = e.factory(provisionalFirst, provisionalSecond)
        val first = slot(element::class to 0, e.first)
        val second = slot(element::class to 1, e.second)
        if (first != provisionalFirst || second != provisionalSecond) element = e.factory(first, second)
        element
      }
      is ModifierEventListElement -> {
        val index = lambdas.size
        val provisional = IntArray(e.lambdas.size) { gens.handleAt(index + it) }
        var element = e.factory(provisional)
        // Every event keeps its own slot, present or not; the kind carries the presence, so an event that goes (or comes back) is a
        // new generation and one in flight for it is dropped.
        val handles = IntArray(e.lambdas.size) { i ->
          val lambda = e.lambdas[i]
          slot(Triple(element::class, i, lambda != null), lambda ?: dropStale)
        }
        if (!handles.contentEquals(provisional)) element = e.factory(handles)
        element
      }
      is ModifierInteractionElement -> {
        val ordinal = interactionIndex++
        val source = e.source
        // Read in the stub's composition, as `reportCount` is: a reader that comes or goes, and each report this element took,
        // recompose it.
        val mask = source.readMask
        if (mask == 0) {
          Modifier
        } else {
          // Outside composition nothing keeps a slot: the element gets one of its own.
          val kept = slots?.get(ordinal) ?: InteractionSlot(source)
          val report = words { w -> kept.report(w.getOrElse(0) { 0 }) }
          val index = lambdas.size
          val provisional = gens.handleAt(index)
          val ack = kept.reportCount
          var element = ExtraInteractionImpl(onState = provisional, mask = mask, ack = ack, target = INTERACTION_SELF)
          val handle = slot(source to "interaction", report)
          if (handle != provisional) element = ExtraInteractionImpl(onState = handle, mask = mask, ack = ack, target = INTERACTION_SELF)
          element
        }
      }
      is ModifierRecordedElement -> {
        // Words 0 and 1, never the last two: a later host may append words, and this reader is in released bundles.
        val recorded = words { w -> if (w.size >= 2) e.block.onSize(w[0], w[1]) }
        val json = if (place == null) e.block.json else e.block.jsonIn(place)
        reports += lambdas.size
        elementSlot(recorded) { handle -> e.factory(json, handle) }
      }
      is ModifierWordsEventElement -> {
        val scoped = e.scopedLambda
        if (e.what in LAYOUT_REPORTS) reports += lambdas.size
        val handle = slot("words:" + e.what, if (scoped != null) words { w -> scoped(w, scope ?: outsideCompositionScope) } else words(e.lambda))
        e.factory(handle)
      }
      is ModifierRemoteElement -> remote(e)
      is ModifierFeatureElement -> e.element
      is ModifierGuestConnectionElement -> {
        // `scope` is null whenever the chain has no scoped callback, in a composition too, so it does not say where this runs.
        // rememberModifierEvents has already thrown (a debug host) or reported this message; reporting it again is harmless
        // (AnimationMismatches says each message once) and is what tells the user when the split ran outside composition
        // (splitModifierEvents), where the host's build is unknown and nothing can throw.
        AnimationMismatches.report(e.message)
        Modifier
      }
      else -> e
    }
  }
  appendNow()
  gens.finish(lambdas.size)
  return SplitModifier(out) { handle ->
    if (handle < 0) {
      eventIsAReport() // the handle that follows says whether the user did it
      payload += -1 - handle
    } else {
      // U64 (6): the handle is the slot's index and the generation of the element the HOST knew; another generation means the
      // element was replaced or removed after the host sent this (its payload words included), so the event is dropped, not delivered.
      val index = handle and ChainGenerations.INDEX_MASK
      if (index < lambdas.size && tableGens[index] == handle ushr ChainGenerations.GENERATION_SHIFT) {
        if (index in reports) eventIsAReport()
        lambdas[index].invoke()
      } else {
        payload.clear()
        StaleModifierEvents.dropped++
      }
    }
  }
}

/** Compose's `model: Any?` on the wire: a URL. Other models are Gate B. */
public fun imageModel(model: Any?): String? = when (model) {
  null -> null
  is String -> model
  else -> model.toString()
}
