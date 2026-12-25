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
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.hostLanguageTags
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-49b: the guest mirror of `androidx.compose.ui.text.intl.Locale`, a BCP-47 language tag. [current] is the device's, as the
 * host sends it (design §47).
 */
@Immutable
public class Locale(public val languageTag: String) {
  /** The language subtag (`en` of `en-US`); "" for the undetermined language (`und`), as Compose's. */
  public val language: String get() = languageTag.substringBefore('-').substringBefore('_').let { if (it == "und") "" else it }

  /** The script subtag (`Hant` of `zh-Hant-TW`), or "". */
  public val script: String get() = subtags().firstOrNull { it.length == 4 && it[0].isLetter() }?.let { it.take(1).uppercase() + it.drop(1).lowercase() } ?: ""

  /** The region subtag (`US` of `en-US`, `419` of `es-419`), or "". */
  public val region: String
    get() = subtags().firstOrNull { (it.length == 2 && it.all(Char::isLetter)) || (it.length == 3 && it.all(Char::isDigit)) }?.uppercase() ?: ""

  /** The subtags after the language, up to an extension (`-u-hc-h23`), whose parts name no script or region. */
  private fun subtags(): List<String> = languageTag.split('-', '_').drop(1).takeWhile { it.length > 1 }

  public companion object {
    /**
     * As Compose's `Locale.current`: the device's preferred language. A composable that reads it composes again when the user
     * changes it. The undetermined language (`und`) on a host that sends none.
     */
    public val current: Locale get() = LocaleList.current[0]
  }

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

    private val Undetermined = LocaleList(Locale("und"))

    /** As Compose's `LocaleList.current`: the device's languages, the preferred one first; never empty (see [Locale.current]). */
    @OptIn(RedwoodCodegenApi::class)
    public val current: LocaleList
      get() = hostLanguageTags.let { tags -> if (tags.isEmpty()) Undetermined else LocaleList(tags.map { Locale(it) }) }
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object LocaleListCodec {
  public fun toJson(value: LocaleList): JsonElement = JsonArray(value.localeList.map { JsonPrimitive(it.languageTag) })
  public fun fromJson(json: JsonElement): LocaleList = LocaleList(json.jsonArray.map { Locale(it.jsonPrimitive.content) })
}
