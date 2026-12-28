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
package dev.keliver.compose.core.composeui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.Create
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What a guest can send that makes the host's UI thread recurse once per element: many layout modifiers on one widget, and widgets
 * with modifiers nested along one path. [draw] builds such a tree under a guest's own box, as a faulty guest could send it, and
 * composes, measures, places and draws it (StackBudgetTest measures how much of it a stack holds; HostLimitsTest holds the limits).
 */
@OptIn(ExperimentalTestApi::class)
internal object DeepModifiers {
  /**
   * Under the guest's box, a path of [depth] boxes (0: the guest's box itself takes the modifiers), each with [perNode] paddings.
   * Returns what the host threw while it took the batch (its refusal), or null when it took it; then draws what it holds.
   */
  fun draw(depth: Int, perNode: Int): Throwable? {
    var refused: Throwable? = null
    runComposeUiTest {
      val host = guestOnHost { Box { Box(Modifier.padding(1.dp)) } }
      try {
        val first = Json.decodeFromString(ListSerializer(Change.serializer()), host.wire.first())
        val creates = first.filterIsInstance<Create>()
        val inner = first.filterIsInstance<ChildrenChange.Add>().first { add -> creates.any { it.id == add.id } }
        val boxTag = creates.first { it.id == inner.id }.tag
        val padding = first.filterIsInstance<ModifierChange>().first { it.elements.isNotEmpty() }.elements.first()
        val batch = ArrayList<Change>()
        // The inner box (it takes no children) takes the modifiers; a path grows from the outer one, beside the inner box.
        var parent = inner.id
        if (depth == 0) {
          batch += ModifierChange(inner.childId, List(perNode) { padding })
        } else {
          for (i in 1..depth) {
            val id = Id(1_000_000 + i)
            batch += Create(id, boxTag)
            if (perNode > 0) batch += ModifierChange(id, List(perNode) { padding })
            batch += ChildrenChange.Add(parent, inner.tag, id, 0)
            parent = id
          }
        }
        refused = runCatching { host.applyRaw(batch) }.exceptionOrNull()
        setContent { MaterialTheme { host.root.Render(null) } }
        waitForIdle()
      } finally {
        host.close()
      }
    }
    return refused
  }
}
