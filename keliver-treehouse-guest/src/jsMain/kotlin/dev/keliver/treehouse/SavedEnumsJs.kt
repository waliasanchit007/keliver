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

import kotlin.reflect.KClass

private class SavedEnum(val id: String, val type: KClass<out Enum<*>>, values: () -> Array<out Enum<*>>) {
  val constants by lazy(LazyThreadSafetyMode.NONE, values)
}

private val savedEnums = mutableListOf<SavedEnum>()

/**
 * Not for an app to call. The compiler plugin that `dev.keliver.compose-manifest` applies (keliver-saved-enums-compiler) adds a call
 * for each enum class of a guest's module, and for each of a library's that the module names, which runs as the bundle starts: compiled
 * Kotlin/JS has no other way from the name of an enum class to its constants. [values] makes the constants, so it is called only when
 * a value of this very enum is saved or restored.
 */
public fun registerSavedEnum(id: String, type: KClass<out Enum<*>>, values: () -> Array<out Enum<*>>): Boolean =
  savedEnums.add(SavedEnum(id, type, values))

internal actual fun savedEnumId(value: Enum<*>): String? {
  // By the class (that of a constant with a body is a subclass), never by the constants: an enum that the app has not used yet may read
  // something, count or throw as its constants are made, and that must wait for the app, as on Android.
  val found = savedEnums.firstOrNull { it.type.isInstance(value) } ?: return null
  return found.id.takeIf { registered(it) === found }
}

internal actual fun savedEnum(id: String, name: String): Enum<*>? = registered(id)?.constants?.firstOrNull { it.name == name }

/** Of two enums with one full name (in two modules) the first. */
private fun registered(id: String): SavedEnum? = savedEnums.firstOrNull { it.id == id }
