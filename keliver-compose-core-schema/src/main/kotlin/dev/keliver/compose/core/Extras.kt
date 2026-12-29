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
package dev.keliver.compose.core

import dev.keliver.schema.AtOrigin
import dev.keliver.schema.Children
import dev.keliver.schema.DrawingLayers
import dev.keliver.schema.HostReport
import dev.keliver.schema.Modifier
import dev.keliver.schema.NeverCached
import dev.keliver.schema.NotData
import dev.keliver.schema.PositionKey
import dev.keliver.schema.Property
import dev.keliver.schema.Replayable
import dev.keliver.schema.Report
import dev.keliver.schema.StyleToken
import dev.keliver.schema.TextPaths
import dev.keliver.schema.Widget

/*
 * Keliver extras (docs/COMPOSE_GENERATOR_DESIGN.md §14): hand-written widgets that are not Compose
 * API, imported from dev.keliver.compose.extras so a reader sees they are not Compose. Tags from 500
 * up; the generated group's lock assigns from 1.
 *
 * NF5's frame rules (docs/SHOW_BEFORE_COMPUTE.md 2.4) are written here by hand (MS4-36 slice 1), as in the
 * prototype's extras: the lazy item, the animated reference, the press signal and the retained container
 * and its entry are replayable. Not annotated, so never replayed (fail closed): the skeleton (a loading
 * state), and the extras whose values are recorded blocks or host-object handles (inline content, the three
 * draw scopes, focus, semantics, progress semantics, draggable, anchored draggable, scrollable, transformable,
 * nested scroll, animated content, crossfade): their text paths and hooks are MS4-36 slice 2's. A new extra
 * left unannotated fails closed AND fails FrameRuleEmitterTest until it is named in that test's off-list.
 */

/** An animated skeleton placeholder, drawn by the host (its renderer is the one hand-written one). */
// 1: the shape's clip (host Extras.kt ComposeUiExtraShimmer: Box(Modifier.clip(shape).drawBehind {}))
@DrawingLayers(1)
@Widget(500)
public data class ExtraShimmer(
  @Property(1) val shape: dev.keliver.compose.ui.graphics.Shape,
  @Property(1000) val modifierEvent: ((kotlin.Int) -> Unit)? = null,
)

/**
 * One item of a generated lazy list's window (docs/COMPOSE_GENERATOR_DESIGN.md §16): the guest's
 * item key (typed, as a string) and the item's content, which the host renders in the real
 * `LazyItemScope`. Structure only; screens never name it.
 */
@Replayable
// 0: host Extras.kt ComposeUiExtraLazyItem composes its children in place, without a layer
@DrawingLayers(0)
@Widget(501)
public data class ExtraLazyItem(
  @Property(1) @PositionKey val key: String?,
  @Children(1) val content: GenLazyItemScope.() -> Unit,
)

/**
 * An animated reference (docs/COMPOSE_GENERATOR_DESIGN.md §10, Gate B-e): the guest's
 * `animate*AsState` value for [param] of the generated element that follows this one, or, at the
 * end of a widget's chain, of the widget itself. The host wraps that argument in the real
 * `animate*AsState` ([ref] carries the id, spec and label). Structure only; screens never name it.
 * A host built before it ignores it (an unknown modifier) and renders the target with no animation.
 */
@Replayable
// 0: host Animation.kt trailingAnimated/animated only animate values; a layer the value drives is its member's
@DrawingLayers(0)
@Modifier(500)
public data class ExtraAnimated(
  /** A parameter's name: a code. */
  @StyleToken val param: String,
  /** An id and a spec: codes. The debug label is not part of the value any more ([label]). */
  @StyleToken val ref: dev.keliver.compose.animation.core.AnimatedRef,
  /**
   * The guest's debug label for the animation (inspector name only; never drawn). Split out of [ref] in MS4-36 slice 2,
   * so a `Shell` frame does not keep guest text: `@NeverCached`. Empty: the host's default name (a modifier property
   * cannot be a nullable String: the protocol codegen's serializer for it does not compile).
   */
  @NeverCached val label: String = "",
)

/**
 * The host's press signal (NF3; keliver-nav's pre-composition on touch-down): the host sends
 * [onPress] (a modifier event handle, as a clickable's) when a finger goes down on the element
 * (inside a scroll container, once the finger has stayed still for a moment), and [onCancel] when
 * that gesture ends, whatever ended it: after the click if there was one, or when the finger moved
 * out, a scroll took the gesture, another element took the click, or the gesture was cancelled.
 * Both are sent on the event path a click takes, so the press reaches the guest before the click
 * and without waiting for it. Structure only; screens never name it.
 *
 * D2: a host declares it as the host feature `keliver.press@1` and a guest sends it only to a host
 * that does. A host built before it would ignore it as an unknown modifier, and a guest then falls
 * back to the click.
 */
@Replayable
// 0: host Press.kt applyExtraPress adds pointer input only
@DrawingLayers(0)
@Modifier(501)
public data class ExtraPress(
  /** Event handles: wire bookkeeping. */
  @NotData val onPress: Int,
  @NotData val onCancel: Int,
)

/**
 * A retained back stack whose back the host shows (NF1; keliver-nav's `KeliverNavHostFrame`).
 * [entries] are [ExtraRetainedEntry]s, bottom first, and the host shows the last one. The others
 * stay in the host's tree, so their native state (a list's scroll position) survives, but they are
 * not measured, placed or drawn, take no input, hold no focus and expose no semantics.
 *
 * On a system back press, when the shown entry is not the first and its
 * [ExtraRetainedEntry.hostBack] is set, the host shows the entry below at once, in the frame of the
 * press, and sends [onBack] with that entry's key. It keeps showing that entry until [backHandled]
 * reaches the number of [onBack] calls it has sent; from then on it shows the guest's last entry
 * again, so the guest's state always wins. Structure only; screens never name it.
 *
 * D2: a host without tags 502/503 THROWS while applying the batch that creates them (the parent's
 * children change names a node it skipped), which takes down the whole content. Extras are outside
 * the lock and nothing gates them yet; gate A is prototype-only and unpublished, so no shipped host
 * meets such a bundle. Before it leaves the prototype, extras must be in the versioned surface, the
 * index's widgetVersion gate must read that number, and a test must show an older host refusing the
 * bundle at selection.
 */
