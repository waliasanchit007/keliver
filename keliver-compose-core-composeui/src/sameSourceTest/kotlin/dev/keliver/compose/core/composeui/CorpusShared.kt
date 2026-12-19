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
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures

/*
 * The pieces of the corpus harness every platform shares: the Skiko runs (the JVM and the iOS simulator,
 * CorpusHarness.kt) and MS4-33's Android instrumented run (src/androidGolden, which compiles this file, Corpus.kt,
 * GuestHost.kt, TestRoot.kt, SemanticsOracle.kt and the generated samples: nothing Skiko-specific lives here).
 */

/**
 * One corpus sample rendered natively and as a guest (through the real protocol into the generated host
 * renderers), in one 360 x 640 dp slot: the differing pixels (-1 when the sizes differ), whether the native
 * picture drew anything, both pictures' hashes and both UNMERGED semantics trees ([SemanticsOracle]).
 */
internal class PairOutcome(
  val pixels: Int,
  val drew: Boolean,
  val nativeHash: Int,
  val guestHash: Int,
  val nativeSemantics: String,
  val guestSemantics: String,
)

/**
 * The host features the corpus's guest is told it has (MS4-05c, KNOWN_BUGS U73): `keliver.recordedDraw@1`, which every real host
 * declares. Without it a guest does not send `graphicsLayer {}`, `drawBehind {}` or `drawWithContent {}`, so the guest drew a
 * layer-scaled sample (Google's `InfiniteProgressIndicator`: three dots scaled in `graphicsLayer { scaleX = … }`) with no scale at all.
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun CorpusHostFeatures(content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1), content = content)
}

/** Each side runs this many frames, so a finite animation (a focus border, a ripple) has ended when it is captured. */
internal const val CORPUS_SETTLE = 40

/** The slot, and the window, in dp (density 1 on the Skiko runs; the device's density on Android). */
internal const val CORPUS_SLOT_WIDTH = 360
internal const val CORPUS_SLOT_HEIGHT = 640

/** What [renderPair] shows in the slot: nothing (a paused-clock sample, between the two sides), the native copy, the guest. */
internal const val SIDE_NONE = 0
internal const val SIDE_NATIVE = 1
internal const val SIDE_GUEST = 2

/**
 * MS4-05c, the paused clock: the samples that run an infinite animation (an indeterminate progress indicator, the
 * refreshing indicator, `rememberInfiniteTransition`). The picture of such a sample depends on the frame of the loop it
 * is captured at, so [renderPair] shows each side for the same number of frames from an empty slot and both are
 * captured at the same frame. This is the test clock only: no widget draws differently for it.
 * A sample is listed by its id's declaration (the part before `#`), or by the whole id for Google's samples.
 */
internal fun pausedClockSample(id: String): Boolean = id.substringBefore('#') in PAUSED_CLOCK_SAMPLES || id in PAUSED_CLOCK_SAMPLES

private val PAUSED_CLOCK_SAMPLES: Set<String> = setOf(
  "CircularProgressIndicator(modifier,color,strokeWidth,trackColor,strokeCap,gapSize)",
  "LinearProgressIndicator(modifier,color,trackColor,strokeCap,gapSize)",
  "PullToRefreshBox(isRefreshing,onRefresh,modifier,state,contentAlignment,indicator,content)",
  "google:material3/IndeterminateCircularProgressIndicatorSample",
  "google:material3/IndeterminateLinearProgressIndicatorSample",
  "google:animation-core/InfiniteProgressIndicator",
)

@Composable
internal fun CorpusTheme(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
}

/**
 * MS4-33: one line of the golden results, the same on every platform (`<id>\t<pixel verdict>\t<semantics verdict>`), so
 * the nightly's artifact lists every sample with both verdicts. A verdict is `equal`, or what differs.
 */
internal fun goldenLine(id: String, pixel: String, semantics: String): String = "${id.replace('\t', ' ')}\t$pixel\t$semantics"

/** The verdict text of a pixel comparison: `equal` or the count of differing pixels (-1: the sizes differ). */
internal fun pixelVerdict(pixels: Int): String = when {
  pixels == 0 -> "equal"
  pixels < 0 -> "differ: the pictures' sizes differ"
  else -> "differ: $pixels pixels"
}

/** The verdict text of the semantics comparison: `equal` or the oracle's exact difference. */
internal fun semanticsVerdict(difference: String): String = if (difference.isEmpty()) "equal" else "differ: $difference"
