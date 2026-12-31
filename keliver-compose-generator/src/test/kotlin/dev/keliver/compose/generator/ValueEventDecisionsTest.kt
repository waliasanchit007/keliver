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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * Design §57.1: what a guest that is behind does with each event that carries a value is a written decision. A new one fails here until
 * it has its own: is it a control's whole value, of which only the newest matters ([TypeMap.newestIsEnough]), a field's whole text
 * (`reconcileStringValue`), or handled each time, which is always safe?
 */
class ValueEventDecisionsTest {
  private val event = Regex("""(on[A-Z]\w*):\(?\(((?:[^()]|\(\))+)\)->kotlin\.Unit""")

  @Test fun eachEventWithAValueHasADecision() {
    val found = sortedSetOf<String>()
    for (lock in File(".").listFiles().orEmpty().filter { it.name.endsWith(".lock.json") }) {
      val groups = Json.parseToJsonElement(lock.readText()).jsonObject
      for (section in listOf("widgets", "modifiers")) {
        for (spec in groups[section]?.jsonObject?.keys.orEmpty()) {
          val name = spec.substringBefore('(').replace('/', '.')
          for (m in event.findAll(spec)) {
            val (param, type) = m.destructured
            val decision = when {
              TypeMap.newestIsEnough("$name(", param) -> "the newest is enough"
              param in setOf("onValueChange", "onQueryChange") && (type == "kotlin.String" || type.endsWith(".TextFieldValue")) -> "waits for the change before it"
              else -> "each, at once"
            }
            found += "$param(${type.substringBefore('<').substringAfterLast('.')}): $decision"
          }
        }
      }
    }
    assertEquals(DECISIONS, found.joinToString("\n"))
  }

  private companion object {
    val DECISIONS = """
      onCheckedChange(Boolean): each, at once
      onDismiss(SwipeToDismissBoxValue): each, at once
      onError(Error): each, at once
      onExpandedChange(Boolean): each, at once
      onGloballyPositioned(LayoutCoordinates): each, at once
      onLoading(Loading): each, at once
      onPlaced(LayoutCoordinates): each, at once
      onQueryChange(String): waits for the change before it
      onSearch(String): each, at once
      onSizeChanged(IntSize): each, at once
      onState(State): each, at once
      onSuccess(Success): each, at once
      onTextLayout(TextLayoutResult): each, at once
      onValueChange(Boolean): each, at once
      onValueChange(ClosedFloatingPointRange): the newest is enough
      onValueChange(Float): the newest is enough
      onValueChange(String): waits for the change before it
      onValueChange(TextFieldValue): waits for the change before it
    """.trimIndent()
  }
}
