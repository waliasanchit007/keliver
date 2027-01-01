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
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Publish does not depend on one screen file, and the TODO(portal) check gets no weaker without it. */
class PublishGateTest {
  private val dir = Files.createTempDirectory("publish-gate").toFile()

  private fun screen(path: String, todo: String? = null): File = dir.resolve(path).apply {
    parentFile.mkdirs()
    val member = todo?.let { "  /** TODO(portal): implement. */\n  val $it: String get() = \"\"\n" }.orEmpty()
    writeText(
      "package app.screens\n\nimport androidx.compose.runtime.Composable\n\ninterface ${nameWithoutExtension}Bindings {\n$member}\n\n" +
        "@Composable\nfun ${nameWithoutExtension}Screen() {\n}\n",
    )
  }

  @Test fun whileTheActiveScreenExistsItAloneIsChecked() {
    val home = screen("home.kt")
    screen("detail.kt", todo = "title")
    val gate = publishGate(home, listOf(dir))
    assertTrue(gate.hasScreen)
    assertEquals(listOf(home), gate.files)
    assertEquals(emptyList(), gate.unimplemented)
  }

  @Test fun theActiveScreensTodoStillRefuses() {
    val home = screen("home.kt", todo = "title")
    assertEquals(listOf("val title: String get() = \"\""), publishGate(home, listOf(dir)).unimplemented)
  }

  @Test fun aRenamedStarterScreenStillPublishes() {
    screen("orders.kt")
    val gate = publishGate(dir.resolve("home.kt"), listOf(dir))
    assertTrue(gate.hasScreen)
    assertEquals(listOf(dir.resolve("orders.kt")), gate.files)
    assertEquals(emptyList(), gate.unimplemented)
  }

  @Test fun withoutTheActiveScreenEveryFileIsChecked() {
    screen("orders.kt")
    screen("detail.kt", todo = "title")
    screen("more/settings.kt", todo = "name")
    // A contract in a file that declares no screen is checked too.
    dir.resolve("contracts.kt").writeText("package app.screens\n\ninterface B {\n  /** TODO(portal) */\n  fun open() {}\n}\n")
    val gate = publishGate(dir.resolve("home.kt"), listOf(dir))
    assertEquals(
      listOf(
        "contracts.kt: fun open() {}",
        "detail.kt: val title: String get() = \"\"",
        "settings.kt: val name: String get() = \"\"",
      ),
      gate.unimplemented,
    )
  }

  @Test fun everyScreensDirectoryIsReadOnce() {
    screen("a/orders.kt", todo = "title")
    screen("b/detail.kt", todo = "name")
    val a = dir.resolve("a")
    val gate = publishGate(a.resolve("home.kt"), listOf(a, dir.resolve("b"), a, dir.resolve("absent")))
    assertEquals(listOf("orders.kt: val title: String get() = \"\"", "detail.kt: val name: String get() = \"\""), gate.unimplemented)
  }

  @Test fun anAppWithNoScreenHasNone() {
    assertFalse(publishGate(dir.resolve("home.kt"), listOf(dir)).hasScreen)
    assertFalse(publishGate(dir.resolve("home.kt"), listOf(dir.resolve("absent"))).hasScreen)
    // A helper with no @Composable function is not a screen.
    dir.resolve("strings.kt").writeText("package app.screens\n\nconst val TITLE = \"x\"\n")
    assertFalse(publishGate(dir.resolve("home.kt"), listOf(dir)).hasScreen)
  }
}
