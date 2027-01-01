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
package dev.keliver.compose.generator

/**
 * The Compose value types with a hand-written mirror and codec (docs/COMPOSE_GENERATOR_DESIGN.md §6).
 * Every other type is unmappable: a parameter of that type with a default is left out of the stub
 * (and kept in an ERROR overload); a required one makes the whole declaration an error stub.
 */
object TypeMap {
  private val mirrored = setOf(
    "androidx.compose.ui.unit.Dp",
    "androidx.compose.ui.unit.TextUnit",
    "androidx.compose.ui.graphics.Color",
    "androidx.compose.ui.graphics.Shape",
    "androidx.compose.ui.graphics.Brush",
    "androidx.compose.ui.graphics.FilterQuality",
    "androidx.compose.ui.text.TextStyle",
    "androidx.compose.ui.text.font.FontWeight",
    "androidx.compose.ui.text.font.FontStyle",
    "androidx.compose.ui.text.font.FontFamily",
    "androidx.compose.ui.text.style.TextAlign",
    "androidx.compose.ui.text.style.TextOverflow",
    "androidx.compose.ui.text.style.TextDecoration",
    "androidx.compose.ui.Alignment",
    "androidx.compose.ui.Alignment.Horizontal",
    "androidx.compose.ui.Alignment.Vertical",
    "androidx.compose.foundation.layout.Arrangement.Horizontal",
    "androidx.compose.foundation.layout.Arrangement.Vertical",
    "androidx.compose.foundation.layout.PaddingValues",
    "androidx.compose.foundation.ScrollState",
    "androidx.compose.ui.layout.ContentScale",
    "androidx.compose.ui.graphics.vector.ImageVector",
    "androidx.compose.ui.semantics.Role",
    // MS4-12: width(IntrinsicSize.Max) and its siblings.
    "androidx.compose.foundation.layout.IntrinsicSize",
    // MS4-12: triStateToggleable's state, mirrored with Compose's `ToggleableState(Boolean)` factory.
    "androidx.compose.ui.state.ToggleableState",
    // Gate B, part a.
    "androidx.compose.foundation.BorderStroke",
    "androidx.compose.foundation.lazy.LazyListState",
    "androidx.compose.ui.graphics.painter.Painter",
    "androidx.compose.ui.graphics.ColorFilter",
    // Gate B-e: enter and exit transitions (AnimatedVisibility), sent as the parts they were built from.
    "androidx.compose.animation.EnterTransition",
    "androidx.compose.animation.ExitTransition",
    // MS4-38: how a grid splits its cross axis, and a pager's page size (the host measures; the guest names the rule).
    "androidx.compose.foundation.lazy.grid.GridCells",
    "androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells",
    "androidx.compose.foundation.pager.PageSize",
    // MS4-17d: a `TextFieldState` field's line limits (single line, or between a minimum and a maximum).
    "androidx.compose.foundation.text.input.TextFieldLineLimits",
    // Dialog and Popup: how a window is dismissed and how wide it may be, and a popup's offset.
    "androidx.compose.ui.window.DialogProperties",
    "androidx.compose.ui.window.PopupProperties",
    "androidx.compose.ui.unit.IntOffset",
    // §58: a modal sheet's dismissal, and a menu's distance from its anchor.
    "androidx.compose.material3.ModalBottomSheetProperties",
    "androidx.compose.ui.unit.DpOffset",
  )

  /** `TooltipBox`'s state: the renderer passes one that opens no tooltip while its screen is not shown (`rememberWindowTooltipState`). */
  const val TOOLTIP_STATE = "androidx.compose.material3.TooltipState"

  /**
   * Generic Compose types sent as one non-generic wire class (Gate B-e): the guest writes Compose's
   * type with its arguments (`FiniteAnimationSpec<IntSize>`), the stub sends `.wire`, and the host
   * rebuilds the real value for the parameter's type arguments (`toCompose<IntSize>()`).
   */
  val generic: Map<String, String> = mapOf(
    "androidx.compose.animation.core.FiniteAnimationSpec" to "dev.keliver.compose.animation.core.AnimationSpecWire",
    "androidx.compose.animation.core.AnimationSpec" to "dev.keliver.compose.animation.core.AnimationSpecWire",
  )
  private val primitives = setOf("kotlin.String", "kotlin.Boolean", "kotlin.Int", "kotlin.Float", "kotlin.Long", "kotlin.Double", "kotlin.Char")

  /** Types only a `*Defaults` factory makes (`ButtonColors`): generated `DefaultsValue` classes. */
  val opaque: MutableSet<String> = sortedSetOf()

  /** Host-owned state (design §10): the guest's object is a handle, always sent (never "the default"). */
  val hostState: Set<String> = setOf("androidx.compose.foundation.ScrollState", "androidx.compose.foundation.lazy.LazyListState")

  /**
   * A mutable guest handle travels as the immutable value its `wire` property reads (so reading it
   * subscribes the stub to new commands, and a new command re-sends the property).
   */
  val wireValue: Map<String, String> = mapOf(
    "androidx.compose.foundation.lazy.LazyListState" to "dev.keliver.compose.foundation.lazy.LazyListStateWire",
    // MS4-15: the scroll modifier carries the guest's `scrollTo`/`animateScrollTo` commands in the property.
    "androidx.compose.foundation.ScrollState" to "dev.keliver.compose.foundation.ScrollStateWire",
  )

  /**
   * [wireValue] types the editor's canvas still reads from the document through the mirror's own codec
   * (their value is the initial position: `verticalScroll(rememberScrollState(120))`), instead of the stub's default.
   */
  val editorReadable: Set<String> = setOf("androidx.compose.foundation.ScrollState")

  /**
   * MS4-20c (§36.2): a modifier's parameter that is nullable with a non-null default and whose wire class is a [generic] one
   * (`animateItem`'s three specs). A modifier's serializer cannot carry a nullable property, so the property is non-null and
   * says "explicitly null" with the wire class's own marker (`AnimationSpecWire.ExplicitNull`), beside the `…IsDefault` flag.
   */
  fun modifierExplicitNull(decl: DeclInfo, p: ParamInfo): Boolean =
    decl.kind != DeclKind.WIDGET && p.type.nullable && p.type.fq in generic && p.hasDefault && p.defaultText != "null" && p.defaultText != null