@Replayable
// 0: host Retained.kt ComposeUiExtraRetained keeps compositions; no graphicsLayer, clip or layered placement
@DrawingLayers(0)
@Widget(502)
public data class ExtraRetained(
  /** How many [onBack] calls the guest has handled (confirmed or refused). Back bookkeeping. */
  @Property(1) @NotData val backHandled: Int,
  /** The host went back on its own and now shows the entry with this key. */
  @Property(2) val onBack: (String) -> Unit,
  /**
   * NF5 B4 (docs/SHOW_BEFORE_COMPUTE.md 3.2, I13), sent only by a guest that checked the host feature `keliver.nav.reveal@1`:
   * the guest's answers to the host's `reveal` events, one per token, the newest four, oldest first. "" (the default) is
   * none: a guest without reveals, or an older bundle, carries none. Added at extras level 6, with a default.
   * U68: locked as text (`core-extras.lock.json`'s `jsonShapes`); a change of the line below is a new member, not an edit.
   * `o` is `bind` (`k` is the entry the click bound) or a decline: `noNavigation` (the click did not navigate), `otherKind`
   * (it opened another kind) or `cancelled` (a `cancelReveal` was handled first); `k` is present only for `bind`.
   * @jsonShape [{"t":token,"o":"bind"|"noNavigation"|"otherKind"|"cancelled","k":entryKey}]
   */
  @Property(3) @StyleToken val revealAnswers: String = "",
  /**
   * NF5 B4: the newest `cancelReveal` the guest has handled, after undoing what the click did: `t` is the token and `e` holds
   * the epoch each entry the cancel left in the container was declared at right after the cancel (its `e_ack`), by entry key.
   * "" (the default) is none. Added at extras level 6, with a default.
   * U68: locked as text; a change of the line below is a new member, not an edit.
   * @jsonShape {"t":token,"e":{entryKey:epoch}}
   */
  @Property(4) @StyleToken val revealAck: String = "",
  /**
   * NF5 B4: the host revealed the entry with this key for the click that follows (`reveal(token, entryKey)`), in the same
   * Zipline task as that click, before it. Null (the default): the guest handles none. Added at extras level 6.
   */
  @Property(5) val reveal: ((Int, String) -> Unit)? = null,
  /** NF5 B4: the user left the reveal, or `REVEAL_LIMIT` passed (`cancelReveal(token)`). Null (the default): none. Level 6. */
  @Property(6) val cancelReveal: ((Int) -> Unit)? = null,
  /** NF5 B4: the revealed entry went live on the host (`revealLive(token)`). Null (the default): none. Level 6. */
  @Property(7) val revealLive: ((Int) -> Unit)? = null,
  @Children(1) val entries: () -> Unit,
)

/** One entry of an [ExtraRetained] stack. Structure only; screens never name it. */
@Replayable
// 0: host Retained.kt ComposeUiExtraRetainedEntry composes its entry in place, without a layer
@DrawingLayers(0)
@Widget(503)
public data class ExtraRetainedEntry(
  /** The guest's key for this entry, unique in its stack. */
  @Property(1) @PositionKey val key: String,
  /**
   * Whether the host may go back from this entry on its own: the guest can pop it, and no
   * `BackHandler` in it was enabled when it was last shown. Back bookkeeping.
   */
  @Property(2) @NotData val hostBack: Boolean,
  /**
   * NF5 B0 (docs/SHOW_BEFORE_COMPUTE.md 3.5, I14), declared only by a guest that checked the host feature
   * `keliver.nav.retainedContainer@2`: the entry's state, one of [ENTRY_STATE_SHOWN], [ENTRY_STATE_RETAINED] and
   * [ENTRY_STATE_PREPARED], or 0, "not declared". A guest that declares none (every guest built before this)
   * keeps the container's order rule: the last entry is shown and the others are hidden. A `Prepared` entry is
   * never placed, drawn or used as a back target. Added at extras level 4, with a default, because an older
   * bundle carries the entry without it.
   */
  @Property(3) @NotData val state: Int = 0,
  /**
   * The epoch [state] was declared at. The state takes effect only when the entry's content root, an
   * [ExtraContentEpoch], carries the same epoch (I14); until then the entry is `Pending`. Ignored while [state] is 0.
   */
  @Property(4) @NotData val epoch: Int = 0,
  @Children(1) val content: GenBoxScope.() -> Unit,
)

/** An [ExtraRetainedEntry.state] a guest has not declared: the container's order rule applies. */
public const val ENTRY_STATE_UNDECLARED: Int = 0

/** The entry is the one on screen (live). */
public const val ENTRY_STATE_SHOWN: Int = 1

/** The entry stays composed below the shown one and is a back target. */
public const val ENTRY_STATE_RETAINED: Int = 2

/** The entry is composed ahead of use: measured while idle, never placed or drawn, never a back target. */
public const val ENTRY_STATE_PREPARED: Int = 3

/**
 * The content root of a retained entry that declares a state (NF5 B0, I14): [epoch] is the epoch of the route the
 * content below it was composed for. Whichever composition composes the entry's content emits it as the content's
 * only root, so the host learns which declaration the content belongs to whatever order the two reach it in.
 * Structure only; screens never name it. A transparent wrapper: it adds no layout of its own.
 */
