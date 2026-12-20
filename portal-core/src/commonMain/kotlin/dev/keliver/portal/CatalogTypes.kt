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
package dev.keliver.portal

/**
 * Editor-facing property kinds. Keep in sync with the editor's property panel.
 *
 * MS4-53 (owner decision 6, 2026-12-14): the generated groups' Compose kinds are APPENDED after
 * legacy's eight (never reordered: the published enum's ordinals stay). [ComposeWidgetCatalog] maps
 * the editor metadata's kinds onto them; legacy's catalog never yields them. In a generated document
 * a Compose value (a colour, [Dp] `16.dp` as `"16"`, [Shape] `{"rr":[…]}`) is its `c`-tagged wire
 * JSON, while strings, ints, booleans and floats stay plain literals (docs/ED0_SPIKE.md §2): the kind
 * says which control edits a value, not how it is stored. [Code] is every value kind without a
 * control of its own (`PaddingValues`, `TextStyle`, a `*Colors` factory result, a state): the
 * editor shows and takes its source.
 */
public enum class PropKind {
  Text,
  Int,
  Bool,
  Color,
  Double,
  IntList,
  FloatList,
  StringList,

  /** A `Dp` (`16.dp`). */
  Dp,

  /** A `TextUnit` (`14.sp`, `1.2.em`). */
  TextUnit,

  /** A `Shape` (`RoundedCornerShape(12.dp)`, `CircleShape`). */
  Shape,

  /** An `Alignment`, `Alignment.Horizontal` or `Alignment.Vertical`. */
  Alignment,

  /** An `Arrangement.Horizontal` or `Arrangement.Vertical` (`Arrangement.spacedBy(8.dp)`). */
  Arrangement,

  /** An icon (`ImageVector`: `Icons.Filled.Add`). */
  Icon,

  /** Any other value, edited as its source text. */
  Code,
}

/**
 * One named value of an Int-coded prop: a layout enum (`Constraint.Fill` rides
 * as 1) or a code a schema's KDoc lists (`0 start, 1 center, 2 end`).
 * [value] is what the wire and the source hold; [label] is what the editor shows.
 */
public data class PropChoice(val value: Int, val label: String)

/**
 * One editable prop. [choices] is non-empty when the prop's Int value is one
 * of a closed set of named codes (generated from the schemas by
 * portal-schema-codegen): the editor offers a dropdown of the labels instead of
 * a number.
 */
public class PropSpec(
  public val name: String,
  public val kind: PropKind,
  public val label: String,
  public val choices: List<PropChoice> = emptyList(),
) {
  // A regular class (not a data class) so the pre-choices binary surface —
  // (name, kind, label) constructor, component1..3, copy(name, kind, label) —
  // stays intact while [choices] is added (as ModifierSpec does for K1).

  /** The pre-choices shape (no named codes). */
  public constructor(name: String, kind: PropKind, label: String) : this(name, kind, label, emptyList())

  public operator fun component1(): String = name
  public operator fun component2(): PropKind = kind
  public operator fun component3(): String = label

  /** The pre-choices copy: a new name/kind/label, keeping [choices]. */
  public fun copy(name: String = this.name, kind: PropKind = this.kind, label: String = this.label): PropSpec =
    PropSpec(name, kind, label, choices)

  override fun equals(other: Any?): Boolean =
    other is PropSpec && name == other.name && kind == other.kind && label == other.label && choices == other.choices

  override fun hashCode(): Int {
    var h = name.hashCode()
    h = 31 * h + kind.hashCode()
    h = 31 * h + label.hashCode()
    h = 31 * h + choices.hashCode()
    return h
  }

  override fun toString(): String =
    if (choices.isEmpty()) {
      "PropSpec(name=$name, kind=$kind, label=$label)"
    } else {
      "PropSpec(name=$name, kind=$kind, label=$label, choices=$choices)"
    }
}

