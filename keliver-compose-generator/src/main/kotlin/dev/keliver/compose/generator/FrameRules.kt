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

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * NF5 A1 (docs/SHOW_BEFORE_COMPUTE.md 2.4, retargeted to the generated groups by docs/MS4_PLAN.md
 * 2.2): a group's frame rules. When a group's config has them, the [FrameRuleEmitter] writes the
 * frame-rule annotations (`dev.keliver.schema`'s `@Replayable`, `@AtOrigin`, `@NotData`,
 * `@StyleToken`, `@NeverCached`, `@BlocksFrameWhenTrue`) onto the group's generated schema, from each
 * parameter's category, with these [exceptions]. A group without them (the product's groups until
 * MS4-36) gets no annotation, so a host replays nothing of it (fail closed).
 */
class FrameRulesConfig(
  val exceptions: List<FrameRuleException>,
  /**
   * String parameters (by name) that a renderer never draws as text (`contentDescription`): its
   * `TextLines.lines` answers for them with the string's own line lengths. Every other String property
   * a renderer does not draw through `onTextLayout` answers null, which blocks the write (fail closed:
   * a member that draws a `title` must be listed, not get placeholders from its character count).
   */
  val notDrawnStrings: Set<String> = emptySet(),
  /**
   * Modifiers (by spec) whose callback the host answers on its own, with a measurement (`onSizeChanged`, ...): they get
   * `@HostReport`, so their events are not input to a recording (MS4-36 slice 2). Each needs exactly one `Int`
   * parameter (the callback's handle); a spec that names no generated modifier fails generation.
   */
  val hostReports: Set<String> = emptySet(),
  /**
   * MS4-36 slice 2b: the non-null host-state handles the recorder may record, each at an origin its renderer reads
   * (`atFrameOrigin`, hand-written beside the group's host runtime: a closed drawer, a settled swipe, an unrefreshed box, a
   * collapsed rail, a picker with no preset value). One entry per widget and parameter, each with its reason. The member
   * is `@AtOrigin` (the recorder then asks its renderer's `FrameOrigin`: a position, as a scroller has) and the handle is
   * `@StyleToken`, replayed fresh from its wire, which is the drawn state because the recorder records it only there.
   */
  val origins: List<FrameRuleOrigin> = emptyList(),
  /**
   * MS4-36 slice 2c (NF5's decision 14): the live-input parameters of a text field that a replayed frame draws EMPTY. One entry
   * per widget and parameter (its `value: String`, or its `state: TextFieldState` handle), each with its reason. The member
   * stays `@Replayable`, the parameter is `@NeverCached` (the typed text, or the handle that carries it, is never stored, in
   * either level), and the generated renderer treats the parameter as optional: a value it never received is `""`, a state it
   * never received is a fresh `TextFieldState()`.
   */
  val replayEmpty: List<FrameRuleOrigin> = emptyList(),
)

/** One non-null host-state handle recorded at its origin (or one text input replayed empty): [param] of [spec], with the reason the config gives. */
class FrameRuleOrigin(val spec: String, val param: String, val why: String)

/** One exception to the category default, with the reason the config gives for it. */
class FrameRuleException(
  /** The declaration, as written in `declarations`; null for every declaration of the group. */
  val spec: String?,
  /** The parameter it classifies; null when it takes the whole declaration off [Replayable]. */
  val param: String?,
  /** `NotData`, `StyleToken`, `NeverCached` or `BlocksFrameWhenTrue`; null with [notReplayable]. */
  val rule: String?,
  /** The declaration is never replayed (a dialog, a text field, a skeleton). */
  val notReplayable: Boolean,
  val why: String,
)

private val RULES = setOf("NotData", "StyleToken", "NeverCached", "BlocksFrameWhenTrue")