@Replayable
// 0: host Retained.kt ComposeUiExtraContentEpoch keys its content only
@DrawingLayers(0)
@Widget(509)
public data class ExtraContentEpoch(
  @Property(1) @NotData val epoch: Int,
  @Children(1) val content: () -> Unit,
)

/**
 * One section of a retained entry (NF5 B0b, docs/SHOW_BEFORE_COMPUTE.md 3.5): a part of the entry's content that a
 * separate composition composes, so a heavy or list kind's preparation is bounded per call. The guest places it in the
 * entry's chrome where the section goes. [contentEpoch] is the epoch of the route the section's content was composed for, as
 * [ExtraContentEpoch.epoch] is for the chrome's root; 0, the unset value, means "no content yet", so a section that has
 * been attached but not composed holds its entry `Pending`. The host registers every section with the nearest
 * enclosing [ExtraRetainedEntry] when it is composed under it (and unregisters it when it leaves the composition), and
 * an entry with a declared state takes effect only when its chrome root AND every registered section carry the entry's
 * epoch (I14). A section must be a direct part of the chrome from its first apply, never inside a lazy item (a late
 * section holds the entry `Pending`). A transparent wrapper: it adds no layout of its own. Structure only; screens never name it. Added at extras level 5.
 */
@Replayable
// 0: host Retained.kt ComposeUiExtraEntrySection composes its section in place, without a layer
@DrawingLayers(0)
@Widget(510)
public data class ExtraEntrySection(
  @Property(1) @NotData val contentEpoch: Int,
  @Children(1) val content: () -> Unit,
)

/**
 * One entry of a text widget's `inlineContent` map (MS4-49, docs/COMPOSE_GENERATOR_DESIGN.md §38; K8): the placeholder
 * text layout reserves in the line (its [width] and [height], `sp` or `em`, and Compose's vertical alignment number
 * [align]) for the string's annotation with id [id], and the composable the guest composed for it ([content]), which
 * the host places there. The widget's `inlineContent` children are these. Structure only; screens never name it.
 * A host built before it does not know tag 507 (an unknown widget: MS4-23 refuses the bundle on the core level).
 */
// 0: host InlineContent.kt ComposeUiExtraInlineContent: an InlineTextContent placeholder, no layer
@DrawingLayers(0)
@Widget(507)
public data class ExtraInlineContent(
  @Property(1) val id: String,
  @Property(2) val width: dev.keliver.compose.ui.unit.TextUnit,
  @Property(3) val height: dev.keliver.compose.ui.unit.TextUnit,
  @Property(4) val align: Int,
  @Children(1) val content: () -> Unit,
)

/*
 * MS4-22 (G3), recorded draw scopes (docs/COMPOSE_GENERIC_MECHANISMS.md §1.3). The three draw modifiers
 * carry the guest's recorded block as JSON text ([block], an array of commands in the shared values
 * lock's `scopes` tags) and replay it on the host's real scope. [block] is empty ("") until the guest
 * has recorded one. [onSize] is a modifier event handle: the host sends the laid-out size through it,
 * as two payload words (-1 - width, -1 - height, in pixels) and then the handle, once per layout
 * change, and the guest re-records with that `size`. Structure only: screens write
 * `Modifier.drawBehind {}`, `drawWithContent {}`, `graphicsLayer {}` and `Canvas {}`.
 */

/**
 * `Modifier.drawBehind {}`: nothing is drawn until the guest has recorded at the real size.
 *
 * MS4-36 (8): replayable. [block] is JSON whose text (`drawText`'s) `Shell` replaces (`@scope`: the text arguments of
 * every command, at any depth); [onSize] is the host's size report to the guest, not input.
 */
@Replayable
@HostReport
// 0: host RecordedDraw.kt applyExtraDrawBehind replays draw commands; replays make no layer
@DrawingLayers(0)
@Modifier(502)
public data class ExtraDrawBehind(
  @TextPaths("@scope") val block: String,
  @NotData val onSize: Int,
)

/** `Modifier.drawWithContent {}`: until the guest has recorded at the real size, the host draws the content alone. As [ExtraDrawBehind]. */
@Replayable
@HostReport
// 0: host RecordedDraw.kt applyExtraDrawWithContent replays draw commands; replays make no layer
@DrawingLayers(0)
@Modifier(503)
public data class ExtraDrawWithContent(
  @TextPaths("@scope") val block: String,
  @NotData val onSize: Int,
)

/** `Modifier.graphicsLayer {}`: the recording made at the last known size (zero before the first report) applies at once. As [ExtraDrawBehind]. */
@Replayable
@HostReport
// 1: host RecordedDraw.kt applyExtraGraphicsLayer: one Modifier.graphicsLayer {}
@DrawingLayers(1)
@Modifier(504)
public data class ExtraGraphicsLayer(
  @TextPaths("@scope") val block: String,
  @NotData val onSize: Int,
)

/*
 * MS4-44, focus. A `FocusRequester` and the `FocusManager` are remote objects (G2's runtime, written by
 * hand as MS4-15's `TextFieldState`): the guest's proxy sends its commands in its wire, and the host runs
 * each once, on the real object, and acknowledges it. A requester is one host object per guest id, shared
 * by every modifier that names it (one `focusRequester`, any number of `focusProperties` and
 * `focusRestorer`). Events carry their value as payload words before their handle, on the modifier event
 * path (as G3's size reports): a `FocusState` is one word (bit 0 `isFocused`, bit 1 `hasFocus`, bit 2
 * `isCaptured`), an acknowledgement is the command's sequence number. A requester named in a property is
 * its guest id, `Default` or `Cancel` (`FocusRequester.Default`, `FocusRequester.Cancel`), or "" when the
 * guest's block did not set it. D2: a host declares `keliver.focus@1` when it renders these; a guest sends
 * them only to a host that does. Structure only: screens write Compose's focus API.
 */

