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
package dev.keliver.schema

import kotlin.annotation.AnnotationRetention.RUNTIME
import kotlin.annotation.AnnotationTarget.CLASS
import kotlin.annotation.AnnotationTarget.PROPERTY

// The frame rules: what the host may store of a screen's first frame and draw again at the next cold
// start before the guest has run (NF5 (A), docs/SHOW_BEFORE_COMPUTE.md 2.4). The host records the
// marked subtree of a screen at its `ready` edge and folds it into a snapshot; codegen turns these
// annotations into the schema's generated `<Schema>FrameRules`, which the fold and the recorder read.
//
// Nothing is replayable by default. A subtree with a widget or modifier that is not [Replayable] is
// never recorded, so an unannotated schema fails closed: its screens get no stored frame.
//
// The two content levels a screen chooses (`FrameContent`, docs/SHOW_BEFORE_COMPUTE.md 2.2):
// - `Whole` keeps every value, except [NeverCached] ones (and subtrees the guest marks `notCached()`).
// - `Shell` also replaces every text value with a placeholder (and writes every [Url] as null): every
//   property whose type is or contains a String, except [StyleToken] ones (and texts the guest marks `cached()`).
//   `Shell` removes strings only: the structure and every non-text value remain. Codegen therefore
//   lists every replayable widget and modifier, and every non-String value of one that is neither
//   [NotData], [NeverCached] nor [BlocksFrameWhenTrue] (`<Schema>FrameRules.review.txt`, keyed by
//   name), so each one is a reviewed choice.
//
// A property carries at most one of [NeverCached], [BlocksFrameWhenTrue], [StyleToken] and [NotData].

/**
 * The [Widget] or [Modifier] may be replayed from a stored frame: the host may store it and draw it
 * again, inert, before the guest runs. A subtree that contains a widget or modifier without it is
 * never recorded (the recorder reports `notReplayable:<name>`).
 *
 * Leave it off anything whose replay would show something the live screen would not show at that
 * moment: a dialog, sheet, popup or snackbar (it opens a window the frame cannot make inert), a
 * text field (its value is live input), a skeleton or loading placeholder (a stored loading state),
 * and an animation that a first composition would not snap to its end state.
 *
 * ```
 * @Replayable
 * @Widget(1)
 * data class Text(
 *   @Property(1) val text: String,
 * )
 * ```
 */
@Retention(RUNTIME)
@Target(CLASS)
public annotation class Replayable

/**
 * The [Widget] has a recorded position (a scroller, a drawer, a picker, a snackbar host), or the
 * [Modifier] gives the node it is applied to one (a scroll modifier). A frame is recorded only
 * while every such node in the recorded subtree is at its origin (its first item at offset 0, or
 * offset 0, or its first page, or closed, or with no preset value), as its host widget reports
 * through `FrameOrigin`. A node marked here whose host widget does not report its origin blocks
 * the recording (fail closed), so a position cannot be recorded moved by mistake.
 */
@Retention(RUNTIME)
@Target(CLASS)
public annotation class AtOrigin

/**
 * Only on a [Modifier] with exactly one `Int` property, the guest's handle for a callback the host runs and answers on
 * its own (`onSizeChanged`, `onGloballyPositioned`, `onPlaced`, `onFirstVisible`, `onVisibilityChanged`): the host reports
 * a measurement to the guest, which the user did not cause. An event on the node's modifier channel that carries this
 * handle (or one of the payload words before it) is not input to a recording, as a [Report] event is not. A handle of any
 * other modifier on the node (a click) still is. Emitted as `reportModifierHandles`.
 */
@Retention(RUNTIME)
@Target(CLASS)
public annotation class HostReport

