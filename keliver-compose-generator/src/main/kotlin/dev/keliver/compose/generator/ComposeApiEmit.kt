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
package dev.keliver.compose.generator

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-23 (design §32): the `ComposeApi` constants a group's generation writes, the guest's for the bundle's
 * signed `keliver.compose` (read by keliver-gradle-plugin's `dev.keliver.compose-manifest`) and the host's for
 * its declaration (`KeliverHostFeatures.compose(KEY, LEVEL)` in the host's HostFeatures.kt).
 *
 * The files take names each run already owns (and that the modules' spotless exclusions cover), in a package of
 * their own (`<package>.api`), so no ownership rule or exclusion changes.
 */
object ComposeApiEmit {
  /** The key of the values lock in `keliver.compose` (design §30, §32); every other key is a dependency tag. */
  const val VALUES_KEY = "values"

  /** The string the plugin reads from a klib: brackets delimit it, since a klib's string tables concatenate strings. */
  fun manifestItem(key: String, level: Int): String = "keliver.compose[$key@$level]"

  /** A key as `keliver.compose` carries it: a dependency tag (1 to 2000) or [VALUES_KEY]. */
  fun checkKey(key: String) {
    require(key == VALUES_KEY || key.toIntOrNull()?.let { it in 1..2000 && it.toString() == key } == true) {
      "a keliver.compose key is a dependency tag (1 to 2000) or '$VALUES_KEY', not '$key'"
    }
  }

  /**
   * The guest's object: `<pkg>.ComposeApi` at [path] (relative to the guest root). [what] names the lock in its
   * KDoc (`group core (core.lock.json)`).
   */
  fun guest(header: String, path: String, pkg: String, what: String, key: String, level: Int): Pair<String, String> {
    checkKey(key)
    require(level >= 1) { "level $level" }
    return path to buildString {
      append(header)
      append("package $pkg\n\n")
      append("/**\n")
      append(" * What a bundle built against $what needs of its host (MS4-23, design §32). keliver-gradle-plugin's\n")
      append(" * `dev.keliver.compose-manifest` reads [MANIFEST_ITEM] from this module's klib and writes `$key@$level` into the\n")
      append(" * bundle's signed `keliver.compose`; a host whose declared level of [KEY] is below [LEVEL] refuses the bundle.\n")
      append(" * Do not reference [MANIFEST_ITEM] from other code: its value would be copied into that module's klib too\n")
      append(" * (harmless, since the highest level per key wins, but a copy that outlives an upgrade is noise).\n")
      append(" */\n")
      append("public object ComposeApi {\n")
      append("  /** This lock's key in `keliver.compose`: ${if (key == VALUES_KEY) "the values lock" else "the group's dependency tag on the root"}. */\n")
      append("  public const val KEY: String = \"$key\"\n\n")
      append("  /** The level of the lock these stubs were generated at. */\n")
      append("  public const val LEVEL: Int = $level\n\n")
      append("  /** The item the manifest step reads. */\n")
      append("  public const val MANIFEST_ITEM: String = \"${manifestItem(key, level)}\"\n")
      append("}\n")
    }
  }

  /** The host's object: `<pkg>.ComposeApi` at [path] (relative to the host root). */
  fun host(header: String, path: String, pkg: String, what: String, key: String, level: Int): Pair<String, String> {
    checkKey(key)
    require(level >= 1) { "level $level" }
    return path to buildString {
      append(header)
      append("package $pkg\n\n")
      append("/**\n")
      append(" * The level of $what these renderers were generated at (MS4-23, design §32). A host that installs them\n")
      append(" * declares it in its HostFeatures.kt with `KeliverHostFeatures.compose(ComposeApi.KEY, ComposeApi.LEVEL)`, and\n")
      append(" * its bundle gate then admits a bundle that needs at most this level of [KEY].\n")
      append(" */\n")
      append("public object ComposeApi {\n")
      append("  /** This lock's key in `keliver.compose`: ${if (key == VALUES_KEY) "the values lock" else "the group's dependency tag on the root"}. */\n")
      append("  public const val KEY: String = \"$key\"\n\n")
      append("  /** The level of the lock these renderers were generated at. */\n")
      append("  public const val LEVEL: Int = $level\n")
      append("}\n")
    }
  }

  /** `a.b.c` as a relative directory, `a/b/c`. */
  fun dir(pkg: String): String = pkg.replace('.', '/')

  /**
   * The dependency tag [schemaType] has in the root config [rootConfig] (`root.json`), or null when the root does not
   * list it (the prototype `gatea`, which gets no constants).
   */
  fun tagIn(rootConfig: File, schemaType: String): Int? {
    val o = Json.parseToJsonElement(rootConfig.readText()).jsonObject
    return o["dependencies"]?.jsonArray?.map { it.jsonObject }
      ?.firstOrNull { it.getValue("type").jsonPrimitive.content == schemaType }
      ?.getValue("tag")?.jsonPrimitive?.int
  }
}