/** `Modifier.focusRequester(requester)`: [requester] is the proxy's wire; [onReport] the handle of its acknowledgements. */
// 0: host Focus.kt applyExtraFocusRequester: focus only
@DrawingLayers(0)
@Modifier(505)
public data class ExtraFocusRequester(
  val requester: dev.keliver.compose.remote.RemoteObjectWire,
  val onReport: Int,
)

/** `Modifier.onFocusChanged {}`: the host sends the new `FocusState` (one word), then [onFocusChanged]. */
// 0: host Focus.kt applyExtraOnFocusChanged: focus only
@DrawingLayers(0)
@Modifier(506)
public data class ExtraOnFocusChanged(
  val onFocusChanged: Int,
)

/** `Modifier.onFocusEvent {}`: as [ExtraOnFocusChanged], for every focus event. */
// 0: host Focus.kt applyExtraOnFocusEvent: focus only
@DrawingLayers(0)
@Modifier(507)
public data class ExtraOnFocusEvent(
  val onFocusEvent: Int,
)

/**
 * `Modifier.focusProperties {}`: what the guest's block set when it ran. [canFocus] is -1 when the block
 * did not set it, else 0 or 1; each requester is a name as above, "" when not set.
 */
// 0: host Focus.kt applyExtraFocusProperties: focus only
@DrawingLayers(0)
@Modifier(508)
public data class ExtraFocusProperties(
  val canFocus: Int,
  val next: String,
  val previous: String,
  val up: String,
  val down: String,
  val left: String,
  val right: String,
  val start: String,
  val end: String,
)

/** `Modifier.focusRestorer(fallback)`: the fallback requester's name (`Default` when none). */
// 0: host Focus.kt applyExtraFocusRestorer: focus only
@DrawingLayers(0)
@Modifier(509)
public data class ExtraFocusRestorer(
  val fallback: String,
)

/**
 * The guest's `LocalFocusManager` (`clearFocus`, `moveFocus`): one proxy per guest composition, carried by
 * one widget of that composition (the oldest one alive), whose renderer runs the commands on the host's
 * `LocalFocusManager`. Structure only; screens never name it.
 */
// 0: host Focus.kt applyExtraFocusManager: focus only
@DrawingLayers(0)
@Modifier(510)
public data class ExtraFocusManager(
  val manager: dev.keliver.compose.remote.RemoteObjectWire,
  val onReport: Int,
)

/*
 * MS4-45, semantics (docs/COMPOSE_GENERATOR_DESIGN.md §34). `Modifier.semantics {}` and `clearAndSetSemantics {}`
 * carry the guest's recorded block as JSON text ([block], an array of commands in the shared values lock's
 * `scopes` tags, as G3's draw modifiers); the host replays it inside Compose's own `semantics {}`, so the host's
 * semantics tree is built by Compose from the guest's values. No size and no event: the block is recorded
 * when the modifier is written and sent with the chain. A host that does not know the tag skips the modifier
 * (every host reports an unknown modifier and draws the rest), so an old host simply has no guest semantics.
 */

/**
 * `Modifier.semantics(mergeDescendants) {}` ([clear] false) and `Modifier.clearAndSetSemantics {}` ([clear] true).
 *
 * Slice 2 (K13, §34) adds the actions the block set, before the 0.5.0 freeze: [actions] is a JSON array, one entry per
 * action in the order set (`{"k":kind,"l":label,"n":true,"t":text}`: `k` names Compose's member, `l` is its label,
 * `n` is present when the action's lambda was null, `t` is `fillableData`'s text); an entry's position is its action
 * number. [onAction] is the event handle: the host answers every action `true` at once and sends it to the guest as
 * payload words (the action number, then its arguments; numbers as two 16-bit words, text as a length and one word
 * per UTF-16 unit), then this handle (as `onFocusChanged`). -1 when the block set no action. An older bundle does not
 * send the two fields.
 *
 * MS4-45's remainder adds the scroll axis ranges, also before the freeze (§34): per axis, [hasHorizontalRange] says the
 * block set `horizontalScrollAxisRange`, and its [horizontalValue], [horizontalMaxValue] and [horizontalReverse] are the
 * numbers the guest evaluated from the range's lambdas where the block was written (K13: the host's lambdas return the
 * last numbers received). The vertical four are the same. An older bundle does not send them (no range); an older host
 * ignores them (no range, as before).
 */
@Replayable
// 0: host Semantics.kt applyExtraSemantics: semantics only
@DrawingLayers(0)
@Modifier(511)
public data class ExtraSemantics(
  /** MS4-36 (8): JSON whose text (labels, descriptions, test tags) `Shell` replaces (`@scope`). */
  @TextPaths("@scope") val block: String,
  @NotData val mergeDescendants: Boolean,
  @NotData val clear: Boolean,
  /**
   * U68: the JSON this string carries is locked as text (`core-extras.lock.json`'s `jsonShapes`): changing the line below
   * is refused. A new action kind, a new key or another meaning for one is a new member, not an edit of this one.
   * MS4-36 (8): `Shell` replaces each action's label (`l`) and text (`t`).
   * @jsonShape [{"k":kind,"l":label,"n":true,"t":text}]
   */
  @TextPaths("@json:[].l", "@json:[].t") val actions: String = "[]",
  /** The action event's handle: wire bookkeeping. A replayed frame offers no action (nothing would answer it). */
  @NotData val onAction: Int = -1,
  /**
   * MS4-36 (8): the scroll axis ranges are an accessibility service's view of the guest's scroller (a position and its
   * extent, live numbers), so a frame never stores them: it has no range, as a node the guest has not described yet.
   */
  @NeverCached val hasHorizontalRange: Boolean = false,
  @NeverCached val horizontalValue: Float = 0f,
  @NeverCached val horizontalMaxValue: Float = 0f,
  @NeverCached val horizontalReverse: Boolean = false,
  @NeverCached val hasVerticalRange: Boolean = false,
  @NeverCached val verticalValue: Float = 0f,
  @NeverCached val verticalMaxValue: Float = 0f,
  @NeverCached val verticalReverse: Boolean = false,
)

