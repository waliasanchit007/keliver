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

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.ingest.Recognizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * MS4-29 (slot parameter): `Scaffold { padding -> … }` read by portal-ingest and drawn by [ComposeCanvas]: the canvas gives the content
 * the value its own Scaffold passes, so the protocol equals the compiled twin's (the same source as guest code), whatever the author
 * calls the parameter.
 */
class CanvasSlotParameterTest {
  private val header = """
    package dev.keliver.portal.compose.render.cases

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.foundation.layout.padding
    import dev.keliver.compose.foundation.lazy.LazyColumn
    import dev.keliver.compose.foundation.lazy.items
    import dev.keliver.compose.material3.Scaffold
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Modifier

  """.trimIndent()

  /** The padding handle is numbered by a counter of the whole process: both captures start it at 1. */
  private fun resetPaddingHandles() {
    val next = Class.forName("dev.keliver.compose.foundation.layout.HostPaddingValues").getDeclaredField("next")
    next.isAccessible = true
    next.setInt(null, 1)
  }

  private fun rawCount(n: DocNode): Int = (if (n is DocNode.RawCode) 1 else 0) + ((n as? DocNode.Widget)?.children.orEmpty().sumOf { rawCount(it) })

  private fun assertEqualToCompiled(body: String, compiled: @Composable () -> Unit) {
    val rec = assertNotNull(Recognizer.recognize("Case.kt", header + "\n" + body, asComponent = true), "the recognizer reads the case")
    assertEquals(emptyList(), rec.rawReasons, "ingest reads the case with no RawCode reason")
    assertEquals(0, rawCount(rec.root), "no RawCode node")
    val problems = mutableListOf<String>()
    resetPaddingHandles()
    val canvas = GuestWire { ComposeCanvas(rec.root, testEnv(bind = { null }, problem = { problems += it })) }
    val actual = try {
      canvas.take()
    } finally {
      canvas.cancel()
    }
    assertEquals(emptyList(), problems, "the canvas draws the case with nothing reported")
    resetPaddingHandles()
    val twin = GuestWire { compiled() }
    val expected = try {
      twin.take()
    } finally {
      twin.cancel()
    }
    assertTrue(expected.length > 20, "the compiled twin sent something")
    // The owner's measured-padding handle (1), reached by the content as a modifier's or a list's argument.
    assertTrue("\"value\":1}" in expected || "\"paddingValues\":1" in expected || "\"tag\":11,\"value\":1" in expected, "the compiled twin sends the padding handle")
    assertEquals(expected, actual, "the canvas sends the compiled twin's protocol")
  }

  @Test fun aRenamedParameterReachesAModifier() = assertEqualToCompiled(
    """
    @Composable
    fun Case() {
      Scaffold { inner ->
        Column(Modifier.padding(inner)) { Text("body") }
      }
    }
    """.trimIndent(),
  ) {
    Scaffold { inner ->
      Column(Modifier.padding(inner)) { Text("body") }
    }
  }

  @Test fun theImplicitItReachesAModifier() = assertEqualToCompiled(
    """
    @Composable
    fun Case() {
      Scaffold { Column(Modifier.padding(it)) { Text("body") } }
    }
    """.trimIndent(),
  ) {
    Scaffold { Column(Modifier.padding(it)) { Text("body") } }
  }

  @Test fun theParameterReachesAListsContentPadding() = assertEqualToCompiled(
    """
    @Composable
    fun Case() {
      Scaffold { innerPadding ->
        LazyColumn(contentPadding = innerPadding) {
          items(3) { Text("Row") }
        }
      }
    }
    """.trimIndent(),
  ) {
    Scaffold { innerPadding ->
      LazyColumn(contentPadding = innerPadding) {
        items(3) { Text("Row") }
      }
    }
  }

  @Test fun anInnerScaffoldsParameterShadowsTheOuterOne() = assertEqualToCompiled(
    """
    @Composable
    fun Case() {
      Scaffold { padding ->
        Scaffold { padding -> Column(Modifier.padding(padding)) { Text("inner") } }
      }
    }
    """.trimIndent(),
  ) {
    Scaffold { padding ->
      Scaffold { padding -> Column(Modifier.padding(padding)) { Text("inner") } }
    }
  }
}