/**
 * A modifier the editor can attach to a node (props ride as "mod.<Name>.<prop>").
 *
 * [scopes] lists the PARENT widget types the modifier is valid under: layout's
 * scoped modifiers (`flex`, `margin`, `width`, …) are member extensions of
 * `RowScope`/`ColumnScope`/`BoxScope`, so they only exist inside those
 * widgets' content lambdas. Empty = valid anywhere (an imported top-level
 * extension).
 *
 * [extension] is the Modifier extension's name in source. It usually equals
 * [name] lower-camel-cased, but a scoped modifier whose schema name collides
 * with an unscoped one gets a distinct catalog/wire name (layout's `Size` is
 * `LayoutSize`) while its extension stays `size`.
 *
 * [argTypes] is the Kotlin source type of each positional argument, one per
 * schema property ("Int", "Double", "Dp", "Margin", "CrossAxisAlignment", …).
 * Ingest uses it to recognize arguments exactly (`size(12, 12)` and
 * `size(12.dp, 12.dp)` are different modifiers). A "Margin" argument spans
 * four Double props — see [MARGIN_SIDES].
 */
public class ModifierSpec(
  public val name: String,
  public val props: List<PropSpec>,
  public val scopes: List<String> = emptyList(),
  public val extension: String = name.replaceFirstChar { it.lowercase() },
  public val argTypes: List<String> = emptyList(),
) {
  // A regular class (not a data class) so the pre-K1 binary surface —
  // (name, props) constructor, component1/2, copy(name, props) — stays intact
  // while the K1 fields are added.

  /** The pre-K1 shape (unscoped, untyped args). */
  public constructor(name: String, props: List<PropSpec>) : this(name, props, emptyList())

  public operator fun component1(): String = name
  public operator fun component2(): List<PropSpec> = props

  /** The pre-K1 copy: a new name/props, keeping [scopes], [extension] and [argTypes]. */
  public fun copy(name: String = this.name, props: List<PropSpec> = this.props): ModifierSpec =
    ModifierSpec(name, props, scopes, extension, argTypes)

  override fun equals(other: Any?): Boolean =
    other is ModifierSpec &&
      name == other.name &&
      props == other.props &&
      scopes == other.scopes &&
      extension == other.extension &&
      argTypes == other.argTypes

  override fun hashCode(): Int {
    var h = name.hashCode()
    h = 31 * h + props.hashCode()
    h = 31 * h + scopes.hashCode()
    h = 31 * h + extension.hashCode()
    h = 31 * h + argTypes.hashCode()
    return h
  }

  override fun toString(): String =
    "ModifierSpec(name=$name, props=$props, scopes=$scopes, extension=$extension, argTypes=$argTypes)"
}

/** True when [spec] may sit on a node whose scope-giving parent is [parentType] (null = no layout parent). */
public fun ModifierSpec.isValidUnder(parentType: String?): Boolean =
  scopes.isEmpty() || (parentType != null && parentType in scopes)

/**
 * The wire representation of a `dev.keliver.ui.Margin` value: four Double
 * props `<prop>.start`, `<prop>.end`, `<prop>.top`, `<prop>.bottom` (dp). An
 * absent side is 0. A widget's `margin` prop is catalogued as these four
 * Double PropSpecs; the layout `Margin` modifier rides as
 * `mod.Margin.margin.start` … The exporter prints the shortest exact form
 * (`Margin.Zero`, `Margin(all = …)`, `Margin(horizontal = …, vertical = …)`,
 * else the named sides that are non-zero).
 */
public val MARGIN_SIDES: List<String> = listOf("start", "end", "top", "bottom")

/**
 * MS4-53: the widget grammar a document, the contract walk and the exporter read
 * — INPUT, never ambient. Nothing in portal-core or portal-document holds a
 * catalog of its own: every reader takes one, so a forgotten argument fails to
 * compile instead of silently reading some default. Keliver's legacy widgets
 * are `LegacyCatalog` (module `portal-legacy-catalog`); [Empty] knows no widget
 * and no modifier (what a generated `<fq>#<tag>` document is typed against
 * until a generated catalog reader exists).
 */
public interface WidgetCatalog {
  /** Every catalogued widget, palette order. */
  public val widgets: List<WidgetSpec>