/**
 * `Modifier.progressSemantics(value, valueRange, steps)` ([indeterminate] false) and `progressSemantics()`
 * ([indeterminate] true; the other fields are then ignored). The host calls Compose's own modifier.
 */
// 0: host Semantics.kt applyExtraProgressSemantics: Modifier.progressSemantics, semantics only
@DrawingLayers(0)
@Modifier(512)
public data class ExtraProgressSemantics(
  val value: Float,
  val rangeStart: Float,
  val rangeEnd: Float,
  val steps: Int,
  val indeterminate: Boolean,
)

/**
 * `Modifier.draggable(state, orientation, …)` (MS4-47, docs/COMPOSE_GENERATOR_DESIGN.md §41). The gesture runs on the
 * host in Compose's own `draggable`; [onEvent] is the event handle each report is sent with, as payload words then
 * this handle (as `onFocusChanged`): word 0 the kind (0 a delta, 1 the drag started, 2 the drag stopped), then
 * the values as two 16-bit words per float, exact (a delta; the start position's x and y; the stop velocity). A
 * report is sent only when [onStarted] / [onStopped] say the guest has the callback; deltas always (the state
 * has one). [orientation] is Compose's ordinal (0 Vertical, 1 Horizontal). Hand-written, outside the lock.
 */
// 0: host Gestures.kt applyExtraDraggable: Modifier.draggable, pointer input only
@DrawingLayers(0)
@Modifier(513)
public data class ExtraDraggable(
  val orientation: Int,
  val enabled: Boolean,
  val startDragImmediately: Boolean,
  val reverseDirection: Boolean,
  val onStarted: Boolean,
  val onStopped: Boolean,
  val onEvent: Int,
)

/**
 * `Modifier.nestedScroll(connection)` with a connection the HOST made (MS4-47, §41; Material's scroll behaviours):
 * [connection] names it in the host's registry. A guest-implemented connection is never sent. Hand-written, outside
 * the lock.
 */
// 0: host Gestures.kt applyExtraNestedScroll: Modifier.nestedScroll, no layer
@DrawingLayers(0)
@Modifier(514)
public data class ExtraNestedScroll(
  val connection: String,
)

/**
 * `Modifier.transformable(state, lockRotationOnZoomPan, enabled)` (MS4-47 slice 2, §41): the gesture is Compose's own on
 * the host; each zoom, pan and rotation change, and whether a transformation is in progress, reach the guest as events on
 * [onEvent] (payload words, then the handle). Hand-written, outside the lock.
 */
// 0: host Gestures.kt applyExtraTransformable: Modifier.transformable, pointer input only
@DrawingLayers(0)
@Modifier(515)
public data class ExtraTransformable(
  val lockRotationOnZoomPan: Boolean,
  val enabled: Boolean,
  val onEvent: Int,
  /**
   * `canPan`'s answers by direction (extras level 11, §49): the bits of `PanAnswers`, or -1 for always, what a guest without it
   * sends. A bit is a yes, so every number can be read.
   */
  val canPan: Int = -1,
)

/**
 * `Modifier.anchoredDraggable(state, orientation, …)` (MS4-47 slice 3, §41.2). The gesture, the settle and the fling are Compose's
 * own on the host, over a real `AnchoredDraggableState<Int>` the host makes from [state] (a remote object: the anchors are in its
 * `init`, the guest's commands `animateTo` and `snapTo` are on its wire). The anchor VALUES cross as the guest's own small integers (an
 * index it gave each distinct value). [onEvent] is the event handle: payload words, then the handle, as `draggable`'s; word 0 the
 * kind (0 the acknowledgements of commands, 1 a snapshot of the state's fields: three value ids, then the offset and the last
 * velocity as exact floats, then whether an animation runs). [orientation] is Compose's ordinal; [reverseDirection] -1 (from the
 * layout direction, the overload without it), 0 or 1. [fling] (extras level 3, design §41.4): the guest's
 * `AnchoredDraggableDefaults.flingBehavior` as a JSON object (`pt`: `[[distance, threshold], …]`, the positional threshold's answer for
 * each distance between neighbouring anchors and 0; `spec`: the snap animation spec), or "" for the host's default fling.
 * Hand-written, outside the lock.
 */
// 0: host Gestures.kt applyExtraAnchoredDraggable: Modifier.anchoredDraggable, pointer input only
@DrawingLayers(0)
@Modifier(516)
public data class ExtraAnchoredDraggable(
  val state: dev.keliver.compose.remote.RemoteObjectWire,
  val orientation: Int,
  val enabled: Boolean,
  val reverseDirection: Int,
  val onEvent: Int,
  /**
   * U68: the JSON this string carries is locked as text (`core-extras.lock.json`'s `jsonShapes`): changing the line below is
   * refused. "" is the host's default fling. A changed key or meaning is a new member, not an edit of this one. U67: it has a
   * default because it was added at extras level 3 to an extra older bundles carry without it.
   * @jsonShape {"pt":[[Float,Float]],"spec":AnimationSpecWire}
   */
  val fling: String = "",
)

