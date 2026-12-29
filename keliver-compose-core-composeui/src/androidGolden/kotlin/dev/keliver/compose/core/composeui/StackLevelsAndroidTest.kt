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

import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import dev.keliver.protocol.host.TreeWeights
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * What one level of a widget kind costs Android's main thread, in a debuggable build (never measured before; the limit takes 8 MB
 * there, TreeWeights). For each kind it draws the levels that reach [TreeWeights.MAX_TREE_WEIGHT], which must fit, then nests more
 * and more until the stack ends. Each try is logged first (tag `stack-levels`), so when an overflow ends the process instead of
 * reaching the test, the last "trying" line is the size that did not fit. Run one method per process.
 *
 * A measurement, not a check that runs anywhere by itself: it is skipped unless the runner argument `stackLevels` is `true`.
 *
 *     ./gradlew :keliver-compose-core-composeui:connectedDebugAndroidTest -DRELEASE_SIGNING_ENABLED=false \
 *       -Pandroid.testInstrumentationRunnerArguments.stackLevels=true \
 *       -Pandroid.testInstrumentationRunnerArguments.class=dev.keliver.compose.core.composeui.StackLevelsAndroidTest#box
 *     adb logcat -d -s stack-levels
 *
 * (and the same with each other method).
 *
 * [everyKindAtTheLimit] instead draws every kind of [NestedLevels.kinds] at the limit, once each, in one process:
 * `-Pandroid.testInstrumentationRunnerArguments.class=dev.keliver.compose.core.composeui.StackLevelsAndroidTest#everyKindAtTheLimit`.
 *
 * `layers`, `clips` and `rotations` are the regression for Android's drawing thread (libhwui's RenderThread, a stack of about
 * 1 MB, one frame of recursion per nested drawing layer: 214 draw on Android 15, 235 end the process). Weighed by layer
 * (TreeWeights.LAYER_WEIGHT), each must draw at the limit; with the old weight of 3 an element, 280 clips weighed 1,064 and ended
 * the app under the limit of 1,134.
 */
class StackLevelsAndroidTest {
  private fun measure(kind: String) {
    assumeTrue(
      "a measurement: pass -Pandroid.testInstrumentationRunnerArguments.stackLevels=true",
      InstrumentationRegistry.getArguments().getString("stackLevels") == "true",
    )
    val one = NestedLevels.draw(kind, 1)
    // Weighed with the drawing layers, as the host adapter weighs the level (a clip or graphicsLayer element 11, a plain one 3).
    val perLevel = one.weightPerLevel

    // A path is the root, the levels and the marker text at the end.
    fun weight(levels: Int) = 2 * TreeWeights.WIDGET_WEIGHT + levels * perLevel
    val atLimit = (TreeWeights.MAX_TREE_WEIGHT - 2 * TreeWeights.WIDGET_WEIGHT) / perLevel
    log(
      "$kind: ${one.nodesPerLevel} nodes and ${one.elementsPerLevel} elements a level, weight $perLevel (with layers); the limit " +
        "${TreeWeights.MAX_TREE_WEIGHT} is $atLimit levels; drawn on the main thread: ${Looper.getMainLooper().thread.name}",
    )

    log("$kind: trying $atLimit (weight ${weight(atLimit)}, the limit)")
    val drawn = NestedLevels.draw(kind, atLimit)
    assertTrue("$kind at $atLimit levels: ${drawn.refused}, shown ${drawn.markerShown}", drawn.refused == null && drawn.markerShown)
    log("$kind: fits $atLimit (weight ${weight(atLimit)})")

    var fits = atLimit
    var levels = atLimit
    while (levels < 20_000) {
      levels = (levels * 11 / 10).coerceAtLeast(levels + 1)
      log("$kind: trying $levels (weight ${weight(levels)})")
      val result = runCatching { NestedLevels.draw(kind, levels) }
      val overflow = generateSequence(result.exceptionOrNull()) { it.cause }.firstOrNull { it is StackOverflowError }
      val tried = result.getOrNull()
      if (overflow != null || tried == null || tried.refused != null || !tried.markerShown) {
        val why = overflow ?: result.exceptionOrNull() ?: tried?.refused ?: "the marker did not draw"
        log(
          "$kind: the stack ends between $fits and $levels levels (weight ${weight(fits)} to ${weight(levels)}): $why; " +
            "about ${8L * 1024 * 1024 / levels} bytes a level, ${8L * 1024 * 1024 / weight(levels)} a unit, of 8 MB",
        )
        return
      }
      fits = levels
      log("$kind: fits $levels (weight ${weight(levels)})")
    }
    log("$kind: 20,000 levels fit (weight ${weight(fits)})")
  }

