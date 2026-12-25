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

// An app's tests: the JVM finds a class by its name, so nothing is registered here.

internal actual fun savedEnumId(value: Enum<*>): String? = value.declaringJavaClass.name

internal actual fun savedEnum(id: String, name: String): Enum<*>? = try {
  Class.forName(id).enumConstants?.firstOrNull { (it as Enum<*>).name == name } as Enum<*>?
} catch (_: ClassNotFoundException) {
  null
}
