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
package dev.keliver.portal.ingest

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * ED0 spike (docs/ED0_SPIKE.md): the generated catalog the recogniser reads Compose-shaped code
 * against — the editor metadata `keliver-compose-generator` writes for a group
 * (`keliver-compose-gatea-schema/gatea.editor.json`): each widget overload and modifier with its
 * guest name, lock tag and every parameter in Compose's order.
 *
 * The generated product root's groups are loaded by [ComposeIngest] by default. Calls are still
 * routed by their imports, so screens without generated-group imports keep the legacy grammar.
 */
class ComposeCatalog(
  val widgets: List<Entry>,
  val modifiers: List<Entry>,
  /** MS4-17i: the `*Defaults` factories a screen may call (`ButtonDefaults.buttonColors`), with their lock tags. */
  val factories: List<Factory> = emptyList(),
) {
  /** One generated `*Defaults` factory overload: it makes the opaque guest type [returns]. */
  class Factory(
    /** The guest object (`dev.keliver.compose.material3.ButtonDefaults`). */
    val owner: String,
    val name: String,
    /** The factory's tag in the group's lock: the `f` of the wire value. */
    val tag: Int,
    val returns: String,
    val params: List<FactoryParam>,
  )

  class FactoryParam(val name: String, val tag: Int, val type: String, val nullable: Boolean, val optional: Boolean)

  private val factoriesByReturn: Map<String, List<Factory>> = factories.groupBy { it.returns }

  /** The factories whose result is the guest type [type]. */
  fun factoriesMaking(type: String): List<Factory> = factoriesByReturn[type.removeSuffix("?")].orEmpty()

  fun factoryByTag(tag: Int): Factory? = factories.firstOrNull { it.tag == tag }

  /** One generated widget overload or modifier. */
  class Entry(
    val name: String,
    /** The guest's fully qualified name (`dev.keliver.compose.material3.Text`). */
    val guest: String,
    /** The lock tag: one per overload. */
    val tag: Int,
    /** A scoped modifier's scope (`dev.keliver.compose.foundation.layout.RowScope`), else null. */
    val scope: String?,
    val params: List<Param>,
    /** The group that generated it (`core`, `coil`, `gatea`); empty when the text names none. */
    val group: String = "",
    /** The declaration's KDoc, first sentence (MS4-10), or null. */
    val doc: String? = null,
    /** Compose's opt-in markers a caller of the declaration needs (`…ExperimentalMaterial3Api`). */
    val optIn: List<String> = emptyList(),
  ) {
    /** Receiver scope for a generated scoped widget overload. */
    internal var receiverScope: String? = null

    /** A widget node's type: the guest name and the overload's tag (`…material3.Text#10`). */
    val type: String get() = "$guest#$tag"

    /** A modifier element's key in a node's modifier map, after its index (`padding#2`). */
    val key: String get() = "$name#$tag"

    val slots: List<Param> get() = params.filter { it.kind == "slot" }

    /**
     * The node keeps its slot's statements as its own children (D9's shape) when the widget has
     * exactly one slot and it is required; any other slot layout has a `slot:<name>` node per slot.
     */
    val singleContentSlot: Param? get() = slots.singleOrNull()?.takeIf { !it.optional }

    fun param(name: String): Param? = params.firstOrNull { it.name == name }

    override fun toString(): String = type
  }

  class Param(
    val name: String,
    /** `modifier`, `slot`, `event`, `unsupported`, or a value kind (`dp`, `color`, `string`, …). */
    val kind: String,
    /** A value parameter's guest type (`dev.keliver.compose.ui.unit.Dp`, `kotlin.Int`). */
    val type: String?,
    val nullable: Boolean,
    /** The default expression's source text; null = required. */
    val default: String?,
    /** A slot's receiver scope (`dev.keliver.compose.foundation.layout.RowScope`). */
    val scope: String?,
    /** A slot with a default or a nullable slot: may be absent. */
    val optional: Boolean,
    /** The parameter's KDoc (`@param`), first sentence, or null. */
    val doc: String? = null,
    /** A slot lambda's argument, from the generator's metadata (`padding`, `constraints`, `placer`, `inline`); null = the lambda takes none. */
    val slotArg: String? = null,
  ) {
    /** A call must pass it (Kotlin requires an argument for a parameter without a default, nullable or not). */
    val required: Boolean get() = when (kind) {
      "slot" -> !optional
      "modifier" -> false
      else -> default == null
    }
  }

  private val widgetsByGuest: Map<String, List<Entry>> = widgets.groupBy { it.guest }
  private val modifiersByName: Map<String, List<Entry>> = modifiers.groupBy { it.name }
  private val byType: Map<String, Entry> = widgets.associateBy { it.type }

  private val widgetsBySimpleName: Map<String, List<Entry>> = widgets.groupBy { it.guest.substringAfterLast('.') }

  /** Every widget whose guest name ends in [simpleName] (a call's callee as written, imports not resolved), or empty. */
  internal fun widgetsNamed(simpleName: String): List<Entry> = widgetsBySimpleName[simpleName].orEmpty()

  /** Every overload of the widget [guest] names, or empty. */
  fun widgetOverloads(guest: String): List<Entry> = widgetsByGuest[guest].orEmpty()

  /** The generated modifiers named [name] (overloads and scoped variants). */
  fun modifiersNamed(name: String): List<Entry> = modifiersByName[name].orEmpty()

  /** The widget a node's [type] names, or null (a legacy widget, a grammar node). */
  fun widget(type: String): Entry? = byType[type]

  /** The modifier an element key (`padding#2`) names. */
  fun modifier(key: String): Entry? = modifiers.firstOrNull { it.key == key }

  /** Whether a guest name is one this catalog generates (a widget or a top-level modifier). */
  fun isGuestName(fq: String): Boolean = fq in widgetsByGuest || modifiers.any { it.scope == null && it.guest == fq }

  companion object {
    fun parse(vararg texts: String): ComposeCatalog {
      val widgets = mutableListOf<Entry>()
      val modifiers = mutableListOf<Entry>()
      val factories = mutableListOf<Factory>()
      for (text in texts) {
        val o = Json.parseToJsonElement(text).jsonObject
        val group = o["group"]?.jsonPrimitive?.content.orEmpty()
        // MS4-49 (design §38): `Text(AnnotatedString)` and `BasicText(AnnotatedString)` are built with `buildAnnotatedString`, which
        // the editor does not read yet (MS4-29). Left out of the editor's candidates, so a `Text(…)` call still binds to the
        // String overload (or stays RawCode) exactly as before, and the palette does not offer a widget it cannot edit.
        o["widgets"]?.jsonArray?.filter { w ->
          w.jsonObject["params"]?.jsonArray?.firstOrNull()?.jsonObject?.get("kind")?.jsonPrimitive?.content != "annotatedString"
        }?.forEach { widgets += entry(it.jsonObject, group) }
        o["modifiers"]?.jsonArray?.forEach { modifiers += entry(it.jsonObject, group) }
        o["factories"]?.jsonArray?.forEach { factories += factory(it.jsonObject) }
      }
      // Two groups defining one guest name would make every call to it ambiguous (and `guest#tag` lookups collide).
      fun refuse(kind: String, entries: List<Entry>, id: (Entry) -> String) {
        entries.groupBy(id).forEach { (key, es) ->
          val groups = es.map { it.group }.distinct()
          check(groups.size < 2) { "$kind `$key` is defined by groups ${groups.joinToString(" and ")}: load one of them" }
        }
      }
      refuse("widget", widgets) { it.guest }
      refuse("modifier", modifiers) { it.key }
      // A group with a base lists no factories of its own; the prototype lists core's again (the lock's tags are shared).
      // The same tag with a different factory is a collision, refused as widgets and modifiers are; identical entries merge.
      fun Factory.identity() = "$owner.$name->$returns(" + params.joinToString(",") { "${it.name}:${it.tag}:${it.type}:${it.nullable}:${it.optional}" } + ")"
      factories.groupBy { it.tag }.forEach { (tag, fs) ->
        val ids = fs.map { it.identity() }.distinct()
        check(ids.size < 2) { "factory tag $tag is defined twice with different entries: ${ids.joinToString(" and ")}" }
      }
      return ComposeCatalog(widgets, modifiers, factories.distinctBy { it.tag })
    }

    private fun factory(o: JsonObject): Factory = Factory(
      owner = o["owner"]!!.jsonPrimitive.content,
      name = o["name"]!!.jsonPrimitive.content,
      tag = o["tag"]!!.jsonPrimitive.int,
      returns = o["returns"]!!.jsonPrimitive.content,
      params = o["params"]!!.jsonArray.map { p ->
        val po = p.jsonObject
        FactoryParam(
          po["name"]!!.jsonPrimitive.content,
          po["tag"]!!.jsonPrimitive.int,
          po["type"]!!.jsonPrimitive.content,
          po["nullable"]?.jsonPrimitive?.booleanOrNull == true,
          po["optional"]?.jsonPrimitive?.booleanOrNull == true,
        )
      },
    )

    fun load(files: List<File>): ComposeCatalog = parse(*files.map { it.readText() }.toTypedArray())

    internal fun loadProductResources(): ComposeCatalog {
      val resource = ComposeCatalog::class.java.getResourceAsStream("/compose-editor/catalog.json")
        ?: error("generated Compose catalog is missing from the portal-ingest classpath")
      val documents = resource.bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonArray }
      val generated = parse(*documents.map { it.toString() }.toTypedArray())
      // MS4-17i: the guest's hand-written semantics modifiers (the generator lists only what it generates).
      return ComposeCatalog(generated.widgets, generated.modifiers + HandModifiers.entries, generated.factories)
    }

    /**
     * The editor metadata of every group under [root] (MS4-10): each `keliver-compose-<group>-schema`
     * directory's `<group>.editor.json`, in group-name order. The default groups come from the
     * generated root schema; [groups] exists for tests that exercise an explicit group combination.
     */
    fun loadGroups(root: File, groups: Set<String>? = null): ComposeCatalog {
      val selected = groups ?: declaredProductGroups(root)
      return load(groupFiles(root).filter { it.name.removeSuffix(".editor.json") in selected })
    }

    /**
     * The groups the generated root declares. A group's name may carry hyphens (`material3-pickers`)
     * that its package segment drops (`material3pickers`): a root dependency
     * `dev.keliver.compose.<segment>.<Class>` names the ONE group whose name, hyphens removed, is
     * `<segment>`. No match, or several, fails loudly. (portal-ingest/build.gradle applies the same rule.)
     */
    internal fun declaredProductGroups(root: File): Set<String> {
      val rootJson = File(root, "keliver-compose-generator/root.json").readText()
      val dependencies = Json.parseToJsonElement(rootJson).jsonObject["dependencies"]?.jsonArray
        ?: error("generated root schema has no dependencies")
      val available = groupFiles(root).map { it.name.removeSuffix(".editor.json") }
      return dependencies.map { dependency ->
        val type = dependency.jsonObject["type"]?.jsonPrimitive?.content
          ?: error("generated root schema dependency has no type")
        val prefix = "dev.keliver.compose."
        require(type.startsWith(prefix)) { "unexpected generated root dependency: $type" }
        val segment = type.removePrefix(prefix).substringBefore('.')
        require(segment.isNotBlank()) { "generated root dependency has no group: $type" }
        val matches = available.filter { it.replace("-", "") == segment }
        check(matches.size == 1) { "root dependency $type names package segment '$segment', which matches $matches among groups $available" }
        matches.single()
      }.toSet()
    }

    /** The spike group whose widgets repeat the product groups' under other tags. */
    const val PROTOTYPE_GROUP = "gatea"

    /**
     * MS4-53 slice 2 (owner decision 7; D4 of 2026-12-12): an app's group set when its
     * `keliver.portal.json` names none (`composeGroups`): core, coil, values and icons-core. The
     * scaffolders' `--pickers` and `--overlays` add `material3-pickers` and `material3-overlays`.
     */
    val DEFAULT_APP_GROUPS: List<String> = listOf("core", "coil", "values", "icons-core")

    /** The groups an app may name that carry no widget or modifier metadata (values, icons): never in the catalog's array. */
    val NON_WIDGET_GROUPS: Set<String> = setOf("values", "icons-core", "icons-extended")

    /**
     * MS4-53 slice 2: the documents of [catalogJson] (the packaged `compose-editor/catalog.json`, one
     * per product group) that the app's group set [groups] names, as the same JSON array; null
     * [groups] is [DEFAULT_APP_GROUPS]. So an app scaffolded without `--pickers` is not offered
     * `TimeInput`. Refused (an error naming the known groups): a name that is neither a packaged group
     * nor one of [NON_WIDGET_GROUPS], a repeated name, and a set without `core` (the generated root
     * requires it).
     */
    fun appGroupDocuments(catalogJson: String, groups: List<String>?): String {
      val selected = groups ?: DEFAULT_APP_GROUPS
      val documents = Json.parseToJsonElement(catalogJson).jsonArray
      val packaged = documents.map { it.jsonObject["group"]?.jsonPrimitive?.content ?: error("packaged editor metadata without `group`") }
      val known = packaged + NON_WIDGET_GROUPS.sorted()
      val unknown = selected.filter { it !in known }
      require(unknown.isEmpty()) {
        "keliver.portal.json's composeGroups names ${unknown.joinToString { "`$it`" }}, which this relay does not know (known: ${known.joinToString()})"
      }
      require(selected.distinct().size == selected.size) { "keliver.portal.json's composeGroups names a group twice: $selected" }
      require("core" in selected) { "keliver.portal.json's composeGroups must name `core` (the generated root requires it): $selected" }
      return JsonArray(documents.filterIndexed { i, _ -> packaged[i] in selected }).toString()
    }

    /** The `<group>.editor.json` files under [root]'s `keliver-compose-*-schema` directories, by group name. */
    fun groupFiles(root: File): List<File> = root.listFiles { f -> f.isDirectory && f.name.startsWith("keliver-compose-") && f.name.endsWith("-schema") }
      .orEmpty()
      .mapNotNull { dir -> File(dir, dir.name.removePrefix("keliver-compose-").removeSuffix("-schema") + ".editor.json").takeIf { it.isFile } }
      .sortedBy { it.name }

    private fun entry(o: JsonObject, group: String): Entry {
      fun s(o: JsonObject, k: String) = o[k]?.jsonPrimitive?.content
      return Entry(
        name = s(o, "name")!!,
        guest = s(o, "guest") ?: error("editor metadata without `guest`: regenerate it (:keliver-compose-generator:generateComposeApi)"),
        tag = o["tag"]!!.jsonPrimitive.int,
        scope = s(o, "scope"),
        group = group,
        doc = s(o, "doc"),
        optIn = o["optIn"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty(),
        params = o["params"]!!.jsonArray.map { p ->
          val po = p.jsonObject
          Param(
            name = s(po, "name")!!,
            kind = s(po, "kind")!!,
            type = s(po, "type"),
            nullable = po["nullable"]?.jsonPrimitive?.booleanOrNull == true,
            default = s(po, "default"),
            scope = s(po, "scope"),
            optional = po["optional"]?.jsonPrimitive?.booleanOrNull == true,
            doc = s(po, "doc"),
            slotArg = s(po, "slotArg"),
          )
        },
      ).also { it.receiverScope = s(o, "receiverScope") }
    }
  }
}

/**
 * The generated product catalog used by default. Recognition and write-back select generated
 * entries only when the screen imports their guest declarations; other screens keep legacy routing.
 */
object ComposeIngest {
  private val override = ThreadLocal<ComposeCatalog?>()

  private val productCatalog by lazy(ComposeCatalog::loadProductResources)

  /** The product catalog, optionally overridden inside a test for a fixture catalog. */
  fun catalog(): ComposeCatalog = override.get() ?: productCatalog

  /** Runs [block] with a fixture catalog for this thread. */
  fun <T> with(catalog: ComposeCatalog, block: () -> T): T {
    val before = override.get()
    override.set(catalog)
    try {
      return block()
    } finally {
      override.set(before)
    }
  }
}
