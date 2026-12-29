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
package dev.keliver.tooling.codegen

import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.INT
import com.squareup.kotlinpoet.MAP
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.SET
import com.squareup.kotlinpoet.STRING
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.joinToCode
import dev.keliver.tooling.schema.FramePropertyRule
import dev.keliver.tooling.schema.FramePropertyRule.NeverCached
import dev.keliver.tooling.schema.FramePropertyRule.StyleToken
import dev.keliver.tooling.schema.Modifier
import dev.keliver.tooling.schema.ProtocolModifier
import dev.keliver.tooling.schema.ProtocolSchemaSet
import dev.keliver.tooling.schema.ProtocolWidget
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolEvent
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolProperty

// NF5 (A)'s frame rules (docs/SHOW_BEFORE_COMPUTE.md 2.4): the lists the host's fold and recorder read,
// generated from the schema's frame-rule annotations (dev.keliver.schema's frameRules.kt), and the
// review list of the values a `Shell` frame keeps.

/*
public object ExampleFrameRules {
  public val replayableWidgets: Set<Int> = setOf(1, 3)
  public val replayableModifiers: Set<Int> = setOf(2)
  public val atOriginWidgets: Set<Int> = setOf(3)
  public val atOriginModifiers: Set<Int> = emptySet()
  public val blockingWidgetProperties: Map<Int, Set<Int>> = mapOf(3 to setOf(4))
  public val blockingModifierProperties: Map<Int, Set<String>> = emptyMap()
  public val textWidgetProperties: Map<Int, Set<Int>> = mapOf(1 to setOf(1, 2))
  public val textModifierProperties: Map<Int, Set<String>> = mapOf(2 to setOf("label"))
  public val neverCachedWidgetProperties: Map<Int, Set<Int>> = emptyMap()
  public val neverCachedModifierProperties: Map<Int, Set<String>> = emptyMap()
  public val reportEvents: Map<Int, Set<Int>> = mapOf(3 to setOf(13))
}
*/
/**
 * Whether any schema of the set uses a frame-rule annotation. A set that uses none gets no
 * `<Schema>FrameRules` (its generated host code is as before): the host then replays nothing of it,
 * as for a schema whose rules list nothing.
 */
internal fun ProtocolSchemaSet.declaresFrameRules(): Boolean = all.any { schema ->
  schema.widgets.any { w ->
    w.replayable ||
      w.atOrigin ||
      w.traits.any { it is ProtocolProperty && (it.frameRule != null || it.isUrl || it.isPositionKey || it.textPaths.isNotEmpty()) } ||
      w.traits.any { it is ProtocolEvent && it.isReport }
  } ||
    schema.modifiers.any { m ->
      m.replayable ||
        m.atOrigin ||
        m.hostReport ||
        m.properties.any { it.frameRule != null || it.isUrl || it.isPositionKey || it.textPaths.isNotEmpty() }
    }
}

