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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-53 slice 2: the generated groups' editor metadata (MS4-10's `<group>.editor.json`, which the
 * relay serves at `GET /compose-catalog` for the app's own group set) read as a [WidgetCatalog].
 * Common code, so the JVM tools and the browser editor read the metadata the same way.
 *
 * The keys are a generated document's (docs/ED0_SPIKE.md §2):
 * - a widget node's type is `<guest fq>#<lock tag>` ([Entry.type], `dev.keliver.compose.material3.Text#10`);
 *   its props are the value parameters by name ([PropKind] from [propKindOf]), its [WidgetSpec.events]
 *   the event parameters, and it takes children when it has a slot;
 * - a modifier is catalogued as `<name>#<tag>` ([Entry.key], `padding#2`); in a node's modifier map
 *   element *i* is `<i>:<name>#<tag>` ([elementKey]) and each argument `<i>:<name>#<tag>.<param>`.
 *   [modifierSpec] takes either form, and [isDpProp]/[propSourceType] read `mod.<i>:<name>#<tag>.<param>`.
 *
 * A scoped modifier ([Entry.scope], `RowScope`'s `weight`) is valid under every widget whose single
 * required content slot gives that scope, under the `slot:<name>` node of exactly the owner's slot that
 * gives it ([slotScopeKey]: `<owner type>/slot:<name>`, the recognizer's slot parent), and under the lazy
 * item blocks for `LazyItemScope`. A widget that is itself a scoped extension ([Entry.receiverScope]) is not
 * restricted to where its scope exists (MS4-30's scope chain). A modifier whose scope no catalogued widget
 * gives is valid anywhere (never stripped).
 *
 * What it does not know: the guest's hand-written semantics modifiers (`testTag`, `semantics`,
 * `clearAndSetSemantics`: the generator lists only what it generates) and, for [eventParamType], events whose
 * metadata has no [Param.eventArgs] (written before MS4-34 slice 2b) or that take no or several arguments (null). One
 * argument is its type: Kotlin's own by simple name (`Boolean`), any other fully qualified. The `Text(AnnotatedString)` overloads are left
 * out, as the recognizer leaves them out of its candidates (MS4-49).
 */
public class ComposeWidgetCatalog private constructor(
  /** The groups read, in input order (`core`, `coil`, …). */
  public val groups: List<String>,
  /** Every widget overload, in input order. */
  public val widgetEntries: List<Entry>,
  /** Every modifier overload and scoped variant, in input order. */
  public val modifierEntries: List<Entry>,
) : WidgetCatalog {

  /** One generated widget overload or modifier, as the metadata gives it. */
  public class Entry internal constructor(
    /** The simple name (`Text`, `padding`). */
    public val name: String,
    /** The guest's fully qualified name (`dev.keliver.compose.material3.Text`). */
    public val guest: String,
    /** The lock tag: one per overload. */
    public val tag: Int,
    /** The group that generated it (`core`). */
    public val group: String,
    /** A scoped modifier's scope (`dev.keliver.compose.foundation.layout.RowScope`), else null. */
    public val scope: String?,
    /** A widget that is itself an extension of a scope (`RowScope.NavigationBarItem`), else null. */
    public val receiverScope: String?,
    /** The declaration's KDoc, first sentence, or null. */
    public val doc: String?,
    /** Compose's opt-in markers a caller needs. */
    public val optIn: List<String>,
    /** Every parameter, in Compose's order. */
    public val params: List<Param>,
  ) {
    /** A widget node's type: `<guest>#<tag>`. */
    public val type: String get() = "$guest#$tag"

    /** A modifier's catalog key: `<name>#<tag>`. */
    public val key: String get() = "$name#$tag"

    /** The slot parameters (`slot` and `lazy-content`), in order. */
    public val slots: List<Param> get() = params.filter { it.isSlot }

    /**
     * The one required slot whose statements a node keeps as its own children (D9's shape), or null
     * when the node has a `slot:<name>` child per slot instead.
     */
    public val singleContentSlot: Param? get() = slots.singleOrNull()?.takeIf { !it.optional }

    override fun toString(): String = "$guest#$tag"
  }

  /** One parameter of an [Entry]. */
  public class Param internal constructor(
    public val name: String,
    /** The metadata's kind: `modifier`, `slot`, `lazy-content`, `event`, `unsupported`, or a value kind (`dp`, `color`, …). */
    public val kind: String,
    /** A value parameter's guest type (`dev.keliver.compose.ui.unit.Dp`), or null. */
    public val type: String?,
    public val nullable: Boolean,
    /** The default expression's source text; null = none (required unless a slot or the modifier). */
    public val default: String?,
    /** A slot's receiver scope, or null. */
    public val scope: String?,
    /** A slot with a default, or nullable: may be absent. */
    public val optional: Boolean,
    /** The parameter's KDoc, first sentence, or null. */
    public val doc: String?,
    /**
     * An event's callback arguments in order (`onValueChange: (newValue: String) -> Unit` has one), as the guest stub
     * types them; empty for `() -> Unit`. Null for any other kind, and for metadata written before MS4-34 slice 2b
     * (it has no `eventArgs`: the arguments are unknown, not none).
     */
    public val eventArgs: List<EventArg>? = null,
  ) {
    /** The editor's kind for this parameter, or null when it is not a value prop (a slot, an event, the modifier). */
    public val propKind: PropKind? get() = propKindOf(kind, type)

    internal val isSlot: Boolean get() = kind == "slot" || kind == "lazy-content"

    override fun toString(): String = "$name: $kind"
  }

  /** One argument of an event's callback: Compose's name for it where the declaration names it, and the guest type. */
  public class EventArg internal constructor(
    /** `newValue` in `(newValue: String) -> Unit`; null when Compose's declaration names none. */
    public val name: String?,
    /** The type as the guest writes it, fully qualified (`kotlin.String`). */
    public val type: String,
  ) {
    override fun toString(): String = if (name != null) "$name: $type" else type
  }

  private val byType: Map<String, Entry> = widgetEntries.associateBy { it.type }
  private val modifierByKey: Map<String, Entry> = modifierEntries.associateBy { it.key }

  /** The scope each widget's content gives, as the parent types a scoped modifier may sit under. */
  private val scopeParents: Map<String, List<String>> = buildMap<String, MutableSet<String>> {
    for (w in widgetEntries) {
      val single = w.singleContentSlot
      if (single != null) {
        // The slot's statements are the node's own children.
        single.scope?.let { getOrPut(it) { linkedSetOf() } += w.type }
      } else {
        // Keyed on the owner, as the recognizer's slot parent is (`<owner>/slot:<name>`): a bare `slot:<name>`
        // would let a RowScope modifier sit under another widget's `content` that gives ColumnScope (or none).
        for (slot in w.slots) slot.scope?.let { getOrPut(it) { linkedSetOf() } += slotScopeKey(w.type, slot.name) }
      }
    }
    getOrPut(LAZY_ITEM_SCOPE) { linkedSetOf() } += LAZY_BLOCK_TYPES
  }.mapValues { it.value.toList() }

  override val widgets: List<WidgetSpec> = widgetEntries.map { w ->
    val props = w.params.mapNotNull { p -> p.propKind?.let { PropSpec(p.name, it, label(p.name)) } }
    WidgetSpec(
      type = w.type,
      category = w.group,
      props = props,
      acceptsChildren = w.slots.isNotEmpty(),
      sampleProps = w.params.filter { it.propKind != null && it.default == null && !it.nullable }
        .mapNotNull { p -> sample(p)?.let { p.name to it } }
        .toMap(),
      events = w.params.filter { it.kind == "event" }.map { it.name },
    )
  }

  private val widgetSpecByType: Map<String, WidgetSpec> = widgets.associateBy { it.type }

  override val modifiers: List<ModifierSpec> = modifierEntries.map { m ->
    val props = m.params.mapNotNull { p -> p.propKind?.let { PropSpec(p.name, it, label(p.name)) } }
    ModifierSpec(
      name = m.key,
      props = props,
      scopes = m.scope?.let { scopeParents[it] }.orEmpty(),
      extension = m.name,
      argTypes = m.params.filter { it.propKind != null }.map { sourceTypeOf(it) },
    )
  }

  private val modifierSpecByKey: Map<String, ModifierSpec> = modifiers.associateBy { it.name }

  /** The widget overload a node's [type] (`<guest>#<tag>`) names, or null. */
  public fun entry(type: String): Entry? = byType[type]

  private val scopesByParent: Map<String, List<String>> = buildMap<String, MutableList<String>> {
    for ((scope, parents) in scopeParents) for (p in parents) getOrPut(p) { mutableListOf() } += scope
  }

  /**
   * The scopes the content of a node keyed [parentKey] gives: a widget type with one content slot, an
   * `<owner>/slot:<name>` key ([slotScopeKey]) for a slot of a widget with several, or a lazy item block.
   */
  public fun scopesGivenBy(parentKey: String): List<String> = scopesByParent[parentKey].orEmpty()

  /**
   * MS4-30 (MS4-53 precondition (a)): whether the widget [entry] may be placed in content whose enclosing
   * nodes are [ancestors], innermost first (each a widget type, a `<owner>/slot:<name>` key or a lazy block
   * type; a `Condition`/`Repeat` is looked through by the caller). Only a widget that is itself a scope
   * extension ([Entry.receiverScope], `RowScope.NavigationBarItem`) is restricted: it needs an enclosing node
   * that gives the scope. The search is the canvas's `ScopeChain` rule: it stops at an inner scope with the
   * same DSL marker (`Column { Box { weight } }` has no `ColumnScope` receiver, as Kotlin refuses it). The
   * metadata carries no marker, so [scopeMarker] derives it the way the generator reads it from Compose.
   */
  public fun fitsUnder(entry: Entry, ancestors: List<String>): Boolean {
    val needed = entry.receiverScope
    if (needed == null) {
      // The recognizer binds a call to the scope-extension overload when one fits (`ColumnScope.AnimatedVisibility`) and to the plain
      // one otherwise: a plain overload written where an extension fits would read back as the extension.
      return widgetEntries.none { it.guest == entry.guest && it.receiverScope != null && fitsUnder(it, ancestors) }
    }
    for (a in ancestors) {
      val given = scopesGivenBy(a)
      if (needed in given) return true
      if (given.any { scopeMarker(it) == scopeMarker(needed) }) return false
    }
    return false
  }

  /** The widget entries a palette offers under [ancestors] (innermost first), grouped by their group in input order. */
  public fun offeredUnder(ancestors: List<String>): List<Entry> = widgetEntries.filter { fitsUnder(it, ancestors) }

  /** The modifier a catalog key (`padding#2`) or a modifier-map element key (`0:padding#2`) names, or null. */
  public fun modifierEntry(key: String): Entry? = modifierByKey[key.substringAfter(':')]

  override fun widgetSpec(type: String): WidgetSpec? = widgetSpecByType[type]

  override fun modifierSpec(name: String): ModifierSpec? = modifierSpecByKey[name.substringAfter(':')]

  override fun isDpProp(nodeType: String, key: String): Boolean = param(nodeType, key)?.propKind == PropKind.Dp

  override fun widgetPropSourceType(nodeType: String, key: String): String? =
    entry(nodeType)?.params?.firstOrNull { it.name == key && it.propKind != null }?.let(::sourceTypeOf)

  override fun eventParamType(nodeType: String, key: String): String? {
    val args = entry(nodeType)?.params?.firstOrNull { it.name == key && it.kind == "event" }?.eventArgs ?: return null
    val type = args.singleOrNull()?.type ?: return null
    // `kotlin.Boolean` -> `Boolean`, as the bindings write it; any other type stays fully qualified (compiles with no import).
    return if (type.startsWith("kotlin.") && type.count { it == '.' } == 1) type.removePrefix("kotlin.") else type
  }

  override fun toString(): String = "ComposeWidgetCatalog(${groups.joinToString()})"

  /** The value parameter at wire key [key] on a node of [nodeType]: a widget prop, or `mod.<i>:<name>#<tag>.<param>`. */
  private fun param(nodeType: String, key: String): Param? {
    if (!key.startsWith("mod.")) return entry(nodeType)?.params?.firstOrNull { it.name == key && it.propKind != null }
    val rest = key.removePrefix("mod.")
    val element = rest.substringBefore('.')
    val name = rest.substringAfter('.', "").takeIf { it.isNotEmpty() } ?: return null
    return modifierEntry(element)?.params?.firstOrNull { it.name == name && it.propKind != null }
  }

  public companion object {
    /**
     * The DSL marker a guest scope carries: Compose's layout scopes (`RowScope`, `ColumnScope`, `BoxScope`, the flow
     * scopes) share `LayoutScopeMarker`, every other scope is its own (`LazyItemScope` has the lazy marker).
     */
    internal fun scopeMarker(scope: String): String =
      if (scope.startsWith("dev.keliver.compose.foundation.layout.")) "layout" else scope

    /** The relay's response header naming the app's whole group set (`core,coil,values,icons-core`), on `GET /compose-catalog`. */
    public const val GROUPS_HEADER: String = "X-Keliver-Compose-Groups"

    /**
     * The app's group set from the [GROUPS_HEADER] value, or null when the relay sent none: a relay older than MS4-53 slice 2 serves
     * every packaged group and no header, so "no header" reads as "every group" (MS4-53 precondition (c)), never as "no group".
     */
    public fun groupsFromHeader(header: String?): List<String>? =
      header?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }

    /** The scope of a lazy list's `item { }` / `items { }` content. */
    public const val LAZY_ITEM_SCOPE: String = "dev.keliver.compose.foundation.lazy.LazyItemScope"

    /** The lazy list content blocks a document holds as nodes (MS4-29c). */
    private val LAZY_BLOCK_TYPES = listOf("lazy:item", "lazy:items", "lazy:itemsIndexed")

    /** The parameter kinds that are not value props: they are slots, events or the node's modifier chain. */
    private val NOT_PROPS = setOf("modifier", "slot", "lazy-content", "event", "unsupported")

    /**
     * The scope parent of a `slot:<name>` node: [owner], the widget type that owns the slot, and the node's
     * type (`dev.keliver.compose.material3.Scaffold#40/slot:content`). [ModifierSpec.scopes] holds these for
     * the slots that give a scope, and the document engine looks a slot node's children up by the same key.
     */
    public fun slotScopeKey(owner: String, slot: String): String = "$owner/slot:$slot"

    /** Element [index]'s key in a node's modifier map for the modifier [key] (`0:padding#2`). */
    internal fun elementKey(index: Int, key: String): String = "$index:$key"

    /**
     * The editor kind of a parameter of metadata kind [kind] and guest type [type] (MS4-53, owner
     * decision 6), or null when it is no value prop (a slot, an event, the modifier, an unsupported
     * parameter). `horizontal`/`vertical` are an Alignment's or an Arrangement's by their type.
     */
    internal fun propKindOf(kind: String, type: String?): PropKind? = when (kind) {
      in NOT_PROPS -> null
      "string" -> PropKind.Text
      "int", "long" -> PropKind.Int
      "boolean" -> PropKind.Bool
      "float", "double" -> PropKind.Double
      "color" -> PropKind.Color
      "dp" -> PropKind.Dp
      "textUnit" -> PropKind.TextUnit
      "shape" -> PropKind.Shape
      "alignment" -> PropKind.Alignment
      "horizontal", "vertical" -> when {
        type.orEmpty().contains(".Arrangement.") -> PropKind.Arrangement
        type.orEmpty().contains(".Alignment.") -> PropKind.Alignment
        else -> PropKind.Code
      }
      "imageVector" -> PropKind.Icon
      else -> PropKind.Code
    }

    /**
     * Reads the editor metadata [documents], one group's `<group>.editor.json` each. Two groups defining
     * one widget type or one modifier key are refused (every lookup would be ambiguous), as the
     * recognizer's catalog refuses them.
     */
    public fun parse(vararg documents: String): ComposeWidgetCatalog = read(documents.map { Json.parseToJsonElement(it).jsonObject })

    /** Reads the relay's `GET /compose-catalog` body: a JSON array of group documents. */
    public fun parseCatalog(json: String): ComposeWidgetCatalog = read(Json.parseToJsonElement(json).jsonArray.map { it.jsonObject })

    private fun read(documents: List<JsonObject>): ComposeWidgetCatalog {
      val groups = mutableListOf<String>()
      val widgets = mutableListOf<Entry>()
      val modifiers = mutableListOf<Entry>()
      for (o in documents) {
        val group = o.string("group") ?: error("editor metadata without `group`")
        groups += group
        (o["widgets"] as? JsonArray)?.forEach { w ->
          val e = entry(w.jsonObject, group)
          if (e.params.firstOrNull()?.kind != "annotatedString") widgets += e
        }
        (o["modifiers"] as? JsonArray)?.forEach { modifiers += entry(it.jsonObject, group) }
      }
      fun refuse(what: String, entries: List<Entry>, id: (Entry) -> String) {
        entries.groupBy(id).forEach { (key, es) ->
          check(es.size < 2) { "$what `$key` is defined ${es.size} times (groups ${es.map { it.group }.distinct().joinToString(" and ")})" }
        }
      }
      refuse("widget", widgets) { it.type }
      refuse("modifier", modifiers) { it.key }
      return ComposeWidgetCatalog(groups, widgets, modifiers)
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

    private fun entry(o: JsonObject, group: String): Entry = Entry(
      name = o.string("name") ?: error("editor metadata entry without `name` in group $group"),
      guest = o.string("guest") ?: error("editor metadata entry without `guest` in group $group: regenerate it"),
      tag = (o["tag"] as? JsonPrimitive)?.intOrNull ?: error("editor metadata entry without `tag` in group $group"),
      group = group,
      scope = o.string("scope"),
      receiverScope = o.string("receiverScope"),
      doc = o.string("doc"),
      optIn = (o["optIn"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty(),
      params = (o["params"] as? JsonArray).orEmpty().map { p ->
        val po = p.jsonObject
        Param(
          name = po.string("name") ?: error("editor metadata parameter without `name` in group $group"),
          kind = po.string("kind") ?: error("editor metadata parameter without `kind` in group $group"),
          type = po.string("type"),
          nullable = po.flag("nullable"),
          default = po.string("default"),
          scope = po.string("scope"),
          optional = po.flag("optional"),
          doc = po.string("doc"),
          eventArgs = (po["eventArgs"] as? JsonArray)?.map { a ->
            val ao = a.jsonObject
            EventArg(ao.string("name"), ao.string("type") ?: error("editor metadata eventArgs entry without `type` in group $group"))
          },
        )
      },
    )

    /** A value parameter's source type as the catalog's readers expect it: Kotlin's own types by simple name, a guest type by its class name. */
    private fun sourceTypeOf(p: Param): String {
      val type = p.type ?: return "Any"
      if (type.startsWith("kotlin.") && type.count { it == '.' } == 1) return type.removePrefix("kotlin.")
      // `dev.keliver.compose.foundation.layout.Arrangement.Horizontal` -> `Arrangement.Horizontal`.
      val segments = type.split('.')
      val first = segments.indexOfFirst { it.firstOrNull()?.isUpperCase() == true }
      return if (first < 0) type else segments.drop(first).joinToString(".")
    }

    /** `contentPadding` -> `Content padding`. */
    private fun label(name: String): String = buildString {
      name.forEachIndexed { i, c ->
        when {
          i == 0 -> append(c.uppercaseChar())
          c.isUpperCase() -> append(' ').append(c.lowercaseChar())
          else -> append(c)
        }
      }
    }

    /** A palette-add's starting value for a required value parameter of a scalar kind; null for the rest. */
    private fun sample(p: Param): Any? = when (p.propKind) {
      PropKind.Text -> label(p.name)
      PropKind.Int -> 0
      PropKind.Bool -> false
      PropKind.Double -> 0.0
      else -> null
    }
  }
}
