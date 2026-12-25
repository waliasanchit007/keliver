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

/** As a later library may have it: the compiler plugin calls the function that it knows, by its parameters, and not this one. */
@Suppress("unused", "UNUSED_PARAMETER")
fun registerSavedEnum(id: String, values: () -> Array<out Enum<*>>): Boolean = error("not the function that the plugin calls")

/** What a `rememberSaveable` that holds [value] does: asks for a `Saver`, or saves it as text and finds the constant again. */
fun savedAndBack(value: Enum<*>): String {
  SavedValues.unsavable(value)?.let { return it.advice }
  val text = SavedValues.encode(mapOf("key" to listOf(value))).text
  return if (SavedValues.decode(text).getValue("key").single() === value) "kept" else "lost"
}
