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
package dev.keliver.portal.compose.render

import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.semantics.clearAndSetSemantics
import dev.keliver.compose.ui.semantics.semantics
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * MS4-30 slice 4: the three core modifiers the guest writes by hand around one wire element (`ExtraSemantics`, tag 511), which
 * portal-ingest keeps under the editor keys `testTag#511`, `semantics#511` and `clearAndSetSemantics#511`
 * (docs/COMPOSE_GENERATOR_DESIGN.md §34). The canvas calls the guest's OWN `testTag`, `semantics` and `clearAndSetSemantics`, so
 * the wire element is the guest's by construction: the document's `properties` argument is the block's recorded commands
 * (`[{"c":920,"a":{"contentDescription":"x"}}]`, SemanticsBlocks in portal-ingest), and the block replays each command onto the
 * guest's recording receiver, in order, as the compiled block's own calls recorded them.
 */

/** Appends the hand-written modifier [key] (`<name>#511`) to [m]; null when [key] is not one of them or its argument is missing or unreadable. */
internal fun applyHand(m: Modifier, key: String, a: CanvasArgs): Modifier? = when (key) {
  "testTag#511" -> a.string("tag")?.let { m.testTag(it) }
  "semantics#511" -> commands(a)?.let { c -> m.semantics(a.bool("mergeDescendants") ?: false) { replay(c) } }
  "clearAndSetSemantics#511" -> commands(a)?.let { c -> m.clearAndSetSemantics { replay(c) } }
  // NF5 B4c: keliver-nav's `revealsPrepared(kind)` marks a row for the host's reveal; it has no pixels, so the row draws as if it
  // were not there (the modifier is returned as it came).
  "revealsPrepared#519" -> m
  else -> null
}

/** The `properties` block's recorded commands, or null (reported) when the document has none or its JSON is not the recorded array. */
private fun commands(a: CanvasArgs): JsonArray? {
  val text = a.json("properties") ?: return null.also { a.problem("`properties` is missing") }
  return try {
    Json.parseToJsonElement(text).jsonArray
  } catch (e: Exception) {
    null.also { a.problem("`properties` is not the recorded commands (${e::class.simpleName}: ${e.message?.take(80)})") }
  }
}

/** Records the commands onto the guest's semantics receiver, as the compiled block's calls did (the lock tag, its arguments, a nested block). */
@OptIn(InternalCallApi::class)
private fun dev.keliver.calls.compose.ui.semantics.SemanticsPropertyReceiver.replay(commands: JsonArray) {
  for (command in commands) {
    val o = command.jsonObject
    recordCommand(o.getValue("c").jsonPrimitive.int, o["a"]?.jsonObject ?: JsonObject(emptyMap()), o["b"]?.jsonObject)
  }
}
