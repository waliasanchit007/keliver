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

import dev.keliver.portal.kotlinStringLiteral
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression

/**
 * MS4-17i (docs/COMPOSE_GENERATOR_DESIGN.md §31 and §34): the editor's reading of a `Modifier.semantics { … }` block.
 *
 * The guest records the block's calls on its `SemanticsPropertyReceiver` mirror as a JSON array of commands
 * (`{"c":920,"a":{"contentDescription":"x"}}`, `c` the lock tag of the setter or function in `values.lock.json`) and the host
 * replays them. The document keeps exactly that array as the value of the modifier's `properties` argument, so it is the
 * wire the device receives; the source is read into it and spelled back from it. A block is read when every statement is a
 * recorded setter (`name = <value>`) or function (`name(args)`) of this table with an argument the value table reads; any other
 * statement (a read, a condition, a callback member, a state read) leaves the whole modifier, so its node, RawCode with the
 * reason. A test checks every tag below against `values.lock.json`, so a lock change cannot make this table lie.
 */
internal object SemanticsBlocks {
  const val PKG = "dev.keliver.compose.ui.semantics"

  /** The pseudo value type of a semantics modifier's `properties` argument: the recorded commands as JSON. */
  const val BLOCK_TYPE = "$PKG.SemanticsBlock"
  private const val ROLE = "$PKG.Role"

  private const val CALLS = "dev.keliver.calls.compose"

  /** A recorded property setter: its lock tag and the guest type of the value (the wire key is the property's name). */
  class Setter(val name: String, val tag: Int, val type: String)

  /** A recorded `Unit` function: its lock tag and parameters (name, guest type); the wire key of each is its name. */
  class Fn(val name: String, val tag: Int, val params: List<Pair<String, String>> = emptyList())

  val setters: List<Setter> = listOf(
    Setter("collectionInfo", 917, "$CALLS.ui.semantics.CollectionInfo"),
    Setter("collectionItemInfo", 918, "$CALLS.ui.semantics.CollectionItemInfo"),
    Setter("contentDataType", 919, "$CALLS.ui.autofill.ContentDataType"),
    Setter("contentDescription", 920, "kotlin.String"),
    Setter("contentType", 921, "$CALLS.ui.autofill.ContentType"),
    Setter("editableText", 922, "$CALLS.ui.text.AnnotatedString"),
    Setter("focused", 923, "kotlin.Boolean"),
    Setter("imeAction", 924, "$CALLS.ui.text.input.ImeAction"),
    Setter("inputText", 925, "$CALLS.ui.text.AnnotatedString"),
    Setter("isContainer", 927, "kotlin.Boolean"),
    Setter("isEditable", 928, "kotlin.Boolean"),
    Setter("isSensitiveData", 929, "kotlin.Boolean"),
    Setter("isShowingTextSubstitution", 930, "kotlin.Boolean"),
    Setter("isTraversalGroup", 931, "kotlin.Boolean"),
    Setter("liveRegion", 932, "$CALLS.ui.semantics.LiveRegionMode"),
    Setter("maxTextLength", 933, "kotlin.Int"),
    Setter("paneTitle", 934, "kotlin.String"),
    Setter("progressBarRangeInfo", 935, "$CALLS.ui.semantics.ProgressBarRangeInfo"),
    Setter("role", 936, ROLE),
    Setter("selected", 937, "kotlin.Boolean"),
    Setter("stateDescription", 939, "kotlin.String"),
    Setter("testTag", 940, "kotlin.String"),
    Setter("text", 941, "$CALLS.ui.text.AnnotatedString"),
    Setter("traversalIndex", 945, "kotlin.Float"),
  )

  val functions: List<Fn> = listOf(
    Fn("heading", 946),
    Fn("textEntryKey", 947),
    Fn("disabled", 948),
    Fn("invisibleToUser", 949),
    Fn("hideFromAccessibility", 950),
    Fn("popup", 951),
    Fn("dialog", 952),
    Fn("password", 953),
    Fn("error", 954, listOf("description" to "kotlin.String")),
    Fn("selectableGroup", 955),
  )

  private val setterByName = setters.associateBy { it.name }
  private val setterByTag = setters.associateBy { it.tag }
  private val functionByName = functions.associateBy { it.name }
  private val functionByTag = functions.associateBy { it.tag }

  private val roles = listOf("Button", "Checkbox", "Switch", "RadioButton", "Tab", "Image", "DropdownList", "ValuePicker", "Carousel")