/**
 * The property's value is never stored, at either content level: the fold leaves it out, so a
 * replayed widget draws with the property's default. Use it for a value that must not reach the disk
 * (a secret, an input's current value) or that is wrong to draw again (a one-shot request).
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class NeverCached

/**
 * Only on a non-null `Boolean` property: while it is true, nothing is recorded (the recorder reports
 * `refreshing`). Use it for a transient state the stored frame must never show, such as a
 * pull-to-refresh in progress. A recorded value is therefore always `false`, so the property needs no
 * other classification.
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class BlocksFrameWhenTrue

/**
 * Only on a nullable host-state handle (a `RemoteObjectWire?`, such as a top bar's `scrollBehavior`): while the
 * handle is present, nothing is recorded (the recorder reports `refreshing`), because a handle names a state the host
 * creates and the guest drives (commands, reports) and a replayed frame has no guest. Absent, the widget is a plain
 * one and replays: this is the common case. A recorded value is therefore always absent, so the property needs no
 * other classification. A non-null handle has no such case: its member stays off `@Replayable` until it has a hook of
 * its own.
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class BlocksFrameWhenPresent

/**
 * The property's strings name a style or an asset from a fixed set (an icon's name, a font family,
 * a shape or an arrangement written as a code), not text, so `Shell` keeps the value as it is. Only
 * on a property whose type is or contains a String.
 *
 * The parser checks the other direction only: on a type it cannot see into (an abstract class or an
 * interface such as `Painter` or `Shape`) the annotation always passes, and `Shell` keeps whatever the
 * type's codec writes. The mirror's author owns that its codec writes style, never text or a URL.
 *
 * Like every non-text value, a style token can still say something about the data (a status icon
 * chosen by the guest); a screen where that is sensitive keeps that part under `notCached()`.
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class StyleToken

/**
 * Only on a nullable `String` property: its value is a URL (an image's model). `Shell` writes it as
 * null instead of a placeholder (the widget then draws its placeholder; nothing is left out, because a
 * generated widget leaves a left-out required parameter unset and draws nothing). `Whole` keeps it.
 * Emitted as `urlWidgetProperties` / `urlModifierProperties`. A URL property carries no other
 * frame-rule annotation.
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class Url

/**
 * Only on a `String`, `Int` or `Long` property (nullable or not): the value is a lazy item's key. Both
 * content levels replace it by the node's position among the children kept, in the key's own kind, so
 * no key that names a record reaches the disk. Emitted as `positionKeyWidgetProperties` /
 * `positionKeyModifierProperties`. A key carries no other frame-rule annotation.
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class PositionKey

/**
 * Only on a property whose value is structured (an object, a list of objects): the paths of the
 * strings in it that are text. `Shell` replaces and counts only those; every other string in the
 * value (an enum's name, a code) stays. Without it, every string in the value is text.
 *
 * A path is the serialized names, joined by `.`; `[]` stands for every element of a list (or every
 * value of an object): `@TextPaths("title", "items.[].label")`. The property carries no other
 * frame-rule annotation. Emitted as `textPathWidgetProperties` / `textPathModifierProperties`.
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class TextPaths(vararg val paths: String)

/**
 * The property is layout or style, not data (a size, a padding, an alignment, a colour constant, a
 * flag that changes how a value is drawn), so it is not on the review list of the values `Shell`
 * keeps. Only on a property whose type does not contain a String: one that does is either text
 * (replaced in `Shell`) or a [StyleToken].
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class NotData

/**
 * Only on an event (a function-typed [Property]): the host widget sends it on its own, to tell the
 * guest about its state (a lazy list's visible window, a slot's measured padding or constraints, a
 * remote object's state), and not because the user did anything. A recording does not count it as
 * input (docs/SHOW_BEFORE_COMPUTE.md 2.3, condition 4), so a screen with a lazy list can be recorded.
 * Emitted as `reportEvents`. Leave it off every event a user's touch, key, text or accessibility
 * action can cause: such an event that is listed here would let a frame be stored after the user
 * changed the screen.
 */
@Retention(RUNTIME)
@Target(PROPERTY)
public annotation class Report
