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
package dev.keliver.pictures

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory
import dev.keliver.compose.core.composeui.ScopedChildren
import dev.keliver.compose.material3overlays.composeui.ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory
import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.composeui.RedwoodContent
import dev.keliver.leaks.LeakDetector
import dev.keliver.material.composeui.ComposeUiKeliverMaterialWidgetSystem
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.UiChange
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow

/** The window both sides are drawn in, in dp (density 1: a dp is a pixel). */
const val WINDOW_W = 360
const val WINDOW_H = 480

/** A rectangle in dp, edges as the semantics tree reports them (`boundsInRoot`, with the window at the origin). */
data class Box4(val left: Float, val top: Float, val right: Float, val bottom: Float) {
  val width get() = right - left
  val height get() = bottom - top
  override fun toString() = "[%.1f,%.1f,%.1f,%.1f]".format(left, top, right, bottom)
  fun maxEdgeDelta(o: Box4) = maxOf(abs(left - o.left), abs(top - o.top), abs(right - o.right), abs(bottom - o.bottom))
}

/** One text the semantics tree names, with the colour of its ink and of the ground under it (read from the picture). */
data class TextNode(val text: String, val bounds: Box4, val ink: Int, val ground: Int)

/** Everything one side of a pair tells: what is on the screen, where, and the picture. */
class Reading(
  val size: Box4,
  val texts: List<TextNode>,
  val clickables: List<Box4>,
  val picture: PixelMap,
  val image: java.awt.image.BufferedImage,
  /** The content descriptions (what a screen reader says of an icon or an image), in the tree's order. */
  val descriptions: List<String> = emptyList(),
)

/**
 * The legacy host: the real keliver-material-composeui renderers (and RedwoodLayout's, RedwoodLazyLayout's), driving a
 * legacy guest composition in this JVM through Redwood's own RedwoodContent, as a legacy host app does.
 */
@Composable
fun LegacyHost(content: @Composable () -> Unit) {
  // The library's own system constructor: it also installs the visual-modifier translator (Modifier.background(),
  // alpha(), offset(), ... on every widget) that a hand-built KeliverMaterialWidgetSystem would leave out.
  val widgetSystem = androidx.compose.runtime.remember {
    ComposeUiKeliverMaterialWidgetSystem(ImageLoader.Builder(PlatformContext.INSTANCE).build())
  }
  RedwoodContent(widgetSystem = widgetSystem, content = content)
}

/** A generated guest composition whose changes travel through the real protocol into the generated host's renderers. */
class GeneratedGuest(content: @Composable () -> Unit) {
  private val guestAdapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
  private val clock = BroadcastFrameClock()
  private val scope = CoroutineScope(Dispatchers.Unconfined + clock)
  private val composition = ProtocolRedwoodComposition(
    scope = scope,
    guestAdapter = guestAdapter,
    widgetVersion = UInt.MAX_VALUE,
    onBackPressedDispatcher = object : OnBackPressedDispatcher {
      override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
        override fun cancel() = Unit
      }
    },
    saveableStateRegistry = null,
    uiConfigurations = MutableStateFlow(UiConfiguration(density = 1.0)),
  )
  val root = ScopedChildren()
  private val protocol = KeliverComposeHostProtocol.create(kotlinx.serialization.json.Json.Default, ProtocolMismatchHandler.Throwing)
  private val hostAdapter = HostProtocolAdapter(
    guestVersion = guestRedwoodVersion,
    container = root,
    protocol = protocol,
    widgetSystem = keliverComposeWidgetSystem(
      coil = ComposeUiKeliverComposeCoilWidgetFactory(),
      material3Overlays = ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory(),
    ),
    eventSink = { event -> guestAdapter.sendEvent(event.toProtocol()) },
    leakDetector = LeakDetector.none(),
  )

  init {
    composition.setContent(content)
    pump()
  }

  fun pump() {
    clock.sendFrame(0L)
    val changes = guestAdapter.takeChanges()
    if (changes.isNotEmpty()) hostAdapter.sendChanges(changes.mapNotNull { UiChange.fromProtocol(protocol, it) })
  }

  fun close() {
    composition.cancel()
    scope.cancel()
  }
}

