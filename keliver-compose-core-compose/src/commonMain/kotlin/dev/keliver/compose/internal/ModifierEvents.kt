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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.Modifier
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.compose.ExtraFocusManagerImpl
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.focus.FocusManagerHolder
import dev.keliver.compose.ui.focus.FocusManagerProxy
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

/** One recording of a guest block: the wire's JSON text, and whether the block read `size` while it ran. */
public class BlockRecording(public val json: String, public val readSize: Boolean)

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
  private val recorded = derivedStateOf {
    version // a new block from the caller's recomposition
    if (!recordAtZero && (width <= 0 || height <= 0)) {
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
  val block = remember { RecordedBlock(record, recordAtZero) }
  block.update(record)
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
 * number times 4, plus 0 when it ran, 1 when it failed and 2 when it was cancelled. Equal when it is the same object: a new command is the stub's own read, not a new chain.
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
  /** spike/core-cost, `sticky`: this widget's split has a group of its own. */
  var composed = false

  // Allocated on the first claim: a widget whose chain never had an event element costs only this object.
  private var kinds: ArrayList<Any?>? = null
  private var gens: ArrayList<Int>? = null
  private var counter = 0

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
 * element's object is sent unbound, and an element that needs a host feature is sent as if the host had it.
 */
public fun splitModifierEvents(modifier: Modifier): SplitModifier = split(modifier, features = null, append = null)

/**
 * The generated stubs' split (MS4-44), in the stub's composition: as [splitModifierEvents], and also
 * - binds each remote object a modifier carries ([ModifierRemoteElement]: a `FocusRequester`), so its
 *   commands can be sent while this widget is composed, and reads its wire here, so a new command
 *   recomposes this stub alone;
 * - leaves out the elements a host feature they need is missing for ([ModifierNeedsFeature]), and says so once;
 * - takes part in the guest composition's choice of the widget that carries its `FocusManager`
 *   (`FocusManagerHolder.carrier`): when this widget is the one, the manager's wire goes at the end of its chain.
 */
@Composable
@androidx.compose.runtime.ExplicitGroupsComposable
public fun rememberModifierEvents(modifier: Modifier = Modifier): SplitModifier = when (ModifierEventsVariant.v) {
  0 -> asShipped(modifier) // as shipped
  1 -> split(modifier, features = null, append = null) // the prototype's behaviour: no composition at all
  2 -> asShipped(modifier) // as shipped, `published` read without a snapshot read
  3 -> flat(modifier) // one walk and one group on the plain path; the snapshot read kept
  4 -> flat(modifier) // 3 and 2
  5 -> noGroups(modifier) // 4 without its one group (a bound: a change of path would replace the widget)
  6 -> oneReader(modifier) // a candidate fix: 3, and one widget per composition makes the snapshot read
  8 -> flat(modifier) // 3 with one Int state read in place of the state map's
  else -> sticky(modifier) // a candidate fix: 6 without a group on the plain path; a widget that needed one keeps it
}

private fun needsComposition(kind: Int, composer: Any, generations: ChainGenerations): Boolean =
  kind == 2 || FocusManagerHolder.reads(composer, generations) || dev.keliver.compose.perframe.perFrameRefusalsPending()

@Composable
private fun composed(modifier: Modifier = Modifier, generations: ChainGenerations): SplitModifier {
  val composer = currentComposer
  remember { FocusManagerHolder.Reader(composer, generations) }
  return rememberResolvedModifierEvents(resolveSharedElements(modifier), generations)
}

@Composable
private fun oneReader(modifier: Modifier = Modifier): SplitModifier {
  val generations = remember { ChainGenerations() }
  val kind = chainKind(modifier)
  return if (needsComposition(kind, currentComposer, generations)) composed(modifier, generations) else splitPlain(modifier, kind, generations)
}

@OptIn(androidx.compose.runtime.InternalComposeApi::class, androidx.compose.runtime.ComposeCompilerApi::class)
@Composable
@androidx.compose.runtime.ExplicitGroupsComposable
private fun sticky(modifier: Modifier = Modifier): SplitModifier {
  val generations = remember { ChainGenerations() }
  val kind = chainKind(modifier)
  val composer = currentComposer
  if (!generations.composed && !needsComposition(kind, composer, generations)) return splitPlain(modifier, kind, generations)
  // Never back to the plain path: without this group the runtime would replace the widget that follows it. The replaceable
  // group (not a replace group) is what may be INSERTED before that widget and keep it.
  generations.composed = true
  composer.startReplaceableGroup(0x4b454c49)
  val split = composed(modifier, generations)
  composer.endReplaceableGroup()
  return split
}

/** Throwaway switch of spike/core-cost: which way [rememberModifierEvents] works. */
public object ModifierEventsVariant {
  public var v: Int = 0

  /** For ModifierEventsPathTest: every published manager has a widget that carries it. */
  public fun carried(): Boolean = FocusManagerHolder.published.isNotEmpty() && FocusManagerHolder.published.values.all { it.carrier != null }
}

private fun published(composer: Any) =
  if (ModifierEventsVariant.v == 8) {
    if (FocusManagerHolder.count == 0) null else FocusManagerHolder.published[composer]
  } else if (ModifierEventsVariant.v !in 1..5 || ModifierEventsVariant.v == 3) FocusManagerHolder.published[composer] else FocusManagerHolder.plain(composer)

@Composable
private fun asShipped(modifier: Modifier = Modifier): SplitModifier =
  rememberResolvedModifierEvents(resolveSharedElements(modifier), remember { ChainGenerations() })

/** 0: nothing to split; 1: only events that need no composition; 2: the rest. */
private fun chainKind(modifier: Modifier): Int {
  var kind = 0
  modifier.forEach {
    if (it is ModifierEventElement || it is ModifierEventPairElement || it is ModifierRecordedElement) {
      if (kind == 0) kind = 1
    } else if (it is ModifierSharedElement || it is ModifierGuestConnectionElement || it is ModifierNeedsFeature) {
      kind = 2
    }
  }
  return kind
}

private fun splitPlain(modifier: Modifier, kind: Int, generations: ChainGenerations): SplitModifier =
  if (kind == 0) {
    generations.finish(0)
    SplitModifier(modifier, null)
  } else {
    split(modifier, features = null, append = null, generations = generations)
  }

@Composable
private fun flat(modifier: Modifier = Modifier): SplitModifier {
  val generations = remember { ChainGenerations() }
  val kind = chainKind(modifier)
  return if (kind == 2 || published(currentComposer) != null || dev.keliver.compose.perframe.perFrameRefusalsPending()) {
    rememberResolvedModifierEvents(resolveSharedElements(modifier), generations)
  } else {
    splitPlain(modifier, kind, generations)
  }
}

@Composable
@androidx.compose.runtime.ExplicitGroupsComposable
private fun noGroups(modifier: Modifier = Modifier): SplitModifier {
  val generations = remember { ChainGenerations() }
  val kind = chainKind(modifier)
  check(kind != 2 && published(currentComposer) == null)
  return splitPlain(modifier, kind, generations)
}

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
 * Replaces each [ModifierSharedElement] of [modifier] by its wire element, the distances measured from this composition's place
 * in the chains of enclosing scopes. A scope that is not an ancestor fails here (design §37): a debug host (one that declares
 * `keliver.animationAudit@1`) throws, any other reports the message once and leaves the modifier out.
 */
@Composable
private fun resolveSharedElements(modifier: Modifier = Modifier): Modifier {
  var has = false
  modifier.forEach { if (it is ModifierSharedElement) has = true }
  if (!has) return modifier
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

@Composable
private fun rememberResolvedModifierEvents(modifier: Modifier = Modifier, generations: ChainGenerations): SplitModifier {
  // MS4-51b: a per-frame modifier's refusal (`Modifier.offset { … }`, made outside a composable call) waits for this, the
  // widget stub it is passed to: a debug host throws it here, a release host reports it (verify review of #422).
  if (dev.keliver.compose.perframe.perFrameRefusalsPending()) {
    dev.keliver.compose.perframe.settlePerFrameRefusals(KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current)
  }
  // U64 (6): the generations of this widget's event slots, kept while the widget is composed (only a chain with events has one).
  // Taken by every stub, a chain with no events included: the removal of the last event element must reach it (one small
  // object per widget that takes a modifier; its tables are allocated on the first claim).
  var needsFeature = false
  // MS4-47 slice 3: a remote element that needs no feature (`anchoredDraggable`) still has its object bound here.
  var hasRemote = false
  modifier.forEach {
    if (it is ModifierNeedsFeature && it.feature != null) needsFeature = true
    if (it is ModifierRemoteElement) hasRemote = true
  }
  var guestConnection: ModifierGuestConnectionElement? = null
  modifier.forEach { if (it is ModifierGuestConnectionElement) guestConnection = it }
  guestConnection?.let { e ->
    // K13: debug builds fail where the connection is passed; release builds say so once (MS4-04's channel, as the
    // per-frame refusals) and go on without it.
    if (KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current) throw IllegalStateException(e.message)
    AnimationMismatches.report(e.message)
  }
  // MS4-47: the scope of the callbacks that launch the user's suspend lambdas (`draggable`); only while the chain has one,
  // so it is cancelled when the last such modifier leaves.
  var hasScoped = false
  modifier.forEach { if (it is ModifierWordsEventElement && it.scopedLambda != null) hasScoped = true }
  val gestureScope = if (hasScoped) rememberCoroutineScope() else null
  // The one state read every stub makes: null until a screen asks for LocalFocusManager.
  // The scope is this composition's (its composer is the key), so two compositions of one guest each
  // carry their own manager.
  val scope = published(currentComposer)
  var manager: FocusManagerProxy? = null
  if (scope != null) {
    scope.epoch // a carrier left: whoever composes next may take over
    val claim = remember(scope) { FocusManagerHolder.Claim(scope) }
    if (scope.carrier == null) scope.carrier = claim
    if (scope.carrier === claim) manager = scope.proxy
  }
  if (!needsFeature && !hasRemote && manager == null) return split(modifier, features = null, append = null, scope = gestureScope, generations = generations)
  val focus = KeliverHostFeatures.FOCUS_1 in LocalHostFeatures.current
  val remotes = ArrayList<RemoteObject>()
  // The objects whose commands the focus feature carries (a host without it never acknowledges them).
  val focusRemotes = ArrayList<RemoteObject>()
  modifier.forEach { e ->
    if (e is ModifierRemoteElement) {
      remotes += e.remote
      if (e.feature != null) focusRemotes += e.remote
    }
  }
  if (manager != null) {
    remotes += manager.remote
    focusRemotes += manager.remote
  }
  for (remote in remotes) {
    key(remote) {
      remote.bind()
      // A command waiting for a target that left composition must not run when the object is bound again.
      // Only when the LAST widget the object is bound to leaves: one requester may be on several targets.
      DisposableEffect(remote) {
        remote.targetEntered()
        onDispose { remote.targetLeft() }
      }
    }
  }
  if (!focus) {
    ReportMissingFeature(modifier)
    if (manager != null && scope != null && !scope.missingFeatureSaid) {
      scope.missingFeatureSaid = true
      println("keliver: `LocalFocusManager` needs the host feature ${KeliverHostFeatures.FOCUS_1}, which this host has not declared; its commands are not sent, so they have no effect.")
    }
    for (remote in focusRemotes) DropCommandsOnce(remote)
  }
  val features = if (focus) setOf(KeliverHostFeatures.FOCUS_1) else emptySet()
  val append = if (manager != null && focus) {
    ModifierRemoteElement(KeliverHostFeatures.FOCUS_1, "FocusManager", manager.remote, factory = { wire, handle ->
      ExtraFocusManagerImpl(manager = wire, onReport = handle)
    }, onFailed = manager.reports::say)
  } else {
    null
  }
  return split(modifier, features, append, gestureScope, generations)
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

/**
 * The split itself. [features]: the host features the stub's host declares, or null to send every
 * element as if declared. [append]: an element for the end of the chain (the composition's FocusManager).
 */
private fun chainHasEvents(modifier: Modifier, append: Boolean): Boolean {
  var hasEvents = append
  modifier.forEach {
    if (it is ModifierEventElement ||
      it is ModifierEventPairElement ||
      it is ModifierRecordedElement ||
      it is ModifierNeedsFeature ||
      it is ModifierGuestConnectionElement
    ) {
      hasEvents = true
    }
  }
  return hasEvents
}

private fun split(
  modifier: Modifier,
  features: Set<String>?,
  append: ModifierRemoteElement?,
  scope: CoroutineScope? = null,
  // U64 (6): null outside composition (splitModifierEvents keeps nothing between calls: every slot is generation 0 then).
  generations: ChainGenerations? = null,
): SplitModifier {
  if (!chainHasEvents(modifier, append != null)) {
    generations?.finish(0) // every slot it had is vacated: an event still in flight for one is dropped
    return SplitModifier(modifier, null)
  }
  val gens = generations ?: ChainGenerations()
  val lambdas = ArrayList<() -> Unit>()
  // The generation each slot of THIS table has (the sink compares a handle's against it).
  val tableGens = ArrayList<Int>()
  val payload = ArrayList<Int>(2)
  var out: Modifier = Modifier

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
              1 -> failed[seq] = "the host could not run the command (a focus target no element has taken yet?)"
              2 -> cancelled += seq
              else -> done[seq] = JsonNull
            }
          }
          failed.values.firstOrNull()?.let(e.onFailed)
          e.remote.onHostReport(RemoteReport(done = done, failed = failed, cancelled = cancelled))
        }
      },
    )
    return e.factory(e.remote.wire, handle)
  }

  modifier.forEach { e ->
    if (e is ModifierNeedsFeature && features != null && e.feature.let { it != null && it !in features }) return@forEach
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
      is ModifierRecordedElement -> {
        val recorded: () -> Unit = {
          if (payload.size >= 2) {
            val height = payload.removeAt(payload.size - 1)
            val width = payload.removeAt(payload.size - 1)
            e.block.onSize(width, height)
          }
          payload.clear()
        }
        val json = e.block.json
        elementSlot(recorded) { handle -> e.factory(json, handle) }
      }
      is ModifierWordsEventElement -> {
        val scoped = e.scopedLambda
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
  if (append != null) out = out then remote(append)
  gens.finish(lambdas.size)
  return SplitModifier(out) { handle ->
    if (handle < 0) {
      payload += -1 - handle
    } else {
      // U64 (6): the handle is the slot's index and the generation of the element the HOST knew; another generation means the
      // element was replaced or removed after the host sent this (its payload words included), so the event is dropped, not delivered.
      val index = handle and ChainGenerations.INDEX_MASK
      if (index < lambdas.size && tableGens[index] == handle ushr ChainGenerations.GENERATION_SHIFT) {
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