  /** Types whose wire form can say "explicitly null" (design §5's wrap). */
  fun hasExplicitNull(t: TypeRef): Boolean = t.fq == BORDER_STROKE || t.fq == PAINTER || t.fq in opaque

  /**
   * MS4-08 (design §5, case 3): the guest's stand-ins for a nullable parameter's default it cannot write (`FilterChip(border)`,
   * `DatePicker(title)`): [splitHostOnlyDefaults] makes them the guest's defaults.
   */
  const val BORDER_STROKE = "androidx.compose.foundation.BorderStroke"
  const val BORDER_STROKE_DEFAULT = "dev.keliver.compose.foundation.HostDefaultBorderStroke"
  const val SLOT_DEFAULT = "dev.keliver.compose.wire.HostDefaultSlot"
  const val PAINTER = "androidx.compose.ui.graphics.painter.Painter"

  /**
   * §46: Compose's `WindowInsets`. A widget parameter of it with a default (`ScaffoldDefaults.contentWindowInsets`, a composable the
   * guest cannot write) is sent as null for "the host's own default", whose guest-side value is [WINDOW_INSETS_DEFAULT].
   */
  const val WINDOW_INSETS = "androidx.compose.foundation.layout.WindowInsets"
  const val WINDOW_INSETS_DEFAULT = "dev.keliver.compose.foundation.layout.HostDefaultWindowInsets"
  const val WINDOW_INSETS_LAMBDA_DEFAULT = "dev.keliver.compose.foundation.layout.HostDefaultWindowInsetsLambda"

  /**
   * §46: `ModalBottomSheet`'s `contentWindowInsets: @Composable () -> WindowInsets`. The guest evaluates the lambda in composition and sends
   * the description it returns (it only describes, so it is safe to run there); the host hands Compose a lambda that resolves it.
   */
  fun isInsetsLambda(t: TypeRef): Boolean =
    t.isFunction && t.composable && !t.suspend && t.receiver == null && t.functionParams.isEmpty() && t.functionReturn?.fq == WINDOW_INSETS

  /** Compose's `model: Any?` (Coil): a URL string on the wire. */
  const val IMAGE_MODEL = "kotlin.Any"

  const val LAZY_LIST_SCOPE = "androidx.compose.foundation.lazy.LazyListScope"
  const val LAZY_GRID_SCOPE = "androidx.compose.foundation.lazy.grid.LazyGridScope"
  const val LAZY_STAGGERED_GRID_SCOPE = "androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope"

  /** A pager's `pageContent` (`@Composable PagerScope.(page: Int) -> Unit`): windowed as a lazy list's items are (MS4-38). */
  const val PAGER_SCOPE = "androidx.compose.foundation.pager.PagerScope"

  /**
   * The scoped modifiers applied at their place in the guest's chain (not first, as the parent's other scoped modifiers
   * are), on the nearest enclosing slot scope of that type (MS4-50b, design §35), as `<owner>.<name>`: the carousel's
   * `maskClip` and `maskBorder` draw and a list item's `fillParentMax*` measure, so `padding(8.dp).maskClip(s)` and
   * `maskClip(s).padding(8.dp)` differ. The others (`weight`, `align`, `alignBy`, `matchParentSize`, `animateItem`) only
   * give the parent data, which Compose reads the same from any place (`ModifierPlacesTest`).
   */
  private val inPlaceModifiers: Set<String> = setOf(
    "CarouselItemScope.maskClip",
    "CarouselItemScope.maskBorder",
    "LazyItemScope.fillParentMaxSize",
    "LazyItemScope.fillParentMaxWidth",
    "LazyItemScope.fillParentMaxHeight",
  )

  fun isInPlace(decl: DeclInfo): Boolean = decl.kind == DeclKind.SCOPED_MODIFIER && "${decl.owner}.${decl.name}" in inPlaceModifiers

  /** A carousel's `content` (`@Composable CarouselItemScope.(itemIndex: Int) -> Unit`): windowed as a pager's pages are (MS4-50b). */
  const val CAROUSEL_SCOPE = "androidx.compose.material3.carousel.CarouselItemScope"

  /**
   * The windowed contents (design §16; grids and pagers MS4-38): each scope with the guest's window
   * factory a generated stub calls, and the host state the window follows (the widget's `state`).
   */
  val lazyScopes: Map<String, LazyScope> = listOf(
    LazyScope(LAZY_LIST_SCOPE, "dev.keliver.compose.foundation.lazy.rememberLazyWindow", "androidx.compose.foundation.lazy.LazyListState", sticky = true),
    LazyScope(
      LAZY_GRID_SCOPE,
      "dev.keliver.compose.foundation.lazy.grid.rememberLazyGridWindow",
      "androidx.compose.foundation.lazy.grid.LazyGridState",
      sticky = true,
      spans = true,
      cells = "androidx.compose.foundation.lazy.grid.GridCells",
    ),
    LazyScope(
      LAZY_STAGGERED_GRID_SCOPE,
      "dev.keliver.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridWindow",
      "androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState",
      spans = true,
    ),
    LazyScope(PAGER_SCOPE, "dev.keliver.compose.foundation.pager.rememberPagerWindow", "androidx.compose.foundation.pager.PagerState"),
    LazyScope(CAROUSEL_SCOPE, "dev.keliver.compose.material3.carousel.rememberCarouselWindow", "androidx.compose.material3.carousel.CarouselState"),
  ).associateBy { it.scope }

  /**
   * MS4-17d (design §30): types a widget takes as its own parameter that cross as G1 call records
   * (`KeyboardOptions`, `VisualTransformation`): the guest's value is the values module's mirror (named in the
   * widget API by `GeneratedCallAliases.kt`), the wire is its record ([CALL_RECORD_WIRE]), and the host's
   * renderer replays it into the widget call. The config's `callRecordTypes`; reset by every run.
   */
  val callRecord: MutableSet<String> = sortedSetOf()
  const val CALL_RECORD_WIRE = "dev.keliver.compose.wire.CallRecordWire"

  /** An app's own one runs in the guest and its results cross ([transformationParam], design §59). */
  const val VISUAL_TRANSFORMATION = "androidx.compose.ui.text.input.VisualTransformation"
  const val TRANSFORMED_TEXT_WIRE = "dev.keliver.compose.wire.TransformedTextWire"