internal fun generateFrameRules(schemaSet: ProtocolSchemaSet): FileSpec {
  val schema = schemaSet.schema
  val type = ClassName(schema.hostProtocolPackage(), "${schema.type.flatName}FrameRules")
  val rules = FrameRules(schemaSet)
  val tags = SET.parameterizedBy(INT)
  val widgetProperties = MAP.parameterizedBy(INT, SET.parameterizedBy(INT))
  val modifierProperties = MAP.parameterizedBy(INT, SET.parameterizedBy(STRING))
  val textPathWidgetProperties = MAP.parameterizedBy(INT, MAP.parameterizedBy(INT, SET.parameterizedBy(STRING)))
  val textPathModifierProperties = MAP.parameterizedBy(INT, MAP.parameterizedBy(STRING, SET.parameterizedBy(STRING)))
  return buildFileSpec(type) {
    addType(
      TypeSpec.objectBuilder(type)
        .addKdoc(
          "The frame rules of schema `%L` and its dependencies: what a stored first frame may hold " +
            "(NF5, docs/SHOW_BEFORE_COMPUTE.md 2.4). Tags are as on the wire, with each dependency's " +
            "offset. A modifier's properties are named as in its serialized value. Generated from the " +
            "schema's frame-rule annotations; a widget or modifier that is not listed as replayable " +
            "blocks a recording.",
          schema.type,
        )
        .addProperty(property("replayableWidgets", tags, intSet(rules.replayableWidgets), "Widgets that may be replayed (`@Replayable`)."))
        .addProperty(property("replayableModifiers", tags, intSet(rules.replayableModifiers), "Modifiers that may be replayed (`@Replayable`)."))
        .addProperty(property("atOriginWidgets", tags, intSet(rules.atOriginWidgets), "Widgets with a recorded position (`@AtOrigin`): a frame is recorded only at their origin."))
        .addProperty(property("atOriginModifiers", tags, intSet(rules.atOriginModifiers), "Modifiers whose node has a recorded position (`@AtOrigin`)."))
        .addProperty(property("blockingWidgetProperties", widgetProperties, intMap(rules.blockingWidgetProperties), "Per widget, the `@BlocksFrameWhenTrue` properties: nothing is recorded while one is true."))
        .addProperty(property("blockingModifierProperties", modifierProperties, nameMap(rules.blockingModifierProperties), "Per modifier, its `@BlocksFrameWhenTrue` properties."))
        .addProperty(property("textWidgetProperties", widgetProperties, intMap(rules.textWidgetProperties), "Per replayable widget, its text properties (a type that is or contains a String, `@StyleToken`, `@NeverCached` and `@Url` aside): `Shell` replaces their strings."))
        .addProperty(property("textModifierProperties", modifierProperties, nameMap(rules.textModifierProperties), "Per replayable modifier, its text properties."))
        .addProperty(property("neverCachedWidgetProperties", widgetProperties, intMap(rules.neverCachedWidgetProperties), "Per replayable widget, its `@NeverCached` properties: never stored."))
        .addProperty(property("neverCachedModifierProperties", modifierProperties, nameMap(rules.neverCachedModifierProperties), "Per replayable modifier, its `@NeverCached` properties."))
        .addProperty(property("urlWidgetProperties", widgetProperties, intMap(rules.urlWidgetProperties), "Per replayable widget, its `@Url` properties: `Shell` writes them as null."))
        .addProperty(property("urlModifierProperties", modifierProperties, nameMap(rules.urlModifierProperties), "Per replayable modifier, its `@Url` properties."))
        .addProperty(property("positionKeyWidgetProperties", widgetProperties, intMap(rules.positionKeyWidgetProperties), "Per replayable widget, its `@PositionKey` properties: both levels store the node's position instead."))
        .addProperty(property("positionKeyModifierProperties", modifierProperties, nameMap(rules.positionKeyModifierProperties), "Per replayable modifier, its `@PositionKey` properties."))
        .addProperty(property("knownWidgetProperties", widgetProperties, intMap(rules.knownWidgetProperties), "Per replayable widget, every property and event tag the schema knows: the fold blocks any other (`unknownProperty`), so `Shell` is an allowlist."))
        .addProperty(property("knownModifierProperties", modifierProperties, nameMap(rules.knownModifierProperties), "Per replayable modifier, every property name the schema knows: the fold blocks any other (`unknownModifierProperty`)."))
        .addProperty(property("textPathWidgetProperties", textPathWidgetProperties, textPathMap(rules.textPathWidgetProperties), "Per replayable widget, of a structured text property, the paths of its text strings (`@TextPaths`): `Shell` replaces and counts only those."))
        .addProperty(property("textPathModifierProperties", textPathModifierProperties, textPathMap(rules.textPathModifierProperties), "Per replayable modifier, of a structured text property, the paths of its text strings."))
        .addProperty(property("reportEvents", widgetProperties, intMap(rules.reportEvents), "Per widget, its `@Report` event tags: events the host widget sends about its own state (a lazy list's window), which a recording does not count as input."))
        .addProperty(property("reportModifierHandles", modifierProperties, nameMap(rules.reportModifierHandles), "Per `@HostReport` modifier, its callback handle's property: an event on the node's modifier channel carrying that handle is the host reporting a measurement, not input."))
        .addProperty(property("notReplayableWidgetNames", MAP.parameterizedBy(INT, STRING), stringMap(rules.notReplayableWidgetNames), "Per widget that is NOT replayable, its name as the app's author writes it (an app component's `Gen<Name><n>` is `<Name>`): words for a debug log's skip line, never used to decide anything."))
        .addProperty(property("notReplayableModifierNames", MAP.parameterizedBy(INT, STRING), stringMap(rules.notReplayableModifierNames), "Per modifier that is NOT replayable, its name, for the same line."))
        .addProperty(property("widgetLayers", MAP.parameterizedBy(INT, INT), layerMap(schemaSet.widgetLayers()), "Per widget that nests drawing layers around its content (`@DrawingLayers`), their count: the recorder's fold weighs a path by them, as the host protocol's `widgetLayers` does from the same annotation."))
        .addProperty(property("modifierLayers", MAP.parameterizedBy(INT, INT), layerMap(schemaSet.modifierLayers()), "Per modifier whose element nests drawing layers (`@DrawingLayers`), their count (the host protocol's `modifierLayers`)."))
        .build(),
    )
  }
}