  private fun log(message: String) {
    Log.i("stack-levels", message)
  }

  /**
   * Kinds that cannot be nested to the limit in this test, most of them because it takes too long, by name, with the most levels
   * drawn instead (the Compose test gives up after a minute). A search bar in a search bar's input field multiplies the time at each level: on the JVM 14 levels took 2 s, 16 took
   * 20 s and 18 more than a minute. Lazy lists, grids, pagers and carousels: 33 nested lazy lists took more than a minute; today's
   * weights keep them under 24 levels at the limit, so this bounds them only if their weight drops.
   */
  private val slowKinds: Map<String, Int> = mapOf(
    "searchBar" to 12,
    "lazyColumn" to 24,
    "lazyRow" to 24,
    "lazyVerticalGrid" to 24,
    "lazyHorizontalGrid" to 24,
    "lazyVerticalStaggeredGrid" to 24,
    "lazyHorizontalStaggeredGrid" to 24,
    "pager" to 24,
    "verticalPager" to 24,
    "horizontalMultiBrowseCarousel" to 24,
    "horizontalUncontainedCarousel" to 24,
    "horizontalCenteredHeroCarousel" to 24,
    "honest" to 24,
    // Not slow, but each level's paddings take width: with none left (at 14 levels on a 320 dp screen, at 19 on a 360 dp one)
    // Compose's segmented button starts its content's animation again at every measure and the screen never comes to rest. On a
    // screen wide enough 19 levels draw in 2 s.
    "singleChoiceSegmentedButtonRow" to 12,
    "multiChoiceSegmentedButtonRow" to 12,
  )

  /**
   * Every kind of [NestedLevels.kinds] at the limit, in one process: each must draw. A stack that ends takes the process with it, so
   * the last "trying" line names the kind. The runner argument `kinds` (names with commas between) runs only those,
   * and `levels` draws that many levels where the limit allows them (for how the time grows with the depth).
   */
  @Test fun everyKindAtTheLimit() {
    assumeTrue(
      "a measurement: pass -Pandroid.testInstrumentationRunnerArguments.stackLevels=true",
      InstrumentationRegistry.getArguments().getString("stackLevels") == "true",
    )
    val failures = mutableListOf<String>()
    val kinds = InstrumentationRegistry.getArguments().getString("kinds")?.split(',') ?: NestedLevels.kinds.keys
    val asked = InstrumentationRegistry.getArguments().getString("levels")?.toInt()
    for (kind in kinds) {
      val result = runCatching {
        val perLevel = NestedLevels.draw(kind, 1).weightPerLevel
        val atLimit = (TreeWeights.MAX_TREE_WEIGHT - 2 * TreeWeights.WIDGET_WEIGHT) / perLevel
        val levels = minOf(atLimit, asked ?: slowKinds[kind] ?: atLimit)
        val why = if (asked == null) "not drawn to the limit (slowKinds)" else "asked for fewer"
        if (levels < atLimit) log("$kind: $why, tried $levels levels instead of $atLimit")
        log("$kind: trying $levels levels at the limit (weight ${2 * TreeWeights.WIDGET_WEIGHT + levels * perLevel})")
        val start = SystemClock.elapsedRealtime()
        val drawn = NestedLevels.draw(kind, levels)
        log("$kind: $levels levels took ${SystemClock.elapsedRealtime() - start} ms")
        check(drawn.refused == null && drawn.markerShown) { "at $levels levels: ${drawn.refused}, shown ${drawn.markerShown}" }
        levels
      }
      result.fold(
        onSuccess = { log("$kind: drew $it levels") },
        onFailure = {
          log("$kind: failed: $it")
          failures += "$kind: $it"
        },
      )
    }
    log("every kind at the limit: ${kinds.size} kinds, ${failures.size} failed")
    assertTrue(failures.joinToString("\n"), failures.isEmpty())
  }

  @Test fun box() = measure("box")

  @Test fun scaffold() = measure("scaffold")

  @Test fun verticalScroll() = measure("verticalScroll")

  @Test fun layers() = measure("layers")

  @Test fun clips() = measure("clips")

  @Test fun rotations() = measure("rotations")

  @Test fun graphicsLayer() = measure("graphicsLayer")

  /** Any kind of [NestedLevels.kinds]: the runner argument `kind`. */
  @Test fun named() = measure(InstrumentationRegistry.getArguments().getString("kind") ?: "box")
}
