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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Offset as HostOffset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Size as HostSize
import androidx.compose.ui.graphics.Color as HostColor
import androidx.compose.ui.graphics.StrokeCap as HostStrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope as HostDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as HostStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.background as guestBackground
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.fillMaxSize as guestFillMaxSize
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.draw.drawBehind as guestDrawBehind
import dev.keliver.compose.ui.draw.drawWithContent as guestDrawWithContent
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.graphics.graphicsLayer as guestGraphicsLayer
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * MS4-22 (G3): the recorded draw scopes through the REAL protocol, guest and host joined by the generated
 * core group (JSON in both directions): a block the guest records crosses as the modifier's property, is
 * replayed on the host's Compose scope, and the host's laid-out size comes back as the modifier's event.
 * The pixels equal Compose drawing the same source text directly (0 differing), on one box at one place,
 * in turn (Skia antialiases by device position, so two boxes side by side would differ).
 */
class RecordedDrawTest {
  /** Review of #576, blocking 3: a block that is not a JSON array (a faulty guest) is "no recording", not an exception in composition. */
  @Test fun aBlockThatIsNotAJsonArrayIsIgnoredNotThrown() {
    assertEquals(null, parseBlock("not json {"))
    assertEquals(null, parseBlock("{\"c\":1}"))
    assertEquals(null, parseBlock(""))
    assertEquals(1, parseBlock("[{\"c\":1}]")!!.size)
  }

  private val tap = EventTap()

  /** A real Compose box that shows the guest's tree, or [native] (Compose drawing the same thing directly). */
  private class Stage(val host: GuestOnHost) {
    var side by mutableStateOf(100)
    var useNative by mutableStateOf(false)
  }

  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(4) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.start(
    side: Int = 100,
    features: Set<String> = setOf(KeliverHostFeatures.RECORDED_DRAW_1),
    native: @Composable () -> Unit,
    guest: @Composable () -> Unit,
  ): Stage {
    val stage = Stage(guestOnHost(tap) { CompositionLocalProvider(LocalHostFeatures provides features) { guest() } })
    stage.side = side
    setContent {
      CompositionLocalProvider(LocalDensity provides Density(1f)) {
        Box(Modifier.size(stage.side.dp).testTag("stage")) {
          if (stage.useNative) native() else stage.host.root.Render(null)
        }
      }
    }
    sync(stage.host)
    return stage
  }

  /** The number of pixels that differ between the guest's drawing on the host and Compose's own, in the same box. */
  private fun ComposeUiTest.differing(stage: Stage): Int {
    val guest = onNodeWithTag("stage").captureToImage().toPixelMap()
    stage.useNative = true
    waitForIdle()
    val native = onNodeWithTag("stage").captureToImage().toPixelMap()
    stage.useNative = false
    waitForIdle()
    assertEquals(guest.width, native.width)
    var differing = 0
    var painted = 0
    val background = native[0, 0]
    for (x in 0 until guest.width) {
      for (y in 0 until guest.height) {
        if (guest[x, y] != native[x, y]) differing++
        if (native[x, y] != background) painted++
      }
    }
    assertTrue(painted > 100, "the native drawing is not blank ($painted painted)")
    return differing
  }

  private fun HostDrawScope.nativeGauge(sweep: Float) {
    drawArc(
      color = HostColor.Red,
      startAngle = 135f,
      sweepAngle = sweep,
      useCenter = false,
      topLeft = HostOffset(10f, 10f),
      size = HostSize(size.width - 20f, size.height - 20f),
      style = HostStroke(width = 8f, cap = HostStrokeCap.Round),
    )
  }

  private fun DrawScope.guestGauge(sweep: Float) {
    drawArc(
      color = Color.Red,
      startAngle = 135f,
      sweepAngle = sweep,
      useCenter = false,
      topLeft = Offset(10f, 10f),
      size = Size(size.width - 20f, size.height - 20f),
      style = Stroke(width = 8f, cap = StrokeCap.Round),
    )
  }

