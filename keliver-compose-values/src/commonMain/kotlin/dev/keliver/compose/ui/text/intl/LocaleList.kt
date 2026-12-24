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
package dev.keliver.compose.ui.text.intl

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-49b: the guest mirror of `androidx.compose.ui.text.intl.Locale`, a BCP-47 language tag. `Locale.current` (the
 * device's locale, a host fact) is not mirrored: name the tag.
 */
@Immutable
public class Locale(public val languageTag: String) {
  /** The language subtag (`en` of `en-US`). */
  public val language: String get() = languageTag.substringBefore('-').substringBefore('_')

  public fun toLanguageTag(): String = languageTag

  override fun equals(other: Any?): Boolean = other is Locale && other.languageTag == languageTag
  override fun hashCode(): Int = languageTag.hashCode()
  override fun toString(): String = languageTag
}

/**
 * MS4-49b: the guest mirror of `androidx.compose.ui.text.intl.LocaleList`: the locales in priority order. Wire: the
 * array of language tags.
 */
@Immutable
public class LocaleList(public val localeList: List<Locale>) : Collection<Locale> by localeList {
  public constructor(vararg locales: Locale) : this(locales.toList())

  /** Comma-separated language tags, as Compose's `LocaleList(languageTags: String)`. */
  public constructor(languageTags: String) : this(languageTags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { Locale(it) })

  public operator fun get(i: Int): Locale = localeList[i]

  override fun equals(other: Any?): Boolean = other is LocaleList && other.localeList == localeList
  override fun hashCode(): Int = localeList.hashCode()
  override fun toString(): String = "LocaleList(localeList=$localeList)"

  public companion object {
    public val Empty: LocaleList = LocaleList(emptyList())
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object LocaleListCodec {
  public fun toJson(value: LocaleList): JsonElement = JsonArray(value.localeList.map { JsonPrimitive(it.languageTag) })
  public fun fromJson(json: JsonElement): LocaleList = LocaleList(json.jsonArray.map { Locale(it.jsonPrimitive.content) })
}
