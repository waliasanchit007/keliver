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
package dev.keliver.treehouse

import androidx.compose.runtime.MutableDoubleState
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.SnapshotMutationPolicy
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.snapshots.SnapshotMutableState
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.runtime.structuralEqualityPolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The guest's saved values (a `SaveableStateRegistry`'s) as the text of a [StateSnapshot], and back.
 *
 * What it takes is what Compose's own `autoSaver` takes on Android (a `Bundle`'s types), as far as a guest has them: null, String,
 * Boolean, Char, every number, an enum's constant, lists, sets, maps, pairs, triples, arrays, and the snapshot states and collections
 * that hold them. An enum is saved as in a `Bundle`, by its class's name and its own ([savedEnumId]).
 * What it cannot take is a value whose class only the app knows, a class of the app's own. Such a value is left out (the screen
 * starts it from its `init`), the others are saved, and its type is named in [Encoded.notSaved]. The app's fix is Compose's own: a
 * `Saver`.
 *
 * The form is private to a bundle (the host never reads it, and gives it back to the same bundle only), so it has no version.
 * null, a String, a Boolean and an Int are themselves; everything else is an array that starts with its kind.
 */
internal object SavedValues {
  class Encoded(val text: String, val notSaved: List<String>)

  fun encode(values: Map<String, List<Any?>>): Encoded {
    val notSaved = LinkedHashSet<String>()
    val text = JsonObject(values.mapValues { (_, list) -> JsonArray(list.map { providedValue(it, notSaved) }) }).toString()
    return Encoded(text, notSaved.toList())
  }

  fun decode(text: String): Map<String, List<Any?>> =
    (Json.parseToJsonElement(text) as JsonObject).mapValues { (_, list) -> (list as JsonArray).map(::restoredValue) }

  /** What one provider gets back: null (as if it had saved nothing) when an enum's constant in it is no longer there. */
  private fun restoredValue(element: JsonElement): Any? = try {
    value(element)
  } catch (_: NoSuchConstant) {
    null
  }

  /** What one provider gave: itself, or null (as if it had saved nothing) when it holds something that cannot be saved. */
  private fun providedValue(value: Any?, notSaved: MutableSet<String>): JsonElement = try {
    element(value)
  } catch (e: CannotSave) {
    if (value is Map<*, *> && value.values.all(::isSavedByARegistry)) {
      stateHolder(value, notSaved)
    } else {
      notSaved += e.type
      JsonNull
    }
  }

  /**
   * A `SaveableStateHolder`'s value (a back stack's screens): what each of its keys saved, in the form of a map of maps. A value in
   * it that cannot be saved is left out alone; the rest of the screens' state must not go with it.
   */
  private fun stateHolder(value: Map<*, *>, notSaved: MutableSet<String>): JsonElement {
    val screens = value.entries.flatMap { (key, saved) ->
      val registry = (saved as Map<*, *>).entries.flatMap { (name, list) ->
        listOf(element(name), tagged("l", (list as List<*>).map { providedValue(it, notSaved) }))
      }
      listOf(keyElement(key, notSaved), tagged("m", registry))
    }
    return tagged("m", screens)
  }

  /** A holder's key that cannot be saved: null, which no screen asks for. */
  private fun keyElement(key: Any?, notSaved: MutableSet<String>): JsonElement = try {
    element(key)
  } catch (e: CannotSave) {
    notSaved += e.type
    JsonNull
  }

  /**
   * Whether this is what a `SaveableStateRegistry` saved: lists by the keys `rememberSaveable` makes (a hash in base 36), or
   * Keliver's own. A map of the app's that only looks like it must be saved whole or not at all: a null among its values would crash
   * the screen that reads it, which is worse than state that is not there.
   */
  private fun isSavedByARegistry(value: Any?): Boolean = value is Map<*, *> &&
    value.all { (key, list) ->
      key is String && list is List<*> && (key.startsWith("keliver.") || (key.length >= 4 && key.toLongOrNull(36) != null))
    }