  /**
   * MS4-17d (design §30): a text field's IME-action handlers, guest code that cannot ride in a record. The widget's
   * parameter binds them (the guest's binder, here) and sends [ACTION_BINDING_WIRE] (which actions have a handler,
   * and the default actions the handlers asked for); the host's action comes back as the widget's event
   * (`<name>Event`, the lock's synthetic `<name>.event`) carrying the action's code, and the host's factory
   * (the value) makes Compose's `KeyboardActions` or `KeyboardActionHandler` that sends it.
   */
  val actionBinding: Map<String, Pair<String, String>> = mapOf(
    "androidx.compose.foundation.text.KeyboardActions" to
      ("dev.keliver.compose.internal.rememberKeyboardActionsBinding" to "rememberHostKeyboardActions"),
    "androidx.compose.foundation.text.input.KeyboardActionHandler" to
      ("dev.keliver.compose.internal.rememberKeyboardActionHandlerBinding" to "rememberHostKeyboardActionHandler"),
    // MS4-49 (design §38): an `AnnotatedString` whose links' listeners stay in the guest; a link's tap comes back as the event.
    ANNOTATED_STRING to
      ("dev.keliver.compose.internal.rememberAnnotatedStringBinding" to "rememberHostAnnotatedString"),
  )
  const val ANNOTATED_STRING = "androidx.compose.ui.text.AnnotatedString"
  const val ACTION_BINDING_WIRE = "dev.keliver.compose.wire.KeyboardActionsWire"
  const val ANNOTATED_STRING_WIRE = "dev.keliver.compose.wire.AnnotatedStringWire"

  /** The wire class a binding's parameter crosses as. */
  fun bindingWire(fq: String): String = if (fq == ANNOTATED_STRING) ANNOTATED_STRING_WIRE else ACTION_BINDING_WIRE

  /**
   * MS4-51b (design §37), its own emitter class: per-frame value lambdas (K12) the binding serves, by canonical shape. The
   * guest's stub sends the lambda's probed form ([PER_FRAME_WIRE], from [PerFrameBinding.probe] in keliver-compose-values)
   * and the host's renderer passes Compose a lambda that evaluates it each frame ([PerFrameBinding.host], core-composeui's
   * PerFrame.kt). Only for a group that sets `perFrameBindings` ([perFrameEnabled], reset by every run); elsewhere the
   * shapes stay K12 error stubs.
   */
  class PerFrameBinding(val probe: String, val host: String)

  val perFrame: Map<String, PerFrameBinding> = mapOf(
    "()->kotlin.Float" to PerFrameBinding("dev.keliver.compose.perframe.perFrameFloat", "rememberHostPerFrameFloat"),
    "androidx.compose.ui.unit.Density.()->androidx.compose.ui.unit.IntOffset" to
      PerFrameBinding("dev.keliver.compose.perframe.perFrameIntOffset", "rememberHostPerFrameIntOffset"),
  )
  const val PER_FRAME_WIRE = "dev.keliver.compose.wire.PerFrameForm"
  var perFrameEnabled: Boolean = false

  /** §46: the group mirrors `WindowInsets` (the config's `windowInsets`; reset by every run). */
  var windowInsetsEnabled: Boolean = false

  /** The binding of a per-frame lambda parameter of type [t], or null (not bound: the K12 error stub stays). */
  fun perFrameOf(t: TypeRef): PerFrameBinding? =
    if (perFrameEnabled && t.isFunction && !t.composable && !t.suspend && !t.nullable) perFrame[t.canonical()] else null

  /**
   * MS4-17c (design §30): a `ClosedFloatingPointRange<Float>` crosses as [FLOAT_RANGE_WIRE] (`[start, endInclusive]`).
   * The guest's value is Kotlin's own range (`0f..100f` compiles unchanged); the host rebuilds it with `toRange()`.
   */
  fun isFloatRange(t: TypeRef): Boolean = t.fq == FLOAT_RANGE && t.args.size == 1 && t.args[0].fq == "kotlin.Float" && !t.args[0].nullable
  const val FLOAT_RANGE = "kotlin.ranges.ClosedFloatingPointRange"
  const val FLOAT_RANGE_WIRE = "dev.keliver.compose.wire.FloatRangeWire"

  /**
   * U76 (design §45.2): a `TextFieldValue` (text, selection, composition) crosses as [TEXT_FIELD_VALUE_WIRE] in both directions: the
   * `value` property and the `onValueChange` argument. The guest holds its own class (core-compose); the host rebuilds Compose's with
   * `toCompose()` and reports with `toWire()`.
   */
  const val TEXT_FIELD_VALUE = "androidx.compose.ui.text.input.TextFieldValue"
  const val TEXT_FIELD_VALUE_WIRE = "dev.keliver.compose.wire.TextFieldValueWire"
  fun isTextFieldValue(t: TypeRef): Boolean = t.fq == TEXT_FIELD_VALUE && t.args.isEmpty()

  /**
   * Design §46: a click's `indication`. It crosses as one string: "" for `null` (no ripple), `theme` for `LocalIndication.current`,
   * else the recorded `ripple(…)` call, which the host makes with its own theme colours.
   */
  const val INDICATION = "androidx.compose.foundation.Indication"
  const val INTERACTION_SOURCE = "androidx.compose.foundation.interaction.MutableInteractionSource"

  fun isMapped(t: TypeRef): Boolean = !t.isFunction &&
    (
      // §46: window insets are DESCRIBED by the guest and resolved by the host's own Compose (named insets, fixed values, only/union/add/exclude).
      (t.args.isEmpty() && (t.fq in mirrored || (windowInsetsEnabled && t.fq == WINDOW_INSETS) || t.fq in primitives || t.fq == IMAGE_MODEL || t.fq in opaque || t.fq in callRecord || t.fq in actionBinding)) ||
        (t.fq in generic && t.args.all { isMapped(it) || it.fq in genericArgs }) ||
        t.fq == INDICATION ||
        isFloatRange(t) || isTextFieldValue(t)
      )
  fun isPrimitive(t: TypeRef): Boolean = t.fq in primitives