/**
 * The widgets of the schema and its dependencies that declare drawing layers (`@DrawingLayers` above 0), by wire tag, in tag
 * order: the one table the generated host protocol's `widgetLayers` and the frame rules' `widgetLayers` are both written from.
 */
internal fun ProtocolSchemaSet.widgetLayers(): Map<Int, Int> =
  all.flatMap { it.widgets }.filter { it.drawingLayers > 0 }.sortedBy { it.tag }.associate { it.tag to it.drawingLayers }

/** The same for modifiers. */
internal fun ProtocolSchemaSet.modifierLayers(): Map<Int, Int> =
  all.flatMap { it.modifiers }.filter { it.drawingLayers > 0 }.sortedBy { it.tag }.associate { it.tag to it.drawingLayers }

private fun layerMap(map: Map<Int, Int>): CodeBlock =
  if (map.isEmpty()) CodeBlock.of("emptyMap()") else map.entries.map { (tag, layers) -> CodeBlock.of("%L to %L", tag, layers) }.joinToCode(prefix = "mapOf(", suffix = ")")

private fun property(name: String, type: TypeName, initializer: CodeBlock, kdoc: String) =
  PropertySpec.builder(name, type).initializer(initializer).addKdoc("%L", kdoc).build()

private fun intSet(values: Collection<Int>): CodeBlock =
  if (values.isEmpty()) CodeBlock.of("emptySet()") else CodeBlock.of("setOf(%L)", values.joinToString())

private fun nameSet(values: Collection<String>): CodeBlock =
  CodeBlock.builder().add("setOf(").apply {
    values.forEachIndexed { i, value -> add(if (i == 0) "%S" else ", %S", value) }
  }.add(")").build()

private fun intMap(map: Map<Int, List<Int>>): CodeBlock =
  if (map.isEmpty()) CodeBlock.of("emptyMap()") else map.entries.map { (tag, values) -> CodeBlock.of("%L to %L", tag, intSet(values)) }.joinToCode(prefix = "mapOf(", suffix = ")")

private fun nameMap(map: Map<Int, List<String>>): CodeBlock =
  if (map.isEmpty()) CodeBlock.of("emptyMap()") else map.entries.map { (tag, values) -> CodeBlock.of("%L to %L", tag, nameSet(values)) }.joinToCode(prefix = "mapOf(", suffix = ")")

private fun stringMap(map: Map<Int, String>): CodeBlock =
  if (map.isEmpty()) CodeBlock.of("emptyMap()") else map.entries.map { (tag, name) -> CodeBlock.of("%L to %S", tag, name) }.joinToCode(prefix = "mapOf(", suffix = ")")

private fun <K> textPathMap(map: Map<Int, Map<K, List<String>>>): CodeBlock =
  if (map.isEmpty()) {
    CodeBlock.of("emptyMap()")
  } else {
    map.entries.map { (tag, properties) ->
      CodeBlock.of(
        "%L to %L",
        tag,
        properties.entries.map { (property, paths) ->
          CodeBlock.of(if (property is String) "%S to %L" else "%L to %L", property, nameSet(paths))
        }.joinToCode(prefix = "mapOf(", suffix = ")"),
      )
    }.joinToCode(prefix = "mapOf(", suffix = ")")
  }

/** The lists of `<Schema>FrameRules`, for a schema and its dependencies, in tag order. */
internal class FrameRules(schemaSet: ProtocolSchemaSet) {
  private val widgets = schemaSet.all.flatMap { it.widgets }.sortedBy { it.tag }
  private val modifiers = schemaSet.all.flatMap { it.modifiers }.sortedBy { it.tag }
  private val replayable = widgets.filter { it.replayable }
  private val replayableMods = modifiers.filter { it.replayable }

  val replayableWidgets: List<Int> = replayable.map { it.tag }
  val replayableModifiers: List<Int> = replayableMods.map { it.tag }
  val atOriginWidgets: List<Int> = widgets.filter { it.atOrigin }.map { it.tag }
  val atOriginModifiers: List<Int> = modifiers.filter { it.atOrigin }.map { it.tag }