  /** Every user-visible modifier. */
  public val modifiers: List<ModifierSpec>

  /** The spec of widget [type], or null when it is not catalogued (a component, a generated tag). */
  public fun widgetSpec(type: String): WidgetSpec?

  /** The spec of the modifier called [name] (its catalog/wire name), or null. */
  public fun modifierSpec(name: String): ModifierSpec?

  /**
   * True when [key] on a node of [nodeType] holds a `Dp` (a Dp widget prop, a
   * Margin side, or a Dp/Margin modifier argument). Dp is non-negative (its
   * constructor requires it), so the document, the exporter, write-back and the
   * preview all clamp these at 0.
   */
  public fun isDpProp(nodeType: String, key: String): Boolean

  /** The Kotlin source type of widget prop [key] on [nodeType] ("Int", "Dp", "Constraint", …), or null. */
  public fun widgetPropSourceType(nodeType: String, key: String): String?

  /** The Kotlin type of the single parameter of event [key] on [nodeType] (`"Boolean"` for `onCheckedChange`), or null. */
  public fun eventParamType(nodeType: String, key: String): String?

  /**
   * The Kotlin source type of the value at wire key [key] on a node of [nodeType]
   * as the catalog alone knows it: a widget prop, or a modifier argument
   * (`mod.<Name>.<prop>`, from [ModifierSpec.argTypes]; a Margin side is "Dp").
   * Null when unknown (a project component's parameter is the registry's:
   * [propSourceType]).
   */
  public fun propSourceType(nodeType: String, key: String): String? {
    if (!key.startsWith("mod.")) return widgetPropSourceType(nodeType, key)
    val name = key.removePrefix("mod.").substringBefore('.')
    val prop = key.removePrefix("mod.$name.").takeIf { it != key } ?: return null
    val spec = modifierSpec(name) ?: return null
    if ('.' in prop) return if (spec.argTypes.contains("Margin")) "Dp" else null // a Margin side
    val idx = spec.props.indexOfFirst { it.name == prop }.takeIf { it >= 0 } ?: return null
    // argTypes has one entry per ARGUMENT; a Margin argument spans four props.
    var cursor = 0
    for (type in spec.argTypes) {
      val width = if (type == "Margin") 4 else 1
      if (idx < cursor + width) return if (type == "Margin") "Dp" else type
      cursor += width
    }
    return null
  }

  /** The catalog that knows nothing: no widget, no modifier, no Dp key, no source type. */
  public object Empty : WidgetCatalog {
    override val widgets: List<WidgetSpec> = emptyList()
    override val modifiers: List<ModifierSpec> = emptyList()
    override fun widgetSpec(type: String): WidgetSpec? = null
    override fun modifierSpec(name: String): ModifierSpec? = null
    override fun isDpProp(nodeType: String, key: String): Boolean = false
    override fun widgetPropSourceType(nodeType: String, key: String): String? = null
    override fun eventParamType(nodeType: String, key: String): String? = null
    override fun toString(): String = "WidgetCatalog.Empty"
  }
}

/** The editable props of widget [type] (empty when it is not catalogued). */
public fun WidgetCatalog.editableProps(type: String): List<PropSpec> = widgetSpec(type)?.props ?: emptyList()

/** The Margin-valued prop names among [props] (prefixes that carry all four [MARGIN_SIDES]). */
public fun marginProps(props: List<PropSpec>): Set<String> {
  val names = props.map { it.name }.toSet()
  return props.asSequence()
    .filter { it.name.endsWith(".start") }
    .map { it.name.removeSuffix(".start") }
    .filter { base -> MARGIN_SIDES.all { "$base.$it" in names } }
    .toSet()
}

public data class WidgetSpec(
  val type: String,
  val category: String,
  val props: List<PropSpec>,
  val acceptsChildren: Boolean,
  /** Values a palette-add starts with: every required prop, sensible defaults. */
  val sampleProps: Map<String, Any?>,
  /** Event names the editor can wire to named Actions (P3 bindings). */
  val events: List<String> = emptyList(),
)