  /** The block [lambda] as its recorded commands, or why it is not one the editor reads. */
  fun read(lambda: KtLambdaExpression): ComposeValues.Read {
    val commands = mutableListOf<JsonElement>()
    for (st in lambda.bodyExpression?.statements.orEmpty()) {
      val shown = "`${st.text.oneLine()}`"
      when {
        st is KtBinaryExpression && st.operationToken == KtTokens.EQ -> {
          val name = (st.left as? KtNameReferenceExpression)?.getReferencedName()
            ?: return ComposeValues.Read.No("$shown is not a property assignment")
          val setter = setterByName[name]
            ?: return ComposeValues.Read.No("$shown: `$name` is not a semantics property the editor reads (a callback member, a read or a property outside the recorded set)")
          val value = st.right ?: return ComposeValues.Read.No("$shown has no value")
          val json = argument(value, setter.type)
            ?: return ComposeValues.Read.No("$shown: the value is not a ${setter.type.substringAfterLast('.')} the ED0 value table reads")
          commands += command(setter.tag, mapOf(setter.name to json))
        }
        st is KtCallExpression && st.lambdaArguments.isEmpty() -> {
          val name = (st.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            ?: return ComposeValues.Read.No("$shown is not a semantics function call")
          val fn = functionByName[name]
            ?: return ComposeValues.Read.No("$shown: `$name(…)` is not a semantics function the editor reads (a callback member or a function outside the recorded set)")
          if (st.valueArguments.size > fn.params.size) return ComposeValues.Read.No("$shown takes ${fn.params.size} arguments")
          val args = mutableMapOf<String, JsonElement>()
          for ((i, a) in st.valueArguments.withIndex()) {
            val (pname, ptype) = a.getArgumentName()?.asName?.asString()?.let { n -> fn.params.firstOrNull { it.first == n } } ?: fn.params[i]
            val e = a.getArgumentExpression() ?: return ComposeValues.Read.No("$shown has an empty argument")
            args[pname] = argument(e, ptype) ?: return ComposeValues.Read.No("$shown: `$pname` is not a ${ptype.substringAfterLast('.')} the ED0 value table reads")
          }
          if (fn.params.any { it.first !in args }) return ComposeValues.Read.No("$shown needs ${fn.params.joinToString { "`${it.first}`" }}")
          commands += command(fn.tag, args)
        }
        else -> return ComposeValues.Read.No("$shown is not a recorded semantics setter (`name = value`) or function (`name()`)")
      }
    }
    return ComposeValues.Read.Ok(Json.encodeToString(JsonElement.serializer(), JsonArray(commands)))
  }

  private fun command(tag: Int, args: Map<String, JsonElement>): JsonElement = buildJsonObject {
    put("c", JsonPrimitive(tag))
    if (args.isNotEmpty()) put("a", JsonObject(args))
  }

  private fun argument(e: org.jetbrains.kotlin.psi.KtExpression, type: String): JsonElement? {
    if (type == ROLE) {
      val p = e.text.trim().split('.')
      val i = roles.indexOf(p.lastOrNull()).takeIf { p.size == 2 && p[0] == "Role" } ?: return null
      return JsonPrimitive(i)
    }
    return ComposeValues.encodeArgument(e, type)
  }

  /** The block's Kotlin `{ … }` from its recorded [json] commands, and the imports it needs; throws when a command is not in the table. */
  fun spell(json: String): ComposeValues.Spelled {
    val imports = linkedSetOf<String>()
    val statements = Json.parseToJsonElement(json).jsonArray.map { c ->
      val o = c.jsonObject
      val tag = o.getValue("c").jsonPrimitive.int
      val args = o["a"]?.jsonObject ?: JsonObject(emptyMap())
      val setter = setterByTag[tag]
      if (setter != null) {
        imports += "$PKG.${setter.name}"
        "${setter.name} = ${value(setter.type, args.getValue(setter.name), imports)}"
      } else {
        val fn = functionByTag[tag] ?: error("semantics command $tag is not one the editor spells")
        imports += "$PKG.${fn.name}"
        "${fn.name}(${fn.params.joinToString(", ") { (n, t) -> value(t, args.getValue(n), imports) }})"
      }
    }
    return ComposeValues.Spelled(if (statements.isEmpty()) "{}" else "{ ${statements.joinToString("; ")} }", imports)
  }

  internal fun value(type: String, json: JsonElement, imports: MutableSet<String>): String = when (type) {
    "kotlin.String" -> kotlinStringLiteral(json.jsonPrimitive.content)
    "kotlin.Boolean" -> json.jsonPrimitive.boolean.toString()
    "kotlin.Int" -> json.jsonPrimitive.int.toString()
    "kotlin.Float" -> json.jsonPrimitive.float.let { f -> if (f == f.toInt().toFloat()) "${f.toInt()}f" else "${f}f" }
    ROLE -> "Role.${roles.getOrNull(json.jsonPrimitive.int) ?: error("role ${json.jsonPrimitive.int} is not one the editor spells")}".also { imports += "$PKG.Role" }
    else -> ComposeValues.spell(type, Json.encodeToString(JsonElement.serializer(), json)).also { imports += it.imports }.text
  }
}