  /**
   * MS4-09 (K11), the reverse decoder: Compose values a host passes to a guest's event (`onSizeChanged`'s
   * `IntSize`), each with the host's expression making the guest's mirror from the Compose value `a`. The
   * mirror is a serializable class the guest decodes. Hand codecs for mirrors the guest only ever
   * receives (an argument, never a parameter); more arrive with the types' own PRs (MS4-44). A modifier's
   * event sends its value as payload words instead ([hostWords], MS4-46).
   */
  val reverse: Map<String, String> = mapOf(
    "androidx.compose.ui.unit.Dp" to "a.toGuest()",
    "androidx.compose.ui.unit.IntSize" to "a.toGuest()",
    "androidx.compose.ui.unit.IntOffset" to "a.toGuest()",
    "androidx.compose.ui.graphics.Color" to "a.toGuest()",
  )

  /** MS4-18 remainder (§32): the config's `eventEnums`, which an event carries by the entry's name. Reset by every run. */
  val eventEnums: MutableSet<String> = sortedSetOf()

  /**
   * §50: the config's `eventValues`: a library's value that an event carries (`AsyncImagePainter.State.Success`) → the class of
   * keliver-compose-values that carries what a guest can use of it. Written by hand beside the generated files: the host's
   * `rememberReports(model, request).send(value, event)` in the group's host package; in its mirror package the guest's own copy of
   * the type, `rememberRequest(model)`, and `<wire>.toEventValue<T>(request): T?` (null, and no call, for a value that is not a `T` or
   * is of an earlier request, [requestParam]). Reset by every run.
   */
  val eventValues: MutableMap<String, String> = sortedMapOf()

  /** An event argument the host can send: a primitive, a value with a reverse decoder, or a configured enum or value. */
  fun isEventArg(t: TypeRef): Boolean = !t.nullable &&
    !t.isFunction &&
    (isFloatRange(t) || isTextFieldValue(t) || (t.args.isEmpty() && (isPrimitive(t) || t.fq in reverse || t.fq in eventEnums || t.fq in eventValues)))

  /** Whether an event with this argument sends its value through the host's expression ([reverseExpr]) rather than as it is. */
  fun isReversed(t: TypeRef): Boolean = t.fq in reverse || t.fq in eventEnums || t.fq in eventValues || isFloatRange(t) || isTextFieldValue(t)

  /** The host's expression making the wire value from the Compose value `a`: the guest's mirror, or an enum's entry name. */
  fun reverseExpr(fq: String): String = reverse[fq] ?: if (fq in eventEnums) {
    "a.name"
  } else if (fq == TEXT_FIELD_VALUE || fq in eventValues) {
    "a.toWire()"
  } else if (fq == FLOAT_RANGE) {
    "$FLOAT_RANGE_WIRE(a.start, a.endInclusive)"
  } else {
    error("$fq has no reverse decoder")
  }

  /**
   * MS4-46 (K11), a modifier's event with a host value (`onSizeChanged`, `onGloballyPositioned`,
   * `onVisibilityChanged`): the value travels as payload words on the widget's modifier-event channel
   * before the handle (as G3's size reports do), so no widget carries another property. Each type
   * names its guest decoder in `dev.keliver.compose.internal.HostWords`; the host's encoder is
   * `HostWords.of(a)` in the host module.
   */
  val hostWords: Map<String, String> = mapOf(
    "kotlin.Boolean" to "boolean",
    "androidx.compose.ui.unit.IntSize" to "intSize",
    "androidx.compose.ui.layout.LayoutCoordinates" to "layoutCoordinates",
  )

  /** A modifier event's argument that crosses as payload words. */
  fun isWordsArg(t: TypeRef): Boolean = !t.nullable && !t.isFunction && t.args.isEmpty() && t.fq in hostWords

  /** The type an event argument has on the wire: the primitive, or the guest's mirror. */
  fun eventWireType(t: TypeRef): String = if (isPrimitive(t)) {
    t.fq
  } else if (isTextFieldValue(t)) {
    TEXT_FIELD_VALUE_WIRE
  } else if (isFloatRange(t)) {
    FLOAT_RANGE_WIRE
  } else if (t.fq in eventEnums) {
    "kotlin.String"
  } else {
    eventValues[t.fq] ?: mirrorFq(t.fq)
  }

  /**
   * Design §51 ("Places"): the mirrors whose value may be, or hold, `LocalContentColor.current`, `LocalTextStyle.current` or a `*Defaults`
   * colour or shape, which mean something else where another content colour, text style or theme is. Each has `isPlaced`, `at` and
   * `atThisPlace` in `Place.kt`. [isPlacedDefaults] are the other ones.
   */
  val placed: Set<String> = setOf(
    "androidx.compose.ui.graphics.Color",
    "androidx.compose.ui.graphics.Shape",
    "androidx.compose.ui.graphics.Brush",
    "androidx.compose.ui.graphics.ColorFilter",
    "androidx.compose.ui.graphics.painter.Painter",
    "androidx.compose.ui.text.TextStyle",
    "androidx.compose.foundation.BorderStroke",
    INDICATION,
  )

  /** The factory-made types that hold colours: `ButtonColors`. An elevation, a formatter or a position provider reads no theme. */
  fun isPlacedDefaults(t: TypeRef): Boolean = t.fq in opaque && t.fq.endsWith("Colors")

  /** Type arguments a generic wire type may carry that are not themselves sent (`IntSize`). */
  private val genericArgs = setOf("androidx.compose.ui.unit.IntSize", "androidx.compose.ui.unit.IntOffset", "androidx.compose.ui.unit.Dp", "kotlin.Float")

  /** The value a stub sends for a parameter of this type: `.wire` for a handle or a generic type. */
  fun sendExpr(t: TypeRef, name: String): String = if (isInsetsLambda(t)) {
    "$name()"
  } else {
    when (t.fq) {
      INDICATION -> "dev.keliver.compose.foundation.indicationWire($name)"
      in wireValue, in generic -> "$name.wire"
      // MS4-17d: a call record travels as the record the guest's mirror holds.
      in callRecord -> "dev.keliver.compose.internal.callRecordWire($name)"
      FLOAT_RANGE -> "dev.keliver.compose.wire.floatRangeWire($name)"
      TEXT_FIELD_VALUE -> "dev.keliver.compose.ui.text.input.textFieldValueToWire($name)"
      else -> name
    }
  }