/**
 * `Modifier.scrollable(state: ScrollState, orientation, …)` (MS4-47 slice 3, §41.2): Compose's own `scrollable` over a real
 * `ScrollState` the host makes from [state], the same wire `verticalScroll` carries. Hand-written, outside the lock.
 */
// 0: host Gestures.kt applyExtraScrollable: Modifier.scrollable without an overscroll effect (Scrollable.kt), no clip
@DrawingLayers(0)
@Modifier(517)
public data class ExtraScrollable(
  val state: dev.keliver.compose.foundation.ScrollStateWire,
  val orientation: Int,
  val enabled: Boolean,
  val reverseDirection: Boolean,
)

/*
 * MS4-20c, AnimatedContent and Crossfade (docs/COMPOSE_GENERATOR_DESIGN.md §36). The guest composes only the TARGET's
 * content: [key] names the target it is the content of (the guest's `contentKey`, typed as a lazy item's key) and the
 * children are that content. The host keeps the children it was given for each key and hands them to the real
 * `AnimatedContent` (or `Crossfade`), which keeps the outgoing content on screen until its exit has run. D2: a host
 * that does not render them throws on the unknown widget tag, as for tags 502 and 503 (504 is `SlotPlaceholder`); a guest sends them only to a
 * host that declares the host feature `keliver.animatedContent@1`.
 */

/**
 * `AnimatedContent`. [transition] is the `ContentTransform` the guest's `transitionSpec` returned for the change to
 * [key] (JSON; empty for the first content, which has no transition).
 */
// 3: AnimatedContent.kt createSizeAnimationModifier clipToBounds, EnterExitTransition.kt createModifier graphicsLayer + placeWithLayer
@DrawingLayers(3)
@Widget(505)
public data class ExtraAnimatedContent(
  @Property(1) val key: String,
  /**
   * U68: locked as text (`core-extras.lock.json`'s `jsonShapes`); a change of the line below is a new member, not an edit.
   * @jsonShape {"enter":EnterTransitionCodec,"exit":ExitTransitionCodec,"size":{"spec":AnimationSpecWire,"clip":Boolean}|null,"z":Float}
   */
  @Property(2) val transition: String,
  @Property(3) val contentAlignment: dev.keliver.compose.ui.Alignment,
  @Children(1) val content: () -> Unit,
)

/** `Crossfade`: [animationSpec] is its float spec. */
// 1: Crossfade.kt Crossfade: Box(Modifier.graphicsLayer { alpha }) around each content
@DrawingLayers(1)
@Widget(506)
public data class ExtraCrossfade(
  @Property(1) val key: String,
  @Property(2) val animationSpec: dev.keliver.compose.animation.core.AnimationSpecWire,
  @Children(1) val content: () -> Unit,
)

/*
 * MS4-48 slice 1, shared elements within a screen (docs/COMPOSE_GENERATOR_DESIGN.md §42). The host renders Compose's real
 * `SharedTransitionLayout` and the shared-element modifiers, so lookahead, matching, the bounds animation and the overlay are
 * Compose's own and nothing crosses the bridge while a transition runs; the guest says only structure and configuration.
 * D2: a guest sends them only to a host that declares the host feature `keliver.sharedTransition@1`; without it the guest
 * lays `SharedTransitionLayout`'s content out in a `Box` and sends no shared-element modifier.
 */

/**
 * `SharedTransitionLayout`: the host renders Compose's own, with the widget's modifier, and gives its real
 * `SharedTransitionScope` to every descendant (the scope chain, design §31): a shared-element modifier names it by distance.
 */
// 0: SharedTransitionScope.kt SharedTransitionLayout: a Box that draws the elements' own layers in its overlay (ExtraSharedElement's)
@DrawingLayers(0)
@Widget(508)
public data class ExtraSharedTransitionLayout(
  @Children(1) val content: () -> Unit,
)

/**
 * `Modifier.sharedElement(state, animatedVisibilityScope, …)` (design §42.2). Applied at its place in the widget's chain (what is
 * left of it is its parent, what is right of it its content). [layout] and [visibility] are RELATIVE scope references, computed
 * by the guest where the widget carrying the modifier is emitted: the distance up the chain of enclosing
 * `SharedTransitionScope`s (0 = the nearest) and of enclosing `AnimatedVisibilityScope`s (0 = the nearest; an
 * `AnimatedContentScope` is one); the host resolves them on its own scope chain. [kind] is 0 for `sharedElement`; slice 2 adds
 * `sharedBounds` (1) and `sharedElementWithCallerManagedVisibility` (2, [visibility] -1, [visible]). [key] is the content key
 * typed as a lazy item's, an object key being the guest's integer id for it. [boundsTransform] is empty for Compose's default
 * (slice 2: a spec). [placeholderSize] is 0 for `ContentSize` and 1 for `AnimatedSize`.
 *
 * Its count of one drawing layer is frozen with tag 518. A later kind that nests more layers (`sharedBounds`, for instance:
 * its enter/exit graphicsLayer and layered placement, and the content's scaling) needs a member with its own tag rather than a
 * new [kind] value.
 */
// 1: SharedTransitionScope.kt sharedElement -> sharedBoundsImpl: SharedContentNode draws into one GraphicsLayer (its overlay reuses it)
@DrawingLayers(1)
@Modifier(518)
public data class ExtraSharedElement(
  val kind: Int,
  val key: String,
  val layout: Int,
  val visibility: Int,
  val visible: Boolean = true,
  /**
   * U68: locked as text (`core-extras.lock.json`'s `jsonShapes`). It carries no JSON today (always empty); slice 2's spec
   * must come as a new member, which the empty shape below forces.
   * @jsonShape ""
   */
  val boundsTransform: String = "",
  val placeholderSize: Int = 0,
  val renderInOverlayDuringTransition: Boolean = true,
  val zIndexInOverlay: Float = 0f,
)

