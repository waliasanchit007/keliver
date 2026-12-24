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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What only an iOS device can show, held over the sources, so that a pull request sees it without a Mac: the iOS code of the host
 * libraries and of the host templates (declared as inputs of this test in portal-relay's build.gradle).
 */
class IosHostSourceTest {
  private val roots = listOf(
    File("../keliver-treehouse-host/src/iosMain"),
    File("../keliver-treehouse-host-composeui/src/iosMain"),
    File("../keliver-compose/src/iosMain"),
    File("../scripts/templates"),
  )

  private val sources: Map<String, String> by lazy {
    roots.flatMap { root ->
      assertTrue(root.isDirectory, "$root is not here")
      root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }.associate { it.path to withoutComments(it.readText()) }
  }

  private fun withoutComments(source: String): String =
    source.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//[^\n]*"), "")

  /**
   * A display link runs in the main loop's common modes. One added to the loop's CURRENT mode while a native scroll moves
   * (`UITrackingRunLoopMode`) never fires once the scroll has ended, and guest frames then stop for good.
   */
  @Test
  fun everyDisplayLinkRunsInTheCommonModes() {
    val calls = sources.flatMap { (path, text) ->
      Regex("""(?:addToRunLoop|removeFromRunLoop)\(([^()]*)\)""").findAll(text).map { path to it.groupValues[1].trim() }.toList()
    }
    assertTrue(calls.size >= 5, "found only ${calls.size} display link registrations: $calls")
    assertEquals(emptyList(), calls.filterNot { "NSRunLoop.mainRunLoop" in it.second && "NSRunLoopCommonModes" in it.second })
    assertEquals(emptyList(), sources.filter { "currentRunLoop.currentMode" in it.value }.keys.toList())
  }
}