  /**
   * MS4-43 (G2, M1): the host-owned state classes the group exposes as remote objects (its
   * `remoteObjects`). A widget parameter of one of them is bound to its widget: the guest sends the
   * proxy's [REMOTE_WIRE] as the property and takes the host's [REMOTE_REPORT] as the event
   * (`<name>Report`, the lock's synthetic `<name>.report`), and the host's renderer draws with the
   * real state the guest's commands run on. Reset by every run of the generator.
   */
  val remoteState: MutableSet<String> = sortedSetOf()

  /** The members of [remoteState] whose host side is hand-written (MS4-17: `TextFieldState`). Reset by every run. */
  val handWrittenRemote: MutableSet<String> = sortedSetOf()

  /** The members of [remoteState] that only hold other states (config `stateHolders`, design §58), by class. Reset by every run. */
  val stateHolders: MutableMap<String, StateHolder> = sortedMapOf()

  /** `<declaration spec>#<parameter>` the config leaves out of the guest's function (Plan.kt's `dropParams`). Reset by every run. */
  val droppedParams: MutableSet<String> = sortedSetOf()

  /**
   * Design §46: `<declaration spec>#<parameter>` to the host expression the renderer passes for a parameter that stays in the guest's
   * signature but is not on the wire ([ParamKind.CONST]): `interactionSource` (the host makes its own) and `indication` (always null: no ripple).
   * Reset by every run.
   */
  val hostConstants: MutableMap<String, String> = sortedMapOf()

  /** `<declaration spec>#<parameter>` that travels inside the widget's text style ([ParamKind.CARRIED], design §61). Reset by every run. */
  val carriedParams: MutableSet<String> = sortedSetOf()

  /**
   * Design §46: the group renders `ExtraInteraction`, so a guest `interactionSource` is accepted: on a click or focus modifier (its
   * [hostConstants] entry) and on every widget that takes a `modifier` and defaults the parameter. Reset by every run.
   */
  var reportsInteraction: Boolean = false

  /** A widget's `interactionSource` the guest passes on: not on the widget's wire, the chain carries it. */
  fun isWidgetInteractionSource(decl: DeclInfo, p: ParamInfo): Boolean =
    reportsInteraction && decl.kind == DeclKind.WIDGET && p.name == "interactionSource" && p.type.fq == INTERACTION_SOURCE &&
      p.hasDefault && decl.params.any { it.name == "modifier" }

  private val nullableModifierTypes = setOf("kotlin.String", "androidx.compose.ui.semantics.Role")

  /** The wire value a [modifierNullableNull] parameter sends while `…IsDefault` is true (never read: Compose's `null` applies). */
  fun nullableModifierDefault(t: TypeRef): String = if (t.fq == "kotlin.String") "\"\"" else "dev.keliver.compose.ui.semantics.Role.Button"

  /**
   * Design §46: a modifier's `String?` or `Role?` parameter whose Compose default is `null` (`onClickLabel`, `role`). Redwood's modifier
   * serializers cannot take a nullable property, so it crosses as a non-null value (with a default, for a bundle built before it) and
   * `<name>IsDefault` (true: Compose's `null`), as an expression default does.
   */
  fun modifierNullableNull(decl: DeclInfo, p: ParamInfo): Boolean =
    decl.kind != DeclKind.WIDGET && p.type.nullable && p.hasDefault && p.defaultText == "null" && p.type.fq in nullableModifierTypes && p.type.args.isEmpty()

  /**
   * The declarations of the config's `reconcileStringValue`, each with its text's parameter (`value`; a search field's `query`): they carry
   * `<parameter>.answered` (the guest's acknowledgement). Reset by every run.
   */
  val reconciled: MutableMap<String, String> = sortedMapOf()

  /** The text parameter of a `reconcileStringValue` entry: `value` with its `onValueChange`, or `query` with its `onQueryChange`; null for neither. */
  fun reconciledParam(spec: String): String? {
    val names = spec.substringAfter('(').removeSuffix(")").split(',').map { it.substringBefore(':') }
    return listOf("value", "query").firstOrNull { it in names && changeEvent(it) in names }
  }

  /** The event that carries a reconciled [param]'s change: `onValueChange`. */
  fun changeEvent(param: String): String = "on${param.replaceFirstChar { it.uppercase() }}Change"

  /**
   * §57.1: the controls whose `onValueChange` carries the whole value while a finger moves, so that a guest that is behind needs the newest
   * only. Named one by one, on purpose: what a handler makes of each value in between (a stepper counts them) is the control's to say.
   */
  private val slidingControls = setOf("androidx.compose.material3.Slider", "androidx.compose.material3.RangeSlider")

  fun newestIsEnough(spec: String, event: String): Boolean = event == "onValueChange" && spec.substringBefore('(') in slidingControls
  const val REMOTE_WIRE = "dev.keliver.compose.remote.RemoteObjectWire"
  const val REMOTE_REPORT = "dev.keliver.compose.remote.RemoteReport"

  /** The type as the guest and the schema write it. */
  fun wireType(t: TypeRef, nullable: Boolean): String = if (perFrameOf(t) != null) {
    PER_FRAME_WIRE
  } else if (isInsetsLambda(t)) {
    mirrorFq(WINDOW_INSETS) + "?"
  } else {
    when (t.fq) {
      IMAGE_MODEL -> "kotlin.String?"
      in remoteState -> REMOTE_WIRE + if (nullable) "?" else ""
      in callRecord -> CALL_RECORD_WIRE + if (nullable) "?" else ""
      in actionBinding -> "${bindingWire(t.fq)}?"
      FLOAT_RANGE -> FLOAT_RANGE_WIRE + if (nullable) "?" else ""
      TEXT_FIELD_VALUE -> TEXT_FIELD_VALUE_WIRE + if (nullable) "?" else ""
      // Never nullable: "" is Compose's null.
      INDICATION -> "kotlin.String"
      else -> (wireValue[t.fq] ?: generic[t.fq] ?: mirrorFq(t.fq)) + if (nullable) "?" else ""
    }
  }