fun loadFrameRules(o: JsonObject): FrameRulesConfig = FrameRulesConfig(
  o["exceptions"]?.jsonArray.orEmpty().map { e ->
    val x = e.jsonObject
    val spec = x["spec"]?.jsonPrimitive?.content
    val param = x["param"]?.jsonPrimitive?.content
    val rule = x["rule"]?.jsonPrimitive?.content
    val notReplayable = x["notReplayable"]?.jsonPrimitive?.boolean ?: false
    val why = x["why"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    requireNotNull(why) { "frameRules: every exception says why: $x" }
    if (notReplayable) {
      require(spec != null && param == null && rule == null) { "frameRules: notReplayable names a spec only: $x" }
    } else {
      require(param != null && rule in RULES) { "frameRules: an exception names a param and a rule (one of $RULES): $x" }
    }
    FrameRuleException(spec, param, rule, notReplayable, why)
  },
  notDrawnStrings = o["notDrawnStrings"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.toSet(),
  hostReports = o["hostReports"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.toSet(),
  origins = o["origins"]?.jsonArray.orEmpty().map { e ->
    val x = e.jsonObject
    val spec = requireNotNull(x["spec"]?.jsonPrimitive?.content) { "frameRules: an origin names a spec: $x" }
    val param = requireNotNull(x["param"]?.jsonPrimitive?.content) { "frameRules: an origin names a param: $x" }
    val why = x["why"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    requireNotNull(why) { "frameRules: every origin says why: $x" }
    FrameRuleOrigin(spec, param, why)
  },
  replayEmpty = o["replayEmpty"]?.jsonArray.orEmpty().map { e ->
    val x = e.jsonObject
    val spec = requireNotNull(x["spec"]?.jsonPrimitive?.content) { "frameRules: a replayEmpty entry names a spec: $x" }
    val param = requireNotNull(x["param"]?.jsonPrimitive?.content) { "frameRules: a replayEmpty entry names a param: $x" }
    val why = x["why"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    requireNotNull(why) { "frameRules: every replayEmpty entry says why: $x" }
    FrameRuleOrigin(spec, param, why)
  },
)

/**
 * Writes the frame-rule annotations of a group's generated schema (its own emitter: `Emit.kt` only
 * calls it). Each generated widget and modifier is `@Replayable` unless the config takes it off, or
 * one of its value parameters has no category (a type the table below does not know): nothing is
 * replayable by default, so an unclassified type fails closed. A declaration in `scrollContainers`
 * is `@AtOrigin`. Each value parameter gets its category's annotation:
 *
 * - text (`String`): none, so `Shell` replaces it; a URL (an image's `model`): `@Url`, so `Shell`
 *   writes null;
 * - a mirror whose wire form names a style, an asset or a call (a shape, an arrangement, an icon, a
 *   `*Defaults` value, an animation spec): `@StyleToken`, so `Shell` keeps it;
 * - a mirror of a number-like layout or style value (a `Dp`, a `Color`, a `TextAlign`) and the host's
 *   scroll state: `@NotData`;
 * - a primitive (`Boolean`, `Int`, `Float`): none, unless an exception classifies it, so it is on the
 *   review list (a value `Shell` keeps as it is);
 * - wire bookkeeping (a case-2 `…IsDefault` flag, a modifier's event handle, a lazy list's window
 *   counts): `@NotData`;
 * - an event the renderer sends about its own state (a lazy list's viewport, a slot's padding or
 *   constraints, a remote object's report): `@Report`, so a recording does not count it as input. A
 *   Compose event parameter (`onClick`) is the user's input and gets nothing.
 */
class FrameRuleEmitter(private val config: Config, private val generated: List<Plan.Generated>) {
  private val rules = config.frameRules
  val enabled: Boolean get() = rules != null

  private val used = sortedSetOf<String>()

  /**
   * Fails when an exception of the config matches no generated declaration or parameter of the
   * whole group (a Compose change renamed it, or the declaration left the config): an exception
   * that classifies nothing would hide that. Called once per generation, with every declaration.
   */
  fun checkExceptions() {
    val rules = rules ?: return
    // A name in notDrawnStrings that names no String parameter would list nothing (a rename went unseen).
    for (name in rules.notDrawnStrings) {
      val some = generated.any { p -> p.params.any { it.param.name == name && it.param.type.fq == "kotlin.String" } }
      require(some) { "${config.group}.json frameRules: notDrawnStrings names no String parameter: $name" }
    }
    val specs = generated.map { it.decl.spec }.toSet()
    for (spec in rules.hostReports) {
      val m = generated.firstOrNull { it.decl.spec == spec && it.decl.kind == DeclKind.MODIFIER }
      require(m != null) { "${config.group}.json frameRules: hostReports names no generated modifier: $spec" }
      require(m.params.count { it.kind == ParamKind.EVENT } == 1) {
        "${config.group}.json frameRules: hostReports needs a modifier with exactly one callback (its handle): $spec"
      }
    }
    val params = generated.associate { it.decl.spec to it.params.map { c -> c.param.name }.toSet() }
    for (o in rules.origins) {
      val c = generated.firstOrNull { it.decl.spec == o.spec && it.decl.kind == DeclKind.WIDGET }
        ?.params?.firstOrNull { it.kind == ParamKind.VALUE && it.param.name == o.param }
      require(c != null) { "${config.group}.json frameRules: an origin names no generated widget parameter: ${o.spec}#${o.param}" }
      require(c.param.type.fq in TypeMap.remoteState && !c.param.type.nullable) {
        "${config.group}.json frameRules: an origin names a non-null host-state handle: ${o.spec}#${o.param}"
      }
      require(rules.exceptions.none { it.spec == o.spec && it.notReplayable }) {
        "${config.group}.json frameRules: ${o.spec} has an origin and is also off @Replayable"
      }
    }
    for (o in rules.replayEmpty) {
      val c = generated.firstOrNull { it.decl.spec == o.spec && it.decl.kind == DeclKind.WIDGET }
        ?.params?.firstOrNull { it.kind == ParamKind.VALUE && it.param.name == o.param }
      require(c != null) { "${config.group}.json frameRules: a replayEmpty entry names no generated widget parameter: ${o.spec}#${o.param}" }
      require((c.param.type.fq == "kotlin.String" || c.param.type.fq == TEXT_FIELD_STATE || TypeMap.isTextFieldValue(c.param.type)) && !c.param.type.nullable) {
        "${config.group}.json frameRules: a replayEmpty entry names a non-null String, TextFieldValue or TextFieldState: ${o.spec}#${o.param}"
      }
      require(rules.exceptions.none { it.spec == o.spec && it.notReplayable }) {
        "${config.group}.json frameRules: ${o.spec} has a replayEmpty entry and is also off @Replayable"
      }
    }
    for (e in rules.exceptions) {
      val matches = when {
        e.spec != null && e.spec !in specs -> false
        e.param == null -> true
        e.spec != null -> e.param in params.getValue(e.spec)
        else -> params.values.any { e.param in it }
      }
      require(matches) { "${config.group}.json frameRules: this exception matches no generated parameter: ${e.spec ?: "*"}#${e.param ?: ""}" }
    }
  }

  /** `@Replayable` and `@AtOrigin` lines for a declaration's schema class. */
  fun memberAnnotations(p: Plan.Generated): String {
    val rules = rules ?: return ""
    return buildString {
      val off = rules.exceptions.any { it.notReplayable && it.spec == p.decl.spec }
      if (!off && p.params.none { it.kind == ParamKind.VALUE && category(p, it) == null }) append(use("Replayable")).append('\n')
      if (p.decl.spec in config.scrollContainers || rules.origins.any { it.spec == p.decl.spec }) append(use("AtOrigin")).append('\n')
      if (p.decl.spec in rules.hostReports) append(use("HostReport")).append('\n')
    }
  }

  /** The annotation of a value parameter's schema property, with a trailing space, or "". */
  fun valueAnnotation(p: Plan.Generated, c: Classified): String {
    if (rules == null) return ""
    return category(p, c)?.takeIf { it.isNotEmpty() }?.let { "${use(it)} " } ?: ""
  }

  /** The parameters of [spec] the config records at their origin (`origins`), for the renderer's `atOrigin`. */
  fun originParams(spec: String): List<String> = rules?.origins.orEmpty().filter { it.spec == spec }.map { it.param }

  /** True when the config replays [param] of [spec] empty (`replayEmpty`): the renderer does not need it sent. */
  fun replaysEmpty(spec: String, param: String): Boolean = rules?.replayEmpty.orEmpty().any { it.spec == spec && it.param == param }

  /** True when the config lists the String parameter [name] as one no renderer draws (`notDrawnStrings`). */
  fun isNotDrawnString(name: String): Boolean = rules?.notDrawnStrings?.contains(name) == true

  /** The annotation of wire bookkeeping (`…IsDefault`, an event handle, a window count), or "". */
  fun bookkeepingAnnotation(): String = if (rules == null) "" else "${use("NotData")} "

  /** The annotation of layout numbers written as a text (a list's `LazyRuns`): `@StyleToken`, since a String cannot be `@NotData`; or "". */
  fun layoutCodeAnnotation(): String = if (rules == null) "" else "${use("StyleToken")} "

  /** `@NeverCached` with a trailing space, or "" without frame rules (a field the config replays empty: its answered count). */
  fun neverCachedAnnotation(): String = if (rules == null) "" else "${use("NeverCached")} "

  /**
   * The annotation of an event the host's renderer sends about its own state, never on the user's
   * input (a lazy list's window, a slot's padding or constraints, a remote object's state): `@Report`,
   * so a recording does not count it as input (2.3, condition 4). "" without frame rules.
   */
  fun reportAnnotation(): String = if (rules == null) "" else "${use("Report")} "

  /** The annotation of a modifier's schema property [name] (a parameter, its `…IsDefault`, or an event handle). */
  fun modifierAnnotation(m: Plan.Generated, name: String): String {
    if (rules == null) return ""
    val c = m.params.firstOrNull { it.param.name == name }
    return when {
      c == null -> bookkeepingAnnotation() // `<param>IsDefault`
      c.kind == ParamKind.EVENT -> bookkeepingAnnotation() // the event's handle
      else -> valueAnnotation(m, c)
    }
  }

  /** The import lines for the annotations the schema's members use. */
  fun imports(): String {
    if (rules == null) return ""
    for (p in generated) {
      memberAnnotations(p)
      for (c in p.params) if (c.kind == ParamKind.VALUE) valueAnnotation(p, c)
      val bookkeeping = p.params.any {
        it.kind == ParamKind.LAZY ||
          (p.decl.kind != DeclKind.WIDGET && (it.kind == ParamKind.EVENT || it.defaultCase == DefaultCase.EXPRESSION))
      }
      if (bookkeeping) bookkeepingAnnotation()
      if (p.decl.kind == DeclKind.WIDGET && (requestParam(p.params) ?: transformationParam(p.params)) != null) neverCachedAnnotation()
      val reports = p.decl.kind == DeclKind.WIDGET &&
        p.wire.any { c ->
          c.kind == ParamKind.LAZY ||
            (c.kind == ParamKind.SLOT && (c.slotArg == SlotArg.PADDING || c.slotArg == SlotArg.CONSTRAINTS)) ||
            (c.kind == ParamKind.VALUE && c.param.type.fq in TypeMap.remoteState)
        }
      if (reports) reportAnnotation()
    }
    return used.joinToString("") { "import dev.keliver.schema.$it\n" }
  }

  /**
   * The annotation a value parameter gets (`NotData`, `StyleToken`, …), "" for none (text, or a
   * value for review), or null when its type has no category.
   */
  private fun category(p: Plan.Generated, c: Classified): String? {
    val rules = rules!!
    val exception = rules.exceptions.firstOrNull { it.spec == p.decl.spec && it.param == c.param.name }
      ?: rules.exceptions.firstOrNull { it.spec == null && it.param == c.param.name }
    exception?.rule?.let { return it }
    // MS4-36 slice 2c: a text input the config replays empty: the typed text (a `value: String`, or the `TextFieldState` handle that
    // carries it, whose wire holds `initialText`) is never stored; the renderer draws it empty when it is not sent.
    if (rules.replayEmpty.any { it.spec == p.decl.spec && it.param == c.param.name }) return "NeverCached"
    val t = c.param.type
    return when {
      t.fq == TypeMap.IMAGE_MODEL -> "Url" // a nullable String in the schema
      t.fq == "kotlin.String" -> ""
      // U76: a text field's value (text, selection, composition) is as typed text: the config's replayEmpty row for the field decides.
      TypeMap.isTextFieldValue(t) -> ""
      // MS4-17e: a `Char` is a string to the recorder's Shell (it replaces a String-bearing property's text and asks the widget for its
      // lines), and the only one is the secure fields' mask glyph: a style (`textObfuscationCharacter`), never typed text, so kept.
      t.fq == "kotlin.Char" -> "StyleToken"
      // §45.9: a list's state wire also carries the fields the screen reads (a remote object's wire: the guest's generated id, the tags
      // read, never text), so it holds strings and is `@StyleToken`, kept by `Shell`, as the grids' `state` is.
      t.fq == LAZY_LIST_STATE -> "StyleToken"
      t.fq in TypeMap.hostState || t.fq in NOT_DATA -> "NotData"
      // MS4-36: a call record names a Compose call by its class and arguments (a position, an anchor type):
      // style, kept by Shell. A per-frame binding (a `() -> Float` the host evaluates) travels as one JSON form
      // (a binding name and its numbers, no text), which `@NotData` refuses for its type: `@StyleToken`, kept.
      // Design §46: an `indication` is a recorded `ripple` call or a word: style.
      t.fq in STYLE_TOKENS || t.fq in TypeMap.opaque || t.fq in TypeMap.generic || t.fq in TypeMap.callRecord || t.fq == TypeMap.INDICATION -> "StyleToken"
      TypeMap.perFrameOf(t) != null -> "StyleToken"
      // A control's own state (a tri-state checkbox's): a value Shell keeps, so it is on the review list, as `checked`.
      TypeMap.isPrimitive(t) || TypeMap.isFloatRange(t) || t.fq == TOGGLEABLE_STATE -> ""
      // MS4-36 slice 2, the host-state handle's first hook: a NULLABLE handle (a top bar's `scrollBehavior`) blocks the
      // frame only while it is present, so the common case, a bar without one, replays.
      t.fq in TypeMap.remoteState && t.nullable -> "BlocksFrameWhenPresent"
      // MS4-36 slice 2 (FrameOrigin): the `state` handle of a scroller (a grid, a pager, a carousel: a `scrollContainers`
      // declaration) is replayed fresh from its wire, and the host's `FrameOrigin` hook records the scroller only while it
      // is at its first item or page and not moving, so a fresh state is the state that was drawn. Its wire holds
      // numbers (indices, offsets) and scroll commands, never text: style, kept by `Shell`.
      t.fq in TypeMap.remoteState && p.decl.spec in config.scrollContainers && c.param.name == "state" -> "StyleToken"
      // MS4-36 slice 2b: a non-null handle the config records at its origin (a closed drawer, a settled swipe, an unrefreshed box,
      // a collapsed rail, a picker with no preset value): replayed fresh from its wire, which is the drawn state because the
      // renderer's `FrameOrigin` says so (`atFrameOrigin`). Its wire holds the factory's arguments (codes, numbers, and only the
      // defaults at an origin) and commands (none at an origin), never text: style, kept by `Shell`.
      t.fq in TypeMap.remoteState && rules.origins.any { it.spec == p.decl.spec && it.param == c.param.name } -> "StyleToken"
      // MS4-36 slice 2b: structured text (`AnnotatedString`, wire `[text, [annotation…]]`) is text: `Shell` replaces every string
      // of it (the text, and each annotation's kind, link target and tag), so no link target reaches the disk and the
      // placeholder carries no annotation (the renderer's `drawnAnnotatedLines` answers for each string, in document order).
      t.fq == TypeMap.ANNOTATED_STRING -> ""
      // A non-null handle (a drawer's, a snackbar host's, a picker's state) has no category yet: the member stays off
      // `@Replayable` (fail closed) until the handle's own origin rule exists.
      else -> null
    }
  }

  private fun use(annotation: String): String {
    if (annotation.isEmpty()) return ""
    used += annotation
    return "@$annotation"
  }

  private companion object {
    /** Mirrors of number-like layout and style values: no String reaches the wire. */
    val NOT_DATA = setOf(
      "androidx.compose.ui.unit.Dp",
      "androidx.compose.ui.unit.TextUnit",
      "androidx.compose.ui.graphics.Color",
      "androidx.compose.ui.graphics.FilterQuality",
      "androidx.compose.ui.graphics.ColorFilter",
      "androidx.compose.ui.text.font.FontWeight",
      "androidx.compose.ui.text.font.FontStyle",
      "androidx.compose.ui.text.style.TextAlign",
      "androidx.compose.ui.text.style.TextOverflow",
      "androidx.compose.ui.text.style.TextDecoration",
      "androidx.compose.ui.semantics.Role",
      // MS4-36: layout rules, numbers and enum names only (an intrinsic size, how a grid splits its cross axis, a pager's page size).
      "androidx.compose.foundation.layout.IntrinsicSize",
      "androidx.compose.foundation.lazy.grid.GridCells",
      "androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells",
      "androidx.compose.foundation.pager.PageSize",
      // MS4-36 slice 2c: a text field's own settings: a line-limit kind with its counts, and which IME actions the guest handles (bit
      // masks and an action code). Numbers and codes, never typed text.
      "androidx.compose.foundation.text.input.TextFieldLineLimits",
      "androidx.compose.foundation.text.KeyboardActions",
      "androidx.compose.foundation.text.input.KeyboardActionHandler",
      // A window's rules (booleans) and a popup's offset (two numbers). The windows themselves are never replayed.
      "androidx.compose.ui.window.DialogProperties",
      "androidx.compose.ui.window.PopupProperties",
      "androidx.compose.ui.unit.IntOffset",
      "androidx.compose.material3.ModalBottomSheetProperties",
      "androidx.compose.ui.unit.DpOffset",
    )

    const val TOGGLEABLE_STATE = "androidx.compose.ui.state.ToggleableState"
    const val TEXT_FIELD_STATE = "androidx.compose.foundation.text.input.TextFieldState"

    /**
     * Mirrors whose strings are codes (a font family's or an icon's name, an arrangement's code, a
     * theme reference) or that the schema parser cannot see into (an abstract `Shape`, `Painter` or
     * `PaddingValues`; an `Alignment` interface; an animation's JSON parts): style, kept by `Shell`.
     */
    val STYLE_TOKENS = setOf(
      "androidx.compose.ui.graphics.Shape",
      // A brush's wire is a JSON array of colours, stops, points and a tile mode; a colour in it may be a theme reference (a code).
      "androidx.compose.ui.graphics.Brush",
      "androidx.compose.ui.text.TextStyle",
      "androidx.compose.ui.text.font.FontFamily",
      "androidx.compose.ui.Alignment",
      "androidx.compose.ui.Alignment.Horizontal",
      "androidx.compose.ui.Alignment.Vertical",
      "androidx.compose.foundation.layout.Arrangement.Horizontal",
      "androidx.compose.foundation.layout.Arrangement.Vertical",
      "androidx.compose.foundation.layout.PaddingValues",
      // §46: window insets: inset names (codes the host resolves), numbers and which sides; never text.
      "androidx.compose.foundation.layout.WindowInsets",
      "androidx.compose.ui.layout.ContentScale",
      "androidx.compose.ui.graphics.vector.ImageVector",
      "androidx.compose.ui.graphics.painter.Painter",
      "androidx.compose.foundation.BorderStroke",
      "androidx.compose.animation.EnterTransition",
      "androidx.compose.animation.ExitTransition",
    )
  }
}
