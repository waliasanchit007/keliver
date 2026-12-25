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

private class SavedEnum(val id: String, values: () -> Array<out Enum<*>>) {
  val constants by lazy(LazyThreadSafetyMode.NONE, values)
}

private val savedEnums = mutableListOf<SavedEnum>()

/**
 * Not for an app to call. The compiler plugin that `dev.keliver.compose-manifest` applies (keliver-saved-enums-compiler) adds a call
 * for each enum class of a guest's module, and for each of a library's that the module names, which runs as the bundle starts: compiled
 * Kotlin/JS has no other way from the name of an enum class to its constants. [values] is not called before a value is saved or restored.
 */
public fun registerSavedEnum(id: String, values: () -> Array<out Enum<*>>): Boolean = savedEnums.add(SavedEnum(id, values))

internal actual fun savedEnumId(value: Enum<*>): String? {
  fun SavedEnum.holdsValue() = constants.any { it === value }
  val simpleName = value::class.simpleName.orEmpty()
  val found = savedEnums.firstOrNull { it.id.endsWith(simpleName) && it.holdsValue() }
    // A constant with a body is of a class of its own, which has another name.
    ?: savedEnums.firstOrNull { it.holdsValue() }
  return found?.id
}

internal actual fun savedEnum(id: String, name: String): Enum<*>? =
  savedEnums.firstOrNull { it.id == id }?.constants?.firstOrNull { it.name == name }