  /**
   * Mirrors written by hand in keliver-compose-values that never travel alone: no placeholder for them. `Density` (MS4-51b) is
   * the receiver of a per-frame `offset { … }` lambda, an interface with no members yet (§37). `SelectableDates` and `DisplayMode`
   * are arguments of the date pickers' hand-written factories.
   */
  val handWritten: Set<String> = setOf(
    "androidx.compose.ui.unit.IntSize",
    "androidx.compose.ui.unit.IntOffset",
    "androidx.compose.ui.unit.Density",
    "androidx.compose.material3.SelectableDates",
    "androidx.compose.material3.DisplayMode",
    // Design §46: constructible in the guest (`MutableInteractionSource()`), accepted by a click and left to the host's own.
    "androidx.compose.foundation.interaction.MutableInteractionSource",
    "androidx.compose.foundation.Indication",
  )

  /** Parameter types an animated reference can stand for (`animate*AsState`, Gate B-e). */
  val animatable: Set<String> = setOf("kotlin.Float", "androidx.compose.ui.unit.Dp", "androidx.compose.ui.graphics.Color")
}

/**
 * MODIFIER: the modifier chain. SLOT: a composable lambda (children). EVENT: a guest lambda the host
 * calls. VALUE: a mirrored value. LAZY: a lazy list's `LazyListScope.() -> Unit` content, windowed
 * (design §16). DROP: left out of the stub (kept in an ERROR overload). BLOCK: makes the whole
 * declaration an ERROR stub. CONST: in the stub, not on the wire. CARRIED: in the stub, and no property of its own on the wire: it travels
 * inside the widget's `style` (design §61), so the widget keeps its released entry and its group its level.
 */
enum class ParamKind { MODIFIER, SLOT, EVENT, VALUE, LAZY, DROP, BLOCK, CONST, CARRIED }

/** The parameter whose value a [ParamKind.CARRIED] one travels in. */
const val CARRIER = "style"

/**
 * What a SLOT parameter's lambda takes (MS4-09), beyond the children it carries:
 * - [NONE]: nothing (K2, K3, and K4 when nullable).
 * - [PADDING]: a `PaddingValues` the host measures (`Scaffold`'s content, K6): it crosses as a handle
 *   the guest names (`<param>.padding`, an Int), and `Modifier.padding(it)` or `contentPadding = it`
 *   resolve it on the host, with no round trip.
 * - [CONSTRAINTS]: a scope receiver with the host's measured constraints (`BoxWithConstraints`, K6):
 *   they come back as an event (`<param>.constraints`) when they change, one round trip.
 * - [PLACER]: a composable to place (`decorationBox`'s `innerTextField`, K8): the guest composes a
 *   placeholder child the host fills with the real one.
 */
enum class SlotArg { NONE, PADDING, CONSTRAINTS, PLACER, INLINE, STATE }

/**
 * Design §58: a state class that only holds others (config `stateHolders`), as `BottomSheetScaffoldState` does. [parts] are the arguments
 * of its [factory], which are its properties too; the first is the remote object that crosses for it.
 */
data class StateHolder(val fq: String, val factory: String, val parts: List<Part>) {
  data class Part(val name: String, val type: String)

  val crossing: Part get() = parts.first()

  companion object {
    fun parse(entry: String): StateHolder {
      val fields = entry.split('|')
      require(fields.size > 2) { "stateHolders: `<class>|<remember function>|<argument>:<type>|…`, not $entry" }
      return StateHolder(fields[0], fields[1], fields.drop(2).map { Part(it.substringBefore(':'), it.substringAfter(':')) })
    }
  }
}

/** The holder parameter of [decl] whose part [slot] is called with, and that part's name ([SlotArg.STATE]). */
fun heldState(decl: DeclInfo, slot: ParamInfo): Pair<String, String> {
  val wanted = slot.type.functionParams.single().fq
  for (p in decl.params) {
    val part = TypeMap.stateHolders[p.type.fq]?.parts?.firstOrNull { it.type == wanted } ?: continue
    return p.name to part.name
  }
  error("${decl.spec}: no parameter holds the $wanted its slot ${slot.name} is called with (config stateHolders)")
}

/**
 * MS4-49 (design §38): `inlineContent: Map<String, InlineTextContent>` of a text widget. Not a function, but a slot: the
 * guest composes each entry's content as a child (an `ExtraInlineContent` carrying the id and the placeholder's metrics),
 * and the host's renderer makes the map from those children.
 */
const val INLINE_TEXT_CONTENT = "androidx.compose.foundation.text.InlineTextContent"

fun isInlineContentMap(t: TypeRef): Boolean = !t.isFunction &&
  !t.nullable &&
  t.fq == "kotlin.collections.Map" &&
  t.args.size == 2 &&
  t.args[0].fq == "kotlin.String" &&
  t.args[1].fq == INLINE_TEXT_CONTENT

/** The scope whose measured values come back to the guest as an event ([SlotArg.CONSTRAINTS]). */
const val BOX_WITH_CONSTRAINTS_SCOPE = "androidx.compose.foundation.layout.BoxWithConstraintsScope"

/** The Dp members `BoxWithConstraintsScopeInstance` takes, in the order the host's event sends them. */
val MEASURED_SCOPE_MEMBERS: List<String> = listOf("minWidth", "minHeight", "maxWidth", "maxHeight")
const val PADDING_VALUES = "androidx.compose.foundation.layout.PaddingValues"

/** What [t] (a function-typed parameter) is as a generated slot, or null when the generator does not build it. */
fun slotArg(t: TypeRef): SlotArg? {
  if (isInlineContentMap(t)) return SlotArg.INLINE
  if (!t.isFunction || !t.composable || t.suspend || t.functionReturn?.fq != "kotlin.Unit") return null
  val params = t.functionParams
  return when (slotKind(t)) {
    SlotKind.K2, SlotKind.K3, SlotKind.K4 -> SlotArg.NONE.takeIf { params.isEmpty() }
    SlotKind.K6 -> when {
      t.receiver?.fq == BOX_WITH_CONSTRAINTS_SCOPE && params.isEmpty() -> SlotArg.CONSTRAINTS
      t.receiver == null && params.size == 1 && params[0].fq == PADDING_VALUES && !params[0].nullable -> SlotArg.PADDING
      else -> null
    }
    // §58: the guest has the state itself, so it calls the slot with it; the host's lambda only draws the children.
    SlotKind.K7 -> SlotArg.STATE.takeIf {
      t.receiver == null && params.size == 1 && !params[0].nullable && TypeMap.stateHolders.values.any { h -> h.parts.any { it.type == params[0].fq } }
    }
    SlotKind.K8 -> {
      val inner = params.singleOrNull()
      SlotArg.PLACER.takeIf {
        t.receiver == null &&
          inner != null &&
          inner.isFunction &&
          inner.composable &&
          !inner.nullable &&
          inner.functionParams.isEmpty() &&
          inner.receiver == null &&
          inner.functionReturn?.fq == "kotlin.Unit"
      }
    }
    else -> null
  }
}