/*
 * NF5 B4c (docs/SHOW_BEFORE_COMPUTE.md 3.2, I13; docs/nf5-b4/DESIGN.md), extras level 7. The host's half of "a tap on this row
 * reveals the prepared screen": the host decides at the row's own click (the `clickable` modifier's, or the widget's `onClick`),
 * so nothing here draws or lays out.
 */

/**
 * `Modifier.revealsPrepared(kind)`: the click of the widget that carries it reveals the prepared entry of [kind] (the entry that
 * declares [ExtraRetainedEntry.kind] with the same id), if the host has one and no reveal is outstanding. The guest sends it only to
 * a host that declares `keliver.nav.reveal@1`. Draws and lays out nothing; where it stands in the chain does not matter.
 */
// 0: host's click decision only (Retained.kt reveal path); no layer
@DrawingLayers(0)
@Modifier(519)
public data class ExtraRevealsPrepared(
  val kind: String,
)

/**
 * On a retained entry, from a guest that checked `keliver.nav.reveal@1`: the id of the kind this entry is the prepared (or parked)
 * entry of, so the host finds the entry a click on a row marked [ExtraRevealsPrepared] reveals. A modifier and not a property of
 * [ExtraRetainedEntry] so that an entry of no kind, and every guest that declares none, sends exactly the bytes it always did (the
 * generated composable would send a property's default on every entry). Draws and lays out nothing.
 */
// 0: a marker the host reads (Retained.kt); no layer
@DrawingLayers(0)
@Modifier(520)
public data class ExtraEntryKind(
  val kind: String,
)

/*
 * NF5 B4d (docs/SHOW_BEFORE_COMPUTE.md 3.2, I13), extras level 8. A shell's own back button: the shell of a revealed screen is
 * inert and nothing reaches the guest, and a tap on this one acts as back (the host cancels the reveal). Nothing else is added.
 */

/**
 * `Modifier.revealBack()`: the widget that carries it is the shell's back button. While a revealed screen is inert a tap on it is
 * the host's back (the reveal ends in `Cancelled`, the list is shown, `cancelReveal(t)` goes to the guest); with no reveal
 * outstanding it is an ordinary widget and its own click is an ordinary click. The guest sends it only to a host that declares
 * `keliver.nav.reveal@1`. Draws and lays out nothing. [enabled] is always true: a modifier needs a member for the lock to hold.
 */
// 0: host RevealBack.kt applyExtraRevealBack: pointer handling only
@DrawingLayers(0)
@Modifier(521)
public data class ExtraRevealBack(
  val enabled: Boolean = true,
)

/*
 * The platform locals (docs/COMPOSE_GENERATOR_DESIGN.md §45.8), extras level 9. `LocalSoftwareKeyboardController`,
 * `LocalUriHandler`, `LocalClipboardManager`, `LocalClipboard` (setting text) and `LocalHapticFeedback` are ONE remote
 * object per guest composition, built like the focus manager's: the guest's proxy sends its commands in its wire, the
 * host runs each once on ITS OWN locals (so an app restricts links by providing its own `LocalUriHandler` around the
 * content) and acknowledges it. A command that fails on the host (a refused link, no keyboard) is told as failed and
 * said once by the guest; it is never thrown into the host. No host feature: the extras level gates it (§33.2).
 */

/**
 * The guest's platform commands: one proxy per guest composition, carried by one widget of that composition (the
 * oldest one alive), whose renderer runs the commands on the host's platform locals. Structure only; screens never
 * name it.
 */
// 0: host Platform.kt applyExtraPlatformCommands runs commands only
@DrawingLayers(0)
@Modifier(522)
public data class ExtraPlatformCommands(
  /**
   * The wire is the remote object's, and what its commands carry is ours, so it is locked as text (`core-extras.lock.json`'s
   * `jsonShapes`): a new command, argument or haptic code is a new member, not an edit of this line (design §45.8).
   *
   * @jsonShape {"1:openUri":{"uri":String},"2:setClipboardText":{"text":String|null},"3:showKeyboard":{},"4:hideKeyboard":{},"5:performHapticFeedback":{"type":Int}} haptic 0:LongPress,1:TextHandleMove,2:Confirm,3:ContextClick,4:GestureEnd,5:GestureThresholdActivate,6:Reject,7:SegmentFrequentTick,8:SegmentTick,9:ToggleOff,10:ToggleOn,11:VirtualKey,12:KeyboardTap
   */
  val commands: dev.keliver.compose.remote.RemoteObjectWire,
  val onReport: Int,
)

/**
 * The host's own interaction source for a guest `interactionSource` (docs/COMPOSE_GENERATOR_DESIGN.md §46b), extras level 10.
 * [target] says whose source it is. 0: the element or the widget itself, that is the click, gesture or focus modifier that directly
 * FOLLOWS this one in the chain, or, when no other element follows, the widget that carries the chain (`Button`). 1 and 2: the start
 * and the end thumb of a `RangeSlider`. The host collects the source's interactions and, while [mask] names a bit (1 pressed,
 * 2 focused, 4 hovered, 8 dragged), sends the bits as one payload word (`-1 - bits`) and then [onState], only when they changed.
 * It sends the next report only after [ack] changed (the guest took the last one), so a guest that is behind gets the latest state,
 * not a queue; when the element leaves the screen it sends 0 if the last report was not 0. Draws and lays out nothing. Structure
 * only; screens never name it.
 */
@Replayable
// 0: host Interactions.kt rememberReportedSource: an interaction source, no layer
@DrawingLayers(0)
@Modifier(523)
public data class ExtraInteraction(
  /** An event handle: wire bookkeeping. */
  @NotData val onState: Int,
  @NotData val mask: Int,
  /** How many reports the guest has taken: wire bookkeeping. */
  @NotData val ack: Int,
  @NotData val target: Int,
)

