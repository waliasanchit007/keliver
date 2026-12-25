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

/** The name by which [savedEnum] finds [value]'s enum class again in another run of the same code; null when it would not. */
internal expect fun savedEnumId(value: Enum<*>): String?

/** The constant [name] of the enum class that [savedEnumId] named [id]; null when there is none. */
internal expect fun savedEnum(id: String, name: String): Enum<*>?