/**
 * A windowed content's scope (TypeMap.lazyScopes): the guest's [window] factory and the [state] class it follows; whether its items can
 * stick ([sticky]) and span ([spans]); and the type of the parameter that says a line's cells ([cells]), which the factory takes too.
 */
data class LazyScope(
  val scope: String,
  val window: String,
  val state: String,
  val sticky: Boolean = false,
  val spans: Boolean = false,
  val cells: String? = null,
) {
  /** A pager's pages or a carousel's items: the content is a composable taking the index, not a DSL block. */
  val pager: Boolean get() = scope == TypeMap.PAGER_SCOPE || scope == TypeMap.CAROUSEL_SCOPE
}

/**
 * The windowed content [t] is (K9), or null: a lazy layout's `LazyListScope.() -> Unit` (and the
 * grids' kin), or a pager's `@Composable PagerScope.(page: Int) -> Unit`.
 */
fun lazyScopeOf(t: TypeRef): LazyScope? {
  if (!t.isFunction || t.suspend || t.nullable || t.functionReturn?.fq != "kotlin.Unit") return null
  val scope = TypeMap.lazyScopes[t.receiver?.fq] ?: return null
  val params = t.functionParams
  val fits = if (scope.pager) {
    t.composable && params.size == 1 && params[0].fq == "kotlin.Int" && !params[0].nullable
  } else {
    !t.composable && params.isEmpty()
  }
  return scope.takeIf { fits }
}

/** Case 1, 2 or 3 of docs/COMPOSE_GENERATOR_DESIGN.md §5 for a VALUE parameter with a default. */
enum class DefaultCase { NONE, LITERAL, EXPRESSION }

data class Classified(
  val param: ParamInfo,
  val kind: ParamKind,
  val defaultCase: DefaultCase,
  val reason: String? = null,
  /** A nullable parameter with a non-null default: an explicit `null` travels as a marker (design §5). */
  val explicitNull: Boolean = false,
) {
  /** A SLOT's extra argument (MS4-09); [SlotArg.NONE] for every other parameter. */
  val slotArg: SlotArg get() = if (kind == ParamKind.SLOT) slotArg(param.type) ?: SlotArg.NONE else SlotArg.NONE

  /** A nullable slot (K4, design §9): a hidden "present" boolean tells the host to pass `null`, not an empty slot. */
  val present: Boolean get() = kind == ParamKind.SLOT && param.type.nullable

  /**
   * MS4-08 (design §5, case 3): a nullable slot whose default only the host knows (`DatePicker(title)`). Its "present" flag is nullable:
   * null for "not passed", and the host then leaves the argument out of its call.
   */
  val hostDefaultSlot: Boolean get() = present && param.defaultText == TypeMap.SLOT_DEFAULT

  /**
   * The flag's name in the lock. The three-state flag has a name of its own, so an entry that recorded the two-state one keeps that tag
   * for it: one tag never means two things.
   */
  val presentWireName: String get() = param.name + if (hostDefaultSlot) PASSED_SUFFIX else ".present"

  companion object {
    /** Ends the lock name of a three-state flag ([hostDefaultSlot]); null, which is also "never sent", means "not passed". */
    const val PASSED_SUFFIX: String = ".passed"
  }
}

private val literalPatterns = listOf(
  Regex("""null|true|false"""),
  Regex("""-?\d+(\.\d+)?[fFL]?"""),
  Regex("""\d+(\.\d+)?\.(dp|sp|em)"""),
  Regex("""Int\.MAX_VALUE|Int\.MIN_VALUE|Float\.NaN"""),
  Regex("""(Color|Dp|TextUnit|TextAlign|TextOverflow|TextDecoration|FontWeight|FontStyle|Alignment|Arrangement|ContentScale|FilterQuality)\.[A-Z][A-Za-z]*"""),
  Regex("""RectangleShape|CircleShape"""),
)

fun isLiteralDefault(text: String): Boolean = literalPatterns.any { it.matches(text.trim()) }

/**
 * Classifies [decl]'s parameters. [unsupportedDefault] says why a default expression cannot be
 * copied to the guest (it names a `*Defaults` member with no mirror), or null when it can.
 */