/**
 * §45.9 (extras level 12). Every place that takes a guest `ScrollState` adds this to its chain: [state] is the remote object that
 * carries the fields the guest reads and its commands (never stored: a replayed frame has no guest to answer and runs no command),
 * [stateId] the guest state's id (the host keys its one real `ScrollState` by it), [onReport] the event handle: words, then the
 * handle, as `anchoredDraggable`'s. Its events are the host's own reports, not input. Draws and lays out nothing.
 */
@HostReport
@Replayable
// 0: host ScrollStateHost.kt applyExtraScrollStateReport reports state only
@DrawingLayers(0)
@Modifier(524)
public data class ExtraScrollStateReport(
  /**
   * The remote object's `RemoteObjectWire` as JSON text; "" in a replayed frame.
   * @jsonShape RemoteObjectWire
   */
  @NeverCached val state: String = "",
  @StyleToken val stateId: String = "",
  @NotData val onReport: Int = -1,
)

/*
 * The theme scope (docs/COMPOSE_GENERATOR_DESIGN.md §51), extras level 13. No host feature: the extras level gates it (§33.2).
 */

/**
 * What a guest's `MaterialTheme(…) { }`, `ProvideTextStyle(…) { }` and `CompositionLocalProvider(LocalContentColor provides …) { }`
 * put around [content]: the host provides the same values with Compose's own functions, so everything below (a generated widget's own
 * defaults, a dialog, a prepared screen) reads them there. Null is "not provided": the value around the scope stays. A reference in a
 * value is resolved where this widget renders; a `colorScheme`, `typography` or `shapes` reference is the HOST's theme at any depth of
 * scopes. A transparent wrapper: it adds no layout of its own. Structure only; screens never name it.
 */
@Replayable
// 0: host ThemeScope.kt ComposeUiExtraThemeScope: MaterialTheme / CompositionLocalProvider only
@DrawingLayers(0)
@Widget(511)
public data class ExtraThemeScope(
  /** Compose's `MaterialTheme` is called (with the three below, or the ones around it), which also sets the text style and the ripple. */
  @Property(1) @NotData val materialTheme: Boolean = false,
  @Property(2) @NotData val colorScheme: dev.keliver.compose.material3.ColorScheme? = null,
  @Property(3) @StyleToken val typography: dev.keliver.compose.material3.Typography? = null,
  @Property(4) @StyleToken val shapes: dev.keliver.compose.material3.Shapes? = null,
  @Property(5) @NotData val contentColor: dev.keliver.compose.ui.graphics.Color? = null,
  @Property(6) @StyleToken val textStyle: dev.keliver.compose.ui.text.TextStyle? = null,
  /** [textStyle] is merged over the one around it (`ProvideTextStyle`), else it replaces it (`LocalTextStyle provides …`). */
  @Property(7) @NotData val textStyleMerges: Boolean = false,
  @Property(8) @NotData val minimumInteractiveComponentSize: dev.keliver.compose.ui.unit.Dp? = null,
  @Children(1) val content: () -> Unit,
)

/*
 * An app's own look of a snackbar (docs/COMPOSE_GENERATOR_DESIGN.md §58), extras level 14. No host feature: the extras level gates it (§33.2).
 */

/**
 * `SnackbarHost(hostState) { data -> … }`: the host's own `SnackbarHost` decides which message shows, for how long, and fades it; [content]
 * is what the guest composed for the message named [key] (null: none yet), and the host keeps it while that message fades out.
 */
@Replayable
@AtOrigin
// 1: SnackbarHost.kt FadeInFadeOutWithScale: Box(Modifier.graphicsLayer(scale, alpha)) around the message
@DrawingLayers(1)
@Widget(512)
public data class ExtraSnackbarHost(
  @Property(1) @StyleToken val hostState: dev.keliver.compose.remote.RemoteObjectWire,
  @Property(2) @Report val hostStateReport: ((dev.keliver.compose.remote.RemoteReport) -> Unit)?,
  /** Which message [content] is for, as the host's report of its state names it: text, for the name of a plain message is what it says. */
  @Property(3) val key: String? = null,
  @Property(1000) val modifierEvent: ((kotlin.Int) -> Unit)? = null,
  @Children(1) val content: () -> Unit,
)

/** `Snackbar(snackbarData, …)`: Material's look of a message. A null colour or shape is Compose's default. */
// 4: Snackbar.kt Snackbar: Surface shadow + clip; dismiss IconButton clip (IconButton.kt); Icon's tooling graphicsLayer, counted always (Icon.kt)
@DrawingLayers(4)
@Widget(513)
public data class ExtraSnackbar(
  @Property(1) val message: String,
  @Property(2) val actionLabel: String?,
  @Property(3) val withDismissAction: Boolean,
  @Property(4) val actionOnNewLine: Boolean = false,
  @Property(5) val shape: dev.keliver.compose.ui.graphics.Shape? = null,
  @Property(6) val containerColor: dev.keliver.compose.ui.graphics.Color? = null,
  @Property(7) val contentColor: dev.keliver.compose.ui.graphics.Color? = null,
  @Property(8) val actionColor: dev.keliver.compose.ui.graphics.Color? = null,
  @Property(9) val actionContentColor: dev.keliver.compose.ui.graphics.Color? = null,
  @Property(10) val dismissActionContentColor: dev.keliver.compose.ui.graphics.Color? = null,
  @Property(11) val onAction: () -> Unit,
  @Property(12) val onDismiss: () -> Unit,
  @Property(1000) val modifierEvent: ((kotlin.Int) -> Unit)? = null,
)