/** The window: the same size, theme and background for both sides; the content at the top left. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun Window(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = lightColorScheme()) {
    androidx.compose.material.MaterialTheme(colors = androidx.compose.material.lightColors()) {
      Box(Modifier.testTag("window").size(WINDOW_W.dp, WINDOW_H.dp).background(Color.White), contentAlignment = Alignment.TopStart) {
        Box(Modifier.testTag("content")) { content() }
      }
    }
  }
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.read(dialog: Boolean): Reading {
  waitForIdle()
  val content = onNodeWithTag("content", useUnmergedTree = true).fetchSemanticsNode()
  val image = onNodeWithTag("window", useUnmergedTree = true).captureToImage()
  val awt = image.toAwtImage()
  val pixels = image.toPixelMap()
  val texts = mutableListOf<TextNode>()
  val clickables = mutableListOf<Box4>()
  val descriptions = mutableListOf<String>()
  fun visit(n: SemanticsNode, ink: Boolean, recurse: Boolean = true) {
    val cfg = n.config
    val text = cfg.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: cfg.getOrNull(SemanticsProperties.EditableText)?.text
    val b = n.boundsInRoot.let { Box4(it.left, it.top, it.right, it.bottom) }
    if (text != null && text.isNotEmpty()) {
      // A dialog's picture is not in the window's: its text has no ink to read there.
      val (i, g) = if (ink) inkAndGround(pixels, b) else (0 to 0)
      texts += TextNode(text, b, i, g)
    }
    cfg.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")?.let { if (it.isNotEmpty()) descriptions += it }
    if (cfg.getOrNull(SemanticsActions.OnClick) != null) clickables += b
    if (recurse) n.children.forEach { visit(it, ink) }
  }
  if (dialog) {
    // A dialog is a window of its own: every root's nodes, the dialog's among them.
    // The query returns every node of every root, so each is looked at alone (no walk below it) and a repeat is dropped.
    onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes().forEach { n ->
      visit(n, ink = false, recurse = false)
    }
    val seenText = HashSet<String>()
    texts.retainAll { seenText.add("${it.text}@${it.bounds}") }
    val seenClick = HashSet<String>()
    clickables.retainAll { seenClick.add(it.toString()) }
  } else {
    content.children.forEach { visit(it, true) }
  }
  val cb = content.boundsInRoot
  return Reading(Box4(cb.left, cb.top, cb.right, cb.bottom), texts, clickables, pixels, awt, descriptions)
}

/** The most common colour in [b] (the ground) and the colour farthest from it (the ink), as ARGB ints. */
private fun inkAndGround(p: PixelMap, b: Box4): Pair<Int, Int> {
  val x0 = b.left.toInt().coerceIn(0, p.width - 1)
  val x1 = b.right.toInt().coerceIn(x0 + 1, p.width)
  val y0 = b.top.toInt().coerceIn(0, p.height - 1)
  val y1 = b.bottom.toInt().coerceIn(y0 + 1, p.height)
  val counts = HashMap<Int, Int>()
  for (y in y0 until y1) for (x in x0 until x1) counts.merge(p[x, y].toArgbInt(), 1, Int::plus)
  val ground = counts.maxByOrNull { it.value }!!.key
  val ink = counts.keys.maxByOrNull { dist(it, ground) }!!
  return ink to ground
}

fun Color.toArgbInt(): Int = toArgb()

fun dist(a: Int, b: Int): Int = maxOf(
  abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
  abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)),
  abs((a and 0xFF) - (b and 0xFF)),
)

fun write(dir: File, name: String, image: java.awt.image.BufferedImage) {
  dir.mkdirs()
  ImageIO.write(image, "png", File(dir, "$name.png"))
}