  val blockingWidgetProperties: Map<Int, List<Int>> = widgets.associateNonEmpty { w ->
    w.traits.filterIsInstance<ProtocolProperty>().filter { it.frameRule in BLOCKING }.map { it.tag }
  }
  val blockingModifierProperties: Map<Int, List<String>> = modifiers.associateNonEmpty { m ->
    m.properties.filter { it.frameRule in BLOCKING }.map { it.name }
  }
  val textWidgetProperties: Map<Int, List<Int>> = replayable.associateNonEmpty { w ->
    w.traits.filterIsInstance<ProtocolProperty>().filter { it.isText }.map { it.tag }
  }
  val textModifierProperties: Map<Int, List<String>> = replayableMods.associateNonEmpty { m ->
    m.properties.filter { it.isText }.map { it.name }
  }
  val urlWidgetProperties: Map<Int, List<Int>> = replayable.associateNonEmpty { w ->
    w.traits.filterIsInstance<ProtocolProperty>().filter { it.isUrl }.map { it.tag }
  }
  val urlModifierProperties: Map<Int, List<String>> = replayableMods.associateNonEmpty { m ->
    m.properties.filter { it.isUrl }.map { it.name }
  }
  val positionKeyWidgetProperties: Map<Int, List<Int>> = replayable.associateNonEmpty { w ->
    w.traits.filterIsInstance<ProtocolProperty>().filter { it.isPositionKey }.map { it.tag }
  }
  val positionKeyModifierProperties: Map<Int, List<String>> = replayableMods.associateNonEmpty { m ->
    m.properties.filter { it.isPositionKey }.map { it.name }
  }

  /** Every replayable widget has an entry, even with no property: a widget absent here knows none. */
  val knownWidgetProperties: Map<Int, List<Int>> = replayable.associate { w ->
    w.tag to w.traits.filter { it is ProtocolProperty || it is ProtocolWidget.ProtocolEvent }.map { it.tag }.sorted()
  }
  val knownModifierProperties: Map<Int, List<String>> = replayableMods.associate { m ->
    m.tag to m.properties.map { it.name }.sorted()
  }
  val textPathWidgetProperties: Map<Int, Map<Int, List<String>>> = replayable.associateNonEmpty { w ->
    w.traits.filterIsInstance<ProtocolProperty>().filter { it.textPaths.isNotEmpty() }.map { it.tag to it.textPaths }
  }.mapValues { (_, pairs) -> pairs.toMap() }
  val textPathModifierProperties: Map<Int, Map<String, List<String>>> = replayableMods.associateNonEmpty { m ->
    m.properties.filter { it.textPaths.isNotEmpty() }.map { it.name to it.textPaths }
  }.mapValues { (_, pairs) -> pairs.toMap() }
  val neverCachedWidgetProperties: Map<Int, List<Int>> = replayable.associateNonEmpty { w ->
    w.traits.filterIsInstance<ProtocolProperty>().filter { it.frameRule == NeverCached }.map { it.tag }
  }
  val neverCachedModifierProperties: Map<Int, List<String>> = replayableMods.associateNonEmpty { m ->
    m.properties.filter { it.frameRule == NeverCached }.map { it.name }
  }

  /**
   * Every widget's `@Report` events, replayable or not: an event of a widget that cannot be replayed
   * still reaches the recorder's sink before the recording is refused for that widget.
   */
  val reportEvents: Map<Int, List<Int>> = widgets.associateNonEmpty { w ->
    w.traits.filterIsInstance<ProtocolEvent>().filter { it.isReport }.map { it.tag }.sorted()
  }

  /** The words of a skip line (`notReplayable:widget:<tag>`): the widgets the recorder refuses, by the name an author knows them by ([reviewName]). */
  val notReplayableWidgetNames: Map<Int, String> = widgets.filter { !it.replayable }.associate { it.tag to reviewName(it.type.flatName) }
  val notReplayableModifierNames: Map<Int, String> = modifiers.filter { !it.replayable }.associate { it.tag to reviewName(it.type.flatName) }

  /** Every `@HostReport` modifier's handle property (its one `Int`), replayable or not. */
  val reportModifierHandles: Map<Int, List<String>> = modifiers.associateNonEmpty { m ->
    if (m.hostReport) m.properties.filter { it.type.toString() == "kotlin.Int" }.map { it.name } else emptyList()
  }
}

/** A style token is kept as it is; a never-cached value is dropped: neither is replaced. */
private val KEPT_OR_DROPPED = setOf(StyleToken, NeverCached)

/**
 * The properties that block a frame, in one list: a `Boolean` while it is true (`@BlocksFrameWhenTrue`), a nullable
 * handle while it is present (`@BlocksFrameWhenPresent`). The recorder tells them apart by the value (a handle is a
 * JSON object, a Boolean a primitive), so the generated lists keep one shape.
 */
private val BLOCKING = setOf(FramePropertyRule.BlocksFrameWhenTrue, FramePropertyRule.BlocksFrameWhenPresent)