fun classify(decl: DeclInfo, unsupportedDefault: (String) -> String? = { null }): List<Classified> = decl.params.map { p ->
  val t = p.type
  val defaultProblem = p.defaultText?.takeIf { p.hasDefault && !isLiteralDefault(it) }?.let(unsupportedDefault)
  val kind = when {
    p.name == "modifier" && t.fq == MODIFIER -> ParamKind.MODIFIER
    // Design §46b: in the guest's signature, never on the wire; the host passes the config's constant.
    "${decl.spec}#${p.name}" in TypeMap.hostConstants -> ParamKind.CONST
    TypeMap.isWidgetInteractionSource(decl, p) -> ParamKind.CONST
    "${decl.spec}#${p.name}" in TypeMap.carriedParams -> ParamKind.CARRIED
    // §46: a sheet's `contentWindowInsets` lambda: the guest sends what it describes (a widget's parameter with a default only).
    decl.kind == DeclKind.WIDGET && p.hasDefault && TypeMap.isInsetsLambda(t) && p.defaultText == TypeMap.WINDOW_INSETS_LAMBDA_DEFAULT -> ParamKind.VALUE
    // MS4-18: a slot whose default the guest cannot write (`DatePicker`'s `title`, whose default lambda calls a composable the
    // guest has not got, with values it cannot read), or one the config leaves out: Compose's default applies on the host. (A
    // nullable widget slot of the first kind crosses: MS4-08's [splitHostOnlyDefaults] has given it a default the guest can write.)
    slotArg(t) != null && p.hasDefault && (defaultProblem != null || "${decl.spec}#${p.name}" in TypeMap.droppedParams) -> ParamKind.DROP
    slotArg(t) != null -> ParamKind.SLOT
    decl.kind == DeclKind.WIDGET && lazyScopeOf(t) != null -> ParamKind.LAZY
    t.isFunction &&
      !t.composable &&
      !t.suspend &&
      t.receiver == null &&
      t.functionReturn?.fq == "kotlin.Unit" &&
      t.functionParams.size <= 1 &&
      // K11: a widget's event may carry a host value with a reverse decoder (its own property); a modifier's
      // event a primitive, or (MS4-46) a host value with a payload-word codec (`onSizeChanged`'s IntSize).
      t.functionParams.all { if (decl.kind == DeclKind.WIDGET) TypeMap.isEventArg(it) else TypeMap.isPrimitive(it) || TypeMap.isWordsArg(it) } -> ParamKind.EVENT
    // MS4-51b (§37): a per-frame value lambda the binding serves crosses as its probed form (a widget's or a modifier's).
    decl.kind != DeclKind.SCOPED_MODIFIER && TypeMap.perFrameOf(t) != null -> ParamKind.VALUE
    // A remote object's state (MS4-43): bound to the widget that takes it (RemoteObjectEmit.kt).
    // MS4-47 slice 2 (§41): nullable too (`TopAppBar`'s `scrollBehavior: TopAppBarScrollBehavior? = null`): the wire and the
    // report event are nullable, and a null binds nothing.
    decl.kind == DeclKind.WIDGET && t.fq in TypeMap.remoteState && t.args.isEmpty() && !t.isFunction -> ParamKind.VALUE
    // MS4-17d: a call record crosses as a widget's own parameter (design §30); a nullable one is not generated yet.
    // MS4-17h (§40): a scoped modifier's non-null one crosses too (`menuAnchor(type: ExposedDropdownMenuAnchorType)`), and (§52) any
    // modifier's required one (`paddingFrom(alignmentLine)`): the host leaves the modifier off when it cannot make the record. One with
    // a default stays out: leaving the whole modifier off would lose more than the argument.
    t.fq in TypeMap.callRecord && (t.nullable || (decl.kind == DeclKind.MODIFIER && p.hasDefault)) -> if (p.hasDefault) ParamKind.DROP else ParamKind.BLOCK
    // MS4-17d: IME-action handlers are bound to a widget (nullable or not: `onKeyboardAction` is nullable).
    t.fq in TypeMap.actionBinding && t.args.isEmpty() && decl.kind == DeclKind.WIDGET -> ParamKind.VALUE
    // A modifier's are not generated.
    t.fq in TypeMap.actionBinding -> if (p.hasDefault) ParamKind.DROP else ParamKind.BLOCK
    // Redwood's modifier serializers cannot take a nullable property (KotlinPoet writes `T?::class`).
    // MS4-20c (§36.2): ...except a generic spec (`animateItem`'s `FiniteAnimationSpec<Float>?`) whose default is not null: its wire
    // class can say "explicitly null" ([TypeMap.modifierExplicitNull]), so the property stays non-null.
    TypeMap.isMapped(t) && t.nullable && decl.kind != DeclKind.WIDGET && p.hasDefault && !TypeMap.modifierExplicitNull(decl, p) && !TypeMap.modifierNullableNull(decl, p) -> ParamKind.DROP
    defaultProblem != null -> ParamKind.DROP
    // MS4-17: a parameter the config leaves out (its default depends on other parameters: `contentPadding`).
    p.hasDefault && "${decl.spec}#${p.name}" in TypeMap.droppedParams -> ParamKind.DROP
    // A nullable parameter whose default is not null needs an explicit-null marker on the wire.
    TypeMap.isMapped(t) && t.nullable && p.hasDefault && p.defaultText != "null" && !TypeMap.hasExplicitNull(t) && !TypeMap.modifierExplicitNull(decl, p) -> ParamKind.DROP
    TypeMap.isMapped(t) -> ParamKind.VALUE
    p.hasDefault -> ParamKind.DROP
    else -> ParamKind.BLOCK
  }
  val case = when {
    kind != ParamKind.VALUE || !p.hasDefault -> DefaultCase.NONE
    t.fq in TypeMap.hostState || t.fq in TypeMap.remoteState -> DefaultCase.LITERAL // a handle: always sent
    t.fq in TypeMap.actionBinding -> DefaultCase.LITERAL // a binding: always sent
    TypeMap.perFrameOf(t) != null -> DefaultCase.LITERAL // a form: always sent
    isLiteralDefault(p.defaultText ?: error("${decl.spec}: ${p.name} has a default but no source text")) -> DefaultCase.LITERAL
    else -> DefaultCase.EXPRESSION
  }
  val reason = when {
    kind == ParamKind.DROP && defaultProblem != null -> "default: $defaultProblem"
    (kind == ParamKind.DROP || kind == ParamKind.BLOCK) && t.fq in TypeMap.callRecord -> CALL_RECORD_ELSEWHERE
    kind == ParamKind.DROP && "${decl.spec}#${p.name}" in TypeMap.droppedParams -> CONFIG_DROPPED
    kind == ParamKind.DROP && TypeMap.isMapped(t) && t.nullable && decl.kind == DeclKind.WIDGET -> "nullable with a non-null default"
    kind == ParamKind.DROP || kind == ParamKind.BLOCK -> t.canonical()
    else -> null
  }
  Classified(p, kind, case, reason, explicitNull = kind == ParamKind.VALUE && t.nullable && case == DefaultCase.EXPRESSION)
}

/** The [Classified.reason] of a call-record parameter (MS4-17d) where only a widget's non-null one crosses. */
const val CALL_RECORD_ELSEWHERE = "a call record as a modifier's or a nullable parameter"

/** The [Classified.reason] of a parameter the config leaves out (`dropParams`): Compose's own default applies on the host. */
const val CONFIG_DROPPED = "left to the host's default (dropParams)"

/** Types an error stub's signature names that have no mirror: placeholder classes are generated. */
fun unmappedTypes(t: TypeRef): List<String> = buildList {
  fun walk(x: TypeRef) {
    if (x.isFunction) {
      x.receiver?.let(::walk)
      x.args.forEach(::walk)
    } else if (!x.fq.startsWith("kotlin.") && !TypeMap.isMapped(x) && x.fq != MODIFIER && x.fq !in TypeMap.handWritten && x.fq !in TypeMap.eventValues) {
      add(x.fq)
      x.args.forEach(::walk)
    }
  }
  walk(t)
}