  /** The recordings in the last batch: the modifiers' `"block"` properties. */
  private fun GuestOnHost.lastBlocks(): List<String> =
    Regex(""""block":"((?:[^"\\]|\\.)*)"""").findAll(wire.last()).map { it.groupValues[1] }.toList()

  @Test
  fun canvasThroughTheProtocolDrawsWhatComposeDrawsDirectly() = runComposeUiTest {
    val stage = start(native = { Box(Modifier.fillMaxSize().drawBehind { nativeGauge(180f) }) }) {
      Canvas(GuestModifier.guestFillMaxSize()) { guestGauge(180f) }
    }
    assertTrue(stage.host.wire.any { "\"block\"" in it }, "the recorded block is on the wire")
    assertEquals(0, differing(stage), "differing pixels")
  }

  @Test
  fun drawBehindOnAGuestBoxDrawsBehindItsContent() = runComposeUiTest {
    val stage = start(
      native = {
        Box(
          Modifier.fillMaxSize()
            .background(HostColor.Blue)
            .drawBehind { drawRect(HostColor.Yellow, size = HostSize(size.width / 2f, size.height)) },
        )
      },
    ) {
      GuestBox(
        GuestModifier.guestFillMaxSize()
          .guestBackground(Color.Blue)
          .guestDrawBehind { drawRect(Color.Yellow, size = Size(size.width / 2f, size.height)) },
      ) {}
    }
    assertEquals(0, differing(stage), "differing pixels")
  }

  /**
   * The first frame: the guest's first batch carries no recording (its `size` is not known yet), the host
   * draws nothing, and reports its size; the guest records at that size and sends again.
   */
  @Test
  fun beforeTheFirstRecordingAtTheRealSizeTheHostDrawsNothing() = runComposeUiTest {
    tap.hold = true // the host's report waits, as events wait while the guest composes
    val stage = start(native = { Box(Modifier.fillMaxSize().drawBehind { nativeGauge(180f) }) }) {
      Canvas(GuestModifier.guestFillMaxSize()) { guestGauge(180f) }
    }
    val host = stage.host
    assertEquals(listOf(""), host.lastBlocks(), "the first batch carries no recording")
    assertEquals(1, tap.sent.size, "the host reported its size, in one event")
    val blank = onNodeWithTag("stage").captureToImage().toPixelMap()
    val background = blank[0, 0]
    assertTrue((0 until blank.width).all { x -> (0 until blank.height).all { y -> blank[x, y] == background } }, "nothing is drawn yet")

    tap.release()
    sync(host)
    assertNotEquals(listOf(""), host.lastBlocks(), "the guest recorded at the real size and sent again")
    assertEquals(0, differing(stage), "differing pixels")
  }

  /**
   * Compose never runs a draw block before layout, so code that only works at a real size is ordinary: a label held inside
   * the canvas (`x.coerceIn(left, size.width - labelWidth)`) throws at the size zero. The guest's first run, before the
   * host's report, must read that as "waits for the size", not end the screen.
   */
  @Test
  fun aBlockThatOnlyWorksAtARealSizeWaitsForIt() = runComposeUiTest {
    val stage = start(
      native = {
        Box(
          Modifier.fillMaxSize().drawBehind {
            drawRect(HostColor.Red, topLeft = HostOffset(90f.coerceIn(10f, size.width - 40f), 0f), size = HostSize(40f, 40f))
          },
        )
      },
    ) {
      Canvas(GuestModifier.guestFillMaxSize()) {
        drawRect(Color.Red, topLeft = Offset(90f.coerceIn(10f, size.width - 40f), 0f), size = Size(40f, 40f))
      }
    }
    assertEquals(0, differing(stage), "differing pixels")
  }

  /** The same for `drawWithContent`. */
  @Test
  fun aContentBlockThatOnlyWorksAtARealSizeWaitsForIt() = runComposeUiTest {
    val stage = start(
      native = {
        Box(
          Modifier.fillMaxSize()
            .drawWithContent {
              drawContent()
              drawRect(HostColor.Red, topLeft = HostOffset(0f, 90f.coerceIn(10f, size.height - 40f)), size = HostSize(40f, 40f))
            },
        ) { Box(Modifier.size(20.dp).background(HostColor.Magenta)) }
      },
    ) {
      GuestBox(
        GuestModifier.guestFillMaxSize()
          .guestDrawWithContent {
            drawContent()
            drawRect(Color.Red, topLeft = Offset(0f, 90f.coerceIn(10f, size.height - 40f)), size = Size(40f, 40f))
          },
      ) { GuestBox(GuestModifier.guestSize(20.guestDp).guestBackground(Color.Magenta)) {} }
    }
    assertEquals(0, differing(stage), "differing pixels")
  }

  /** A mistake that has nothing to do with the size is still thrown at once, where it was made. */
  @Test
  fun aBlockThatFailsWithoutReadingItsSizeStillThrows() = runComposeUiTest {
    val e = assertFailsWith<IllegalStateException> {
      start(native = {}) { Canvas(GuestModifier.guestFillMaxSize()) { error("the block's own mistake") } }
    }
    assertEquals("the block's own mistake", e.message)
  }

  /** A guest state the block reads changes: the guest re-records and re-sends, and the host's canvas shows it. */
  @Test
  fun aGuestStateChangeRedrawsTheHostsCanvas() = runComposeUiTest {
    var sweep by mutableFloatStateOf(90f)
    var nativeSweep by mutableFloatStateOf(90f)
    val stage = start(native = { Box(Modifier.fillMaxSize().drawBehind { nativeGauge(nativeSweep) }) }) {
      Canvas(GuestModifier.guestFillMaxSize()) { guestGauge(sweep) }
    }
    val host = stage.host
    assertEquals(0, differing(stage), "differing pixels at 90")
    var reports = tap.sent.size // (the comparison itself re-adds the guest's tree, which reports its size again)
    val bytes = mutableListOf<Int>()
    for (next in listOf(120f, 150f, 180f, 210f)) {
      val batches = host.wire.size
      sweep = next
      nativeSweep = next
      sync(host)
      assertEquals(batches + 1, host.wire.size, "one batch for one change")
      assertEquals(reports, tap.sent.size, "a redraw sends no size report: the size did not change")
      bytes += host.wire.last().encodeToByteArray().size
      assertEquals(0, differing(stage), "differing pixels at $next")
      reports = tap.sent.size
    }
    println("MS4-22 bytes per frame, an animated Canvas (one arc, the sweep angle changing), the whole JSON batch: $bytes")
    assertTrue(bytes.all { it < 1000 }, "$bytes")
  }

  /** The host's box is resized: one report (one event), and the guest re-records with the new `size`. */
  @Test
  fun aHostResizeReRecordsWithTheNewSize() = runComposeUiTest {
    val stage = start(native = { Box(Modifier.fillMaxSize().drawBehind { nativeGauge(180f) }) }) {
      Canvas(GuestModifier.guestFillMaxSize()) { guestGauge(180f) }
    }
    val host = stage.host
    val small = host.lastBlocks().single()
    assertEquals(0, differing(stage), "differing pixels at 100")
    val reports = tap.sent.size
    val batches = host.wire.size

    stage.side = 160
    waitForIdle()
    sync(host)
    assertEquals(reports + 1, tap.sent.size, "one report for one layout change")
    assertEquals(batches + 1, host.wire.size, "the guest re-recorded and sent once")
    assertNotEquals(small, host.lastBlocks().single(), "the new recording has the new size in it")

    // Nothing changes: nothing is sent.
    sync(host)
    assertEquals(reports + 1, tap.sent.size)
    assertEquals(batches + 1, host.wire.size)
    assertEquals(0, differing(stage), "differing pixels at 160")
  }

  /**
   * The content is visible (a magenta box over the top half), so a `drawContent` that did nothing would
   * show: the guest draws yellow over the lower half first, then the content, then a circle.
   */
  @Test
  fun drawWithContentDrawsTheContentWhereTheGuestSays() = runComposeUiTest {
    val stage = start(
      native = {
        Box(
          Modifier.fillMaxSize().background(HostColor.Blue).drawWithContent {
            drawRect(HostColor.Yellow, topLeft = HostOffset(0f, size.height / 2f), size = HostSize(size.width, size.height / 2f))
            drawContent()
            drawCircle(HostColor.Red, radius = 10f, center = HostOffset(size.width / 2f, size.height / 2f))
          },
        ) { Box(Modifier.size(100.dp, 50.dp).background(HostColor.Magenta)) }
      },
    ) {
      GuestBox(
        GuestModifier.guestFillMaxSize().guestBackground(Color.Blue).guestDrawWithContent {
          drawRect(Color.Yellow, topLeft = Offset(0f, size.height / 2f), size = Size(size.width, size.height / 2f))
          drawContent()
          drawCircle(Color.Red, radius = 10f, center = Offset(size.width / 2f, size.height / 2f))
        },
      ) { GuestBox(GuestModifier.guestSize(100.guestDp, 50.guestDp).guestBackground(Color.Magenta)) {} }
    }
    assertEquals(0, differing(stage), "differing pixels")
    val map = onNodeWithTag("stage").captureToImage().toPixelMap()
    assertEquals(HostColor.Magenta, map[50, 25], "the content is drawn (a no-op drawContent leaves the blue background)")
    assertEquals(HostColor.Yellow, map[20, 80], "the guest's own drawing")
  }

  /**
   * The first frame of `drawWithContent` (it reads `size`, so it waits for the host's report): the host
   * draws the content alone, with none of the guest's drawing, and then the recording replaces it.
   */
  @Test
  fun drawWithContentShowsTheContentAloneUntilTheFirstRecording() = runComposeUiTest {
    tap.hold = true
    val stage = start(
      native = {
        Box(
          Modifier.fillMaxSize().background(HostColor.Blue).drawWithContent {
            drawRect(HostColor.Yellow, topLeft = HostOffset(0f, size.height / 2f), size = HostSize(size.width, size.height / 2f))
            drawContent()
          },
        ) { Box(Modifier.size(100.dp, 50.dp).background(HostColor.Magenta)) }
      },
    ) {
      GuestBox(
        GuestModifier.guestFillMaxSize().guestBackground(Color.Blue).guestDrawWithContent {
          drawRect(Color.Yellow, topLeft = Offset(0f, size.height / 2f), size = Size(size.width, size.height / 2f))
          drawContent()
        },
      ) { GuestBox(GuestModifier.guestSize(100.guestDp, 50.guestDp).guestBackground(Color.Magenta)) {} }
    }
    assertEquals(listOf(""), stage.host.lastBlocks(), "the first batch carries no recording")
    val first = onNodeWithTag("stage").captureToImage().toPixelMap()
    assertEquals(HostColor.Magenta, first[50, 25], "the content alone")
    assertEquals(HostColor.Blue, first[20, 80], "none of the guest's drawing yet")
    tap.release()
    sync(stage.host)
    assertEquals(0, differing(stage), "differing pixels")
    assertEquals(HostColor.Yellow, onNodeWithTag("stage").captureToImage().toPixelMap()[20, 80])
  }

  /**
   * M6: a block that never reads `size` does not wait for the host's report: it is sent in the first
   * batch and drawn at once.
   */
  @Test
  fun aBlockThatNeverReadsSizeIsSentInTheFirstBatch() = runComposeUiTest {
    tap.hold = true
    val stage = start(
      native = { Box(Modifier.fillMaxSize().drawBehind { drawRect(HostColor.Red, topLeft = HostOffset(10f, 10f), size = HostSize(50f, 50f)) }) },
    ) {
      GuestBox(GuestModifier.guestFillMaxSize().guestDrawBehind { drawRect(Color.Red, topLeft = Offset(10f, 10f), size = Size(50f, 50f)) }) {}
    }
    assertNotEquals(listOf(""), stage.host.lastBlocks(), "sent before any size report")
    assertEquals(HostColor.Red, onNodeWithTag("stage").captureToImage().toPixelMap()[30, 30], "drawn in the first frame")
    tap.release()
    sync(stage.host)
    assertEquals(0, differing(stage), "differing pixels")
  }

  /** A host that has not declared `keliver.recordedDraw@1` is sent nothing: the modifiers have no effect (and `drawWithContent` shows the content). */
  @Test
  fun aHostWithoutTheFeatureIsSentNothing() = runComposeUiTest {
    val stage = start(
      features = emptySet(),
      native = { Box(Modifier.fillMaxSize().background(HostColor.Blue)) { Box(Modifier.size(100.dp, 50.dp).background(HostColor.Magenta)) } },
    ) {
      GuestBox(
        GuestModifier.guestFillMaxSize().guestBackground(Color.Blue)
          .guestDrawBehind { drawRect(Color.Red) }
          .guestDrawWithContent { drawRect(Color.Yellow) },
      ) { GuestBox(GuestModifier.guestSize(100.guestDp, 50.guestDp).guestBackground(Color.Magenta)) {} }
    }
    assertTrue(stage.host.wire.none { "\"block\"" in it }, "no recorded block on the wire")
    assertEquals(0, differing(stage), "the host draws only what Compose draws without the modifiers")
  }

  /** The comparison itself can fail: a native drawing one pixel wider than the guest's differs. */
  @Test
  fun theComparisonDetectsADifference() = runComposeUiTest {
    val stage = start(
      native = { Box(Modifier.fillMaxSize().drawBehind { drawRect(HostColor.Red, size = HostSize(size.width / 2f + 1f, size.height)) }) },
    ) {
      GuestBox(GuestModifier.guestFillMaxSize().guestDrawBehind { drawRect(Color.Red, size = Size(size.width / 2f, size.height)) }) {}
    }
    assertTrue(differing(stage) > 0, "a one-pixel difference is counted")
  }

  /** `graphicsLayer {}` is recorded at once (at size zero) and applies before the first report: no flash of the unlayered content. */
  @Test
  fun graphicsLayerAppliesAtOnceAndAgainAtTheRealSize() = runComposeUiTest {
    tap.hold = true
    val stage = start(
      native = {
        Box(Modifier.fillMaxSize()) {
          Box(
            Modifier
              .graphicsLayer {
                alpha = 0.5f
                scaleX = 0.5f
                translationX = size.width / 4f
              }
              .size(50.dp)
              .background(HostColor.Red),
          )
        }
      },
    ) {
      GuestBox(GuestModifier.guestFillMaxSize()) {
        GuestBox(
          GuestModifier
            .guestGraphicsLayer {
              alpha = 0.5f
              scaleX = 0.5f
              translationX = size.width / 4f
            }
            .guestSize(50.guestDp)
            .guestBackground(Color.Red),
        ) {}
      }
    }
    val host = stage.host
    val first = host.lastBlocks().single()
    assertTrue(first.isNotEmpty(), "recorded at once, before any report: $first")
    tap.release()
    sync(host)
    assertNotEquals(first, host.lastBlocks().single(), "the block uses `size`, so it is recorded again at the real size")
    assertEquals(0, differing(stage), "differing pixels")
  }
}
