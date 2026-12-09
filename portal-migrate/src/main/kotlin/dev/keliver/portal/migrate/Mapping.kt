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
package dev.keliver.portal.migrate

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** How a legacy member maps (docs/MIGRATION_TOOL.md). */
enum class Route(val key: String) {
  /** The generated Compose API (a call, a modifier, or a few of them). */
  Generated("generated"),

  /** A hand-written extra of the generated API (the lazy-list DSL, modifier-event helpers). */
  Extras("extras"),

  /** A named app-component recipe (MS4-11), source in `migration-recipes`. */
  Recipe("recipe"),

  /** No counterpart is needed (the legacy host ignored it, or only the editor injected it): the tool drops it with a note. */
  Dropped("dropped"),
  ;

  companion object {
    fun of(key: String): Route = entries.firstOrNull { it.key == key } ?: error("unknown route '$key'")
  }
}

/** One argument the tool emits for a legacy widget or modifier call (the table's `convert.args`). */
data class ArgRule(
  /** The legacy property (a widget's, or a modifier's constructor parameter). */
  val from: String,
  /** The generated parameter's name, or null for a positional one. */
  val to: String?,
  /** A named value rule (see [ValueRules]); `verbatim` when absent. */
  val rule: String,
  /** What a legacy nullable argument becomes when the call omits it, or null to omit it. */
  val default: String?,
)

/** What the tool rewrites for an entry. An entry without one is reported, never guessed. */
data class Convert(
  val raw: JsonObject,
) {
  val fn: String? get() = raw.str("fn")
  val modifier: String? get() = raw.str("modifier")
  val layoutModifier: String? get() = raw.str("layoutModifier")
  val recipe: String? get() = raw.str("recipe")
  val layout: String? get() = raw.str("layout")
  val label: String? get() = raw.str("label")

  /** The generated parameter a `label` property goes into as `{ Text(..) }` (instead of the trailing content slot). */
  val labelSlot: String? get() = raw.str("labelSlot")

  /** A difference from the legacy widget the converted call carries a note about (printed once per call). */
  val note: String? get() = raw.str("note")

  /** A widget whose conversion needs code (several slots, a literal rule): the name of its converter in the tool. */
  val special: String? get() = raw.str("special")
  val trailing: String? get() = raw.str("trailing")
  val imports: List<String> get() = raw["imports"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
  val unconverted: Set<String> get() = raw["unconverted"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
  fun flag(name: String): Boolean = raw[name]?.jsonPrimitive?.booleanOrNull == true
  val args: List<ArgRule>
    get() = raw["args"]?.jsonArray.orEmpty().map {
      val o = it.jsonObject
      ArgRule(
        from = o.str("from")!!,
        to = o.str("to"),
        rule = o.str("rule") ?: "verbatim",
        default = o.str("default"),
      )
    }
}

data class Entry(
  val schema: String,
  val member: String,
  val kind: String,
  val route: Route,
  val recipe: String?,
  val pending: String?,
  val imports: List<String>,
  val generated: List<String>,
  val rule: String,
  val convert: Convert?,
  /** The legacy constructor parameters in order (`legacy-params.json`): what a positional argument means (M7). */
  val params: List<String> = emptyList(),
  /** Why the tool leaves this member to a person even though its target compiles (shown in the report), or null. */
  val reported: String? = null,
) {
  /** `KeliverMaterial.Text`: the key a schema member is looked up by (two schemas both have a `Size`). */
  val key: String get() = "$schema.$member"
}

/** The checked-in table: [entries] in file order, with its keys unique. */
class MappingTable(
  val recipesPackage: String,
  val entries: List<Entry>,
) {
  private val byKey = entries.associateBy { it.key }
  operator fun get(schema: String, member: String): Entry? = byKey["$schema.$member"]

  companion object {
    const val RESOURCE = "/dev/keliver/migrate/legacy-members.json"
    const val PARAMS_RESOURCE = "/dev/keliver/migrate/legacy-params.json"

    fun load(): MappingTable {
      val text = MappingTable::class.java.getResourceAsStream(RESOURCE)?.bufferedReader()?.readText()
        ?: error("the mapping table $RESOURCE is not on the class path")
      val params = MappingTable::class.java.getResourceAsStream(PARAMS_RESOURCE)?.bufferedReader()?.readText()
        ?: error("the parameter orders $PARAMS_RESOURCE are not on the class path")
      return parse(text, params)
    }

    /** The legacy parameter orders by `Schema.Member`, from `legacy-params.json`. */
    fun parseParams(text: String): Map<String, List<String>> =
      Json.parseToJsonElement(text).jsonObject.mapValues { (_, v) -> v.jsonArray.map { it.jsonPrimitive.content } }

    fun parse(text: String, paramsText: String? = null): MappingTable {
      val orders = paramsText?.let(::parseParams).orEmpty()
      val root = Json.parseToJsonElement(text).jsonObject
      val entries = root.getValue("entries").jsonArray.map { e ->
        val o = e.jsonObject
        Entry(
          schema = o.str("schema")!!,
          member = o.str("member")!!,
          kind = o.str("kind")!!,
          route = Route.of(o.str("route")!!),
          recipe = o.str("recipe"),
          pending = o.str("pending"),
          imports = o.strings("imports"),
          generated = o.strings("generated"),
          rule = o.str("rule") ?: "",
          convert = o["convert"]?.jsonObject?.let(::Convert),
          params = orders["${o.str("schema")}.${o.str("member")}"].orEmpty(),
          reported = o.str("reported"),
        )
      }
      val duplicates = entries.groupBy { it.key }.filterValues { it.size > 1 }.keys
      require(duplicates.isEmpty()) { "the mapping table has duplicate entries: $duplicates" }
      return MappingTable(root.getValue("recipesPackage").jsonPrimitive.content, entries)
    }
  }
}

private fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.strings(name: String): List<String> =
  (this[name] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }

@Suppress("unused")
private fun JsonElement.asObject(): JsonObject = jsonObject