/** Text: a String-bearing value that is none of the above, nor a URL or a key (listed apart). */
private val ProtocolProperty.isText: Boolean
  get() = containsString && frameRule !in KEPT_OR_DROPPED && !isUrl && !isPositionKey

private val Modifier.Property.isText: Boolean
  get() = containsString && frameRule !in KEPT_OR_DROPPED && !isUrl && !isPositionKey

@JvmName("associateWidgets")
private inline fun <V> List<ProtocolWidget>.associateNonEmpty(values: (ProtocolWidget) -> List<V>): Map<Int, List<V>> =
  mapNotNull { w -> values(w).takeIf { it.isNotEmpty() }?.let { w.tag to it } }.toMap()

@JvmName("associateModifiers")
private inline fun <V> List<ProtocolModifier>.associateNonEmpty(values: (ProtocolModifier) -> List<V>): Map<Int, List<V>> =
  mapNotNull { m -> values(m).takeIf { it.isNotEmpty() }?.let { m.tag to it } }.toMap()

/**
 * A member's name in the review list, without what a lock assigns: a generated name `GenSurface2`
 * (`Gen`, the Compose name, the lock's overload number) reads `Surface`. A hand-written schema's
 * names are kept as they are.
 */
internal fun reviewName(flatName: String): String =
  if (Regex("Gen[A-Z].*\\d+").matches(flatName)) flatName.removePrefix("Gen").trimEnd { it.isDigit() } else flatName

/**
 * The review list of a schema set, one section per schema (the schema itself, then each dependency),
 * as lines. Keyed by member and property NAME only: no wire tag and no lock-assigned number, so a
 * tag renumbering or a lock reset changes nothing here. It holds
 * - a line per `@Replayable` widget and modifier (`widget Surface`, with ` x2` when overloads share
 *   the name: a new overload changes the count), so adding a member is a reviewed choice; and
 * - a line per non-String value of one that is neither `@NotData` nor `@NeverCached` (nor
 *   `@BlocksFrameWhenTrue`, whose stored value is always false): a `Shell` frame keeps it as it is.
 *   Overloads' equal lines are one.
 * Each line starts with its schema's name.
 */
internal fun frameRulesReview(schemaSet: ProtocolSchemaSet): List<String> = buildList {
  for (schema in schemaSet.all) {
    val section = schema.type.flatName
    fun members(kind: String, byName: Map<String, List<List<Pair<String, String>>>>) {
      for ((name, overloads) in byName.toSortedMap()) {
        add("$section: $kind $name${if (overloads.size > 1) " x${overloads.size}" else ""}")
        overloads.flatten().toSortedSet(compareBy({ it.first }, { it.second })).forEach { (property, type) ->
          add("$section: $kind $name.$property: $type")
        }
      }
    }
    members(
      "widget",
      schema.widgets.filter { it.replayable }.groupBy({ reviewName(it.type.flatName) }) { w ->
        w.traits.filterIsInstance<ProtocolProperty>().filter { !it.containsString && it.frameRule == null && !it.isPositionKey }
          .map { it.name to it.type.toString() }
      },
    )
    members(
      "modifier",
      schema.modifiers.filter { it.replayable }.groupBy({ reviewName(it.type.flatName) }) { m ->
        m.properties.filter { !it.containsString && it.frameRule == null && !it.isPositionKey }.map { it.name to it.type.toString() }
      },
    )
  }
}

/** The review file's text for [schemaSet]: a header, then one section per schema. */
internal fun frameRulesReviewText(schemaSet: ProtocolSchemaSet): String = buildString {
  val schema = schemaSet.schema
  appendLine("# ${schema.type.flatName}FrameRules review list (${schema.type}), with its dependencies.")
  appendLine("# Generated by keliver-tooling-codegen; docs/SHOW_BEFORE_COMPUTE.md 2.4. A line per @Replayable")
  appendLine("# widget and modifier, and a line per non-String value of one that is neither @NotData,")
  appendLine("# @NeverCached nor @BlocksFrameWhenTrue: a stored Shell frame keeps it as it is. Keyed by name,")
  appendLine("# not by tag. This file is the reviewed list: with strict frame rules a change fails the build")
  appendLine("# until the member or value is classified in the schema or accepted here.")
  var section: String? = null
  for (line in frameRulesReview(schemaSet)) {
    val name = line.substringBefore(':')
    if (name != section) {
      section = name
      appendLine("# $name")
    }
    appendLine(line)
  }
}

/** The entries of a review file's [text] (its comment lines and blank lines aside). */
internal fun parseFrameRulesReview(text: String): List<String> =
  text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
