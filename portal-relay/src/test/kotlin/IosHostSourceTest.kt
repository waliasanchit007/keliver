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

  private fun template(path: String): String = sources.getValue(File("../scripts/templates", path).path)
  private val iosHost get() = template("ios-host/src/iosMain/kotlin/MainViewController.kt")
  private val androidHost get() = template("production-host/src/main/kotlin/KeliverHost.kt")

  /**
   * Both hosts: "not loaded" (offline, with no bundle on the phone) is tried again as "no bundle" is: by Try again, by a screen
   * that opens or comes back to the front, and on iOS by the app's return. Without it the screen stayed dead until a restart.
   */
  @Test
  fun bothHostsTryAgainAfterABundleThatDidNotLoad() {
    val androidScreen = template("production-host/src/main/kotlin/KeliverScreen.kt")
    for (host in listOf(iosHost, androidHost)) {
      assertTrue("""val canTryAgain: Boolean get() = outcome == "no-bundle" || outcome == "not-loaded"""" in host)
      assertTrue(Regex("""\?\.canTryAgain == true\) start\(\)""").containsMatchIn(host), "a screen back in front does not try again")
      assertTrue("tryNotLoadedAgain()" in function(host, "fun start()"), "start() does nothing after \"not loaded\"")
    }
    assertTrue("if (s.canTryAgain) ({ Keliver.start() })" in iosHost, "iOS: no Try again")
    assertTrue("if (state.canTryAgain) ({ host.start() })" in androidScreen, "Android: no Try again")
    assertTrue("tryAgainOnReturn.watch()" in function(iosHost, "fun codeLoadFailed("), "iOS: the app's return does not try again")
  }

  /**
   * A cached first frame drawn left to right, with 12-hour times or in the phone's appearance rather than the one the app forces is a
   * wrong frame on a screen that is not: the iOS key names all three, as Android's does.
   */
  @Test
  fun theIosFrameKeyNamesTheLayoutDirectionTheHourAndTheWindowsAppearance() {
    val key = function(template("production-host/src/line-0.5/ios/KeliverPlatformFrames.kt"), "internal fun platformFrameConfiguration()")
    assertTrue("\"dir\" to if (rightToLeft)" in key, "no layout direction")
    assertTrue("dateFormatFromTemplate(\"j\"" in key, "no 12/24-hour setting")
    assertTrue("window?.rootViewController?.traitCollection" in key, "the appearance is the screen's, not the window's")
    val android = function(template("production-host/src/line-0.5/android/KeliverPlatformFrames.kt"), "internal fun platformFrameConfiguration(")
    assertTrue("dir=" in android && "h24=" in android)
  }

  /** The text of the function that starts with [signature], up to the brace that closes it. */
  private fun function(source: String, signature: String): String {
    val at = source.indexOf(signature)
    assertTrue(at >= 0, "no $signature")
    var depth = 0
    for (i in source.indexOf('{', at) until source.length) {
      if (source[i] == '{') depth++
      if (source[i] == '}' && --depth == 0) return source.substring(at, i + 1)
    }
    error("$signature is not closed")
  }
}