  private fun element(value: Any?): JsonElement = when (value) {
    null -> JsonNull

    is String -> JsonPrimitive(value)

    is Boolean -> JsonPrimitive(value)

    is Long -> tagged("L", number(value))

    // In Kotlin/JS EVERY number but a Long is an Int here, 1.5 and NaN too: only what reads back as an Int is written as one.
    is Int -> number(value).let { if (it.content.toIntOrNull() != null) JsonPrimitive(value) else tagged("d", it) }

    is Short -> tagged("s", number(value))

    is Byte -> tagged("b", number(value))

    is Double -> tagged("d", number(value))

    is Float -> tagged("f", number(value))

    is Char -> tagged("c", JsonPrimitive(value.toString()))

    is Enum<*> -> tagged("E", JsonPrimitive(enumId(value) ?: throw CannotSave(typeName(value))), JsonPrimitive(value.name))

    // The primitive states first: each is a MutableState too, and a screen reads `intValue` from what comes back.
    is MutableIntState -> tagged("SI", number(value.intValue))

    is MutableLongState -> tagged("SL", number(value.longValue))

    is MutableFloatState -> tagged("SF", number(value.floatValue))

    is MutableDoubleState -> tagged("SD", number(value.doubleValue))

    is SnapshotMutableState<*> -> tagged("S", JsonPrimitive(policyName(value.policy)), element(value.value))

    // The snapshot collections before the plain ones they also are.
    is SnapshotStateList<*> -> tagged("Sl", value.map(::element))

    is SnapshotStateSet<*> -> tagged("Se", value.map(::element))

    is SnapshotStateMap<*, *> -> tagged("Sm", value.entries.flatMap { listOf(element(it.key), element(it.value)) })

    is Pair<*, *> -> tagged("P", element(value.first), element(value.second))

    is Triple<*, *, *> -> tagged("T", element(value.first), element(value.second), element(value.third))

    is BooleanArray -> tagged("aZ", value.map { JsonPrimitive(it) })

    is ByteArray -> tagged("aB", value.map { number(it) })

    is ShortArray -> tagged("aS", value.map { number(it) })

    is IntArray -> tagged("aI", value.map { number(it) })

    is LongArray -> tagged("aL", value.map { number(it) })

    is FloatArray -> tagged("aF", value.map { number(it) })

    is DoubleArray -> tagged("aD", value.map { number(it) })

    is CharArray -> tagged("aC", JsonPrimitive(value.concatToString()))

    is Array<*> -> tagged("a", value.map(::element))

    is List<*> -> tagged("l", value.map(::element))

    is Set<*> -> tagged("e", value.map(::element))

    is Map<*, *> -> tagged("m", value.entries.flatMap { listOf(element(it.key), element(it.value)) })

    else -> throw CannotSave(typeName(value))
  }

  private fun value(element: JsonElement): Any? {
    if (element is JsonNull) return null
    if (element is JsonPrimitive) {
      if (element.isString) return element.content
      return when (element.content) {
        "true" -> true
        "false" -> false
        else -> element.content.toInt()
      }
    }
    val array = element as JsonArray
    val rest = array.drop(1)
    fun texts(): List<String> = rest.map { (it as JsonPrimitive).content }
    fun first(): String = (rest[0] as JsonPrimitive).content
    fun values(): List<Any?> = rest.map(::value)
    return when (val kind = (array[0] as JsonPrimitive).content) {
      "L" -> first().toLong()
      "s" -> first().toShort()
      "b" -> first().toByte()
      "d" -> first().toDouble()
      "f" -> first().toFloat()
      "c" -> first().single()
      "E" -> texts().let { (id, name) -> savedEnum(id, name) ?: throw NoSuchConstant() }
      "SI" -> mutableIntStateOf(first().toInt())
      "SL" -> mutableLongStateOf(first().toLong())
      "SF" -> mutableFloatStateOf(first().toFloat())
      "SD" -> mutableDoubleStateOf(first().toDouble())
      "S" -> mutableStateOf(value(rest[1]), policy(first()))
      "Sl" -> mutableStateListOf<Any?>().apply { addAll(values()) }
      "Se" -> mutableStateSetOf<Any?>().apply { addAll(values()) }
      "Sm" -> mutableStateMapOf<Any?, Any?>().apply { putAll(pairs(values())) }
      "P" -> values().let { Pair(it[0], it[1]) }
      "T" -> values().let { Triple(it[0], it[1], it[2]) }
      "aZ" -> texts().map { it == "true" }.toBooleanArray()
      "aB" -> texts().map { it.toByte() }.toByteArray()
      "aS" -> texts().map { it.toShort() }.toShortArray()
      "aI" -> texts().map { it.toInt() }.toIntArray()
      "aL" -> texts().map { it.toLong() }.toLongArray()
      "aF" -> texts().map { it.toFloat() }.toFloatArray()
      "aD" -> texts().map { it.toDouble() }.toDoubleArray()
      "aC" -> first().toCharArray()
      "a" -> values().toTypedArray()
      "l" -> ArrayList(values())
      "e" -> LinkedHashSet(values())
      "m" -> pairs(values())
      else -> error("a saved value of an unknown kind: $kind")
    }
  }

  private fun pairs(flat: List<Any?>): MutableMap<Any?, Any?> {
    val map = LinkedHashMap<Any?, Any?>()
    for (i in flat.indices step 2) map[flat[i]] = flat[i + 1]
    return map
  }

