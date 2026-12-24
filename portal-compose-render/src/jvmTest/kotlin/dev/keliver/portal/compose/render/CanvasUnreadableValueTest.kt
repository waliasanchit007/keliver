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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.portal.compose.render

import dev.keliver.compose.ui.unit.IntSizeSerializer
import dev.keliver.portal.document.PropValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A value the host would draw harmlessly (an IntSize of another form) is still a problem on the canvas. */
class CanvasUnreadableValueTest {
  @Test fun anUnreadableIntSizeIsReportedEachTime() {
    val problems = mutableListOf<String>()
    val env = CanvasEnv(
      object : CanvasHost {
        override fun problem(message: String) {
          problems += message
        }
      },
    )
    val args = CanvasArgs(mapOf("size" to PropValue.Lit("c", s = "\"zz\"")), env, emptyMap(), "Node")

    args.value("size", IntSizeSerializer)
    args.value("size", IntSizeSerializer)

    assertEquals(2, problems.size, problems.toString())
    assertTrue(problems.all { it.startsWith("Node: `size` could not be read from the document") }, problems.toString())
  }
}