  /** As Compose on Android: a state with one of Compose's three policies is saved with it; one with a policy of the app's own is not. */
  private fun policyName(policy: SnapshotMutationPolicy<*>): String = when {
    policy === structuralEqualityPolicy<Any?>() -> "s"
    policy === referentialEqualityPolicy<Any?>() -> "r"
    policy === neverEqualPolicy<Any?>() -> "n"
    else -> throw CannotSave(OWN_POLICY)
  }

  private fun policy(name: String): SnapshotMutationPolicy<Any?> = when (name) {
    "s" -> structuralEqualityPolicy()
    "r" -> referentialEqualityPolicy()
    else -> neverEqualPolicy()
  }

  /** As text: a Long past 2^53, NaN and the infinities are not JSON numbers a guest can read back. */
  private fun number(value: Number): JsonPrimitive = JsonPrimitive(value.toString())

  private fun tagged(kind: String, vararg elements: JsonElement): JsonArray = tagged(kind, elements.asList())

  private fun tagged(kind: String, elements: List<JsonElement>): JsonArray = JsonArray(
    buildList {
      add(JsonPrimitive(kind))
      addAll(elements)
    },
  )

  /** The class's name, when it leads back to [value] itself: of two enums with one name (in two modules), the second is not saved. */
  private fun enumId(value: Enum<*>): String? = savedEnumId(value)?.takeIf { savedEnum(it, value.name) === value }

  private class CannotSave(val type: String) : Exception(type)

  private class NoSuchConstant : Exception()

  /** A type that will not be saved, and what a developer is told about it. */
  class Unsavable(val type: String, val advice: String)

  /**
   * What [value], a `rememberSaveable`'s, holds that [encode] will leave out; null when nothing. For the moment a screen first composes, so
   * a developer learns of it before a user loses something. Every `rememberSaveable` asks, so of a collection only the first element counts:
   * the others are named at the save.
   */
  fun unsavable(value: Any?): Unsavable? {
    val found = firstUnsavable(value) ?: return null
    val type = typeName(found)
    val saver = when (found) {
      is SnapshotMutableState<*> -> "use one of Compose's own policies"

      // One the build did not register: its module is another than the bundle's, which does not name it.
      is Enum<*> -> "pass a Saver: " + if (value is SnapshotMutableState<*>) {
        "rememberSaveable(stateSaver = Saver({ it.name }, { $type.valueOf(it) })) { mutableStateOf(…) }"
      } else {
        "rememberSaveable(saver = Saver({ it.name }, { $type.valueOf(it) })) { … }"
      }

      else -> "pass a Saver of the values that make it again: " + if (value is SnapshotMutableState<*>) {
        "rememberSaveable(stateSaver = listSaver({ listOf(…) }, { $type(…) })) { mutableStateOf(…) }"
      } else {
        "rememberSaveable(saver = listSaver({ listOf(…) }, { $type(…) })) { … }"
      }
    }
    return Unsavable(type, "a rememberSaveable holds $type, which cannot be saved: a rotation or a process death loses it. To keep it, $saver")
  }

  /** The first thing in [value] that [element] throws for. */
  private fun firstUnsavable(value: Any?): Any? = when (value) {
    null, is String, is Boolean, is Number, is Char -> null

    is MutableIntState, is MutableLongState, is MutableFloatState, is MutableDoubleState -> null

    is BooleanArray, is ByteArray, is ShortArray, is IntArray, is LongArray, is FloatArray, is DoubleArray, is CharArray -> null

    is Enum<*> -> if (enumId(value) != null) null else value

    is SnapshotMutableState<*> -> if (hasComposesPolicy(value)) firstUnsavable(value.value) else value

    is Pair<*, *> -> firstUnsavable(value.first) ?: firstUnsavable(value.second)

    is Triple<*, *, *> -> firstUnsavable(value.first) ?: firstUnsavable(value.second) ?: firstUnsavable(value.third)

    is Array<*> -> firstUnsavable(value.firstOrNull())

    is List<*> -> firstUnsavable(value.firstOrNull())

    is Set<*> -> firstUnsavable(value.firstOrNull())

    is Map<*, *> -> value.entries.firstOrNull()?.let { firstUnsavable(it.key) ?: firstUnsavable(it.value) }

    else -> value
  }

  private fun hasComposesPolicy(state: SnapshotMutableState<*>): Boolean = try {
    policyName(state.policy)
    true
  } catch (_: CannotSave) {
    false
  }

  private fun typeName(value: Any): String =
    if (value is SnapshotMutableState<*>) OWN_POLICY else value::class.simpleName ?: "an anonymous class"

  private const val OWN_POLICY = "a MutableState with a SnapshotMutationPolicy of its own"
}
