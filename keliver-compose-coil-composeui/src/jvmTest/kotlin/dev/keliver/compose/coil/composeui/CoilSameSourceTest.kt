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
package dev.keliver.compose.coil.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageDefaults as GuestDefaults
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageExplicit as GuestExplicit
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithPainterSlotsDefaults as GuestSlotsDefaults
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithPainterSlotsExplicit as GuestSlotsExplicit
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageDefaults as NativeDefaults
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageExplicit as NativeExplicit
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithPainterSlotsDefaults as NativeSlotsDefaults
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithPainterSlotsExplicit as NativeSlotsExplicit
import dev.keliver.compose.core.composeui.ComposeUiKeliverComposeCoreWidgetFactory
import dev.keliver.compose.core.composeui.ScopedChildren
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.root.widget.KeliverComposeWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetSystem
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.UiChange
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.Widget
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

/**
 * MS4-05b: the coil group's own same-source set (MS4-05a deferred it: core's corpus cannot have coil's
 * renderer, which depends on core). Each `AsyncImage` lock entry, all-defaults and all-explicit, rendered
 * natively by Coil and as a guest through the real protocol into the generated coil renderer, with a fake
 * image loader that answers every request with the same two-colour bitmap and no network: 0 differing
 * pixels and the same content description. A sample that draws only the background would prove nothing,
 * so each must show the image.
 */
@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
class CoilSameSourceTest {
  private class Sample(val id: String, val native: @Composable () -> Unit, val guest: @Composable () -> Unit) {
    operator fun component1() = id
    operator fun component2() = native
    operator fun component3() = guest
  }

  private val samples = listOf(
    Sample("AsyncImage#defaults", { NativeDefaults() }, { GuestDefaults() }),
    Sample("AsyncImage#explicit", { NativeExplicit() }, { GuestExplicit() }),
    Sample("AsyncImage(placeholder,error)#defaults", { NativeSlotsDefaults() }, { GuestSlotsDefaults() }),
    Sample("AsyncImage(placeholder,error)#explicit", { NativeSlotsExplicit() }, { GuestSlotsExplicit() }),
  )

  @BeforeTest fun installFakeImageLoader() {
    SingletonImageLoader.setUnsafe(
      ImageLoader.Builder(PlatformContext.INSTANCE).components { add(FakeImages) }.build(),
    )
  }

  @AfterTest fun resetImageLoader() {
    SingletonImageLoader.reset()
  }

  @Test fun everyAsyncImageSampleRendersTheSamePixelsAndSemanticsAsNativeCoil() {
    val problems = mutableListOf<String>()
    for ((id, native, guest) in samples) {
      val o = renderPair(native, guest)
      if (o.pixels != 0) problems += "$id: ${o.pixels} differing pixels"
      if (!o.nativeShowsTheImage) problems += "$id: the native picture does not show the fake image (the sample proves nothing)"
      if (o.nativeDescription != o.guestDescription) problems += "$id: content description native ${o.nativeDescription}, guest ${o.guestDescription}"
      println("coil same-source: $id: ${o.pixels} differing pixels, description ${o.guestDescription}")
    }
    assertEquals(emptyList(), problems)
  }

  /** The generator's coverage report counts these samples (coil.json's `corpus.coveredBy`): the ids must be the ones run here. */
  @Test fun theConfigsCoveredByIdsAreTheseSamples() {
    val config = java.io.File("../keliver-compose-generator/coil.json").readText()
    val listed = Regex("\"samples\": \\[([^]]*)]").findAll(config)
      .flatMap { m -> Regex("\"([^\"]+)\"").findAll(m.groupValues[1]).map { it.groupValues[1] } }
      .toSet()
    assertEquals(samples.map { it.id }.toSet(), listed)
  }

  /** The explicit arguments are observable: each explicit sample looks different from its defaults sample. */
  @Test fun theExplicitArgumentsShow() {
    val pictures = samples.associate { (id, native, guest) -> id to renderPair(native, guest).nativeHash }
    assertTrue(pictures.getValue("AsyncImage#defaults") != pictures.getValue("AsyncImage#explicit"))
    assertTrue(pictures.getValue("AsyncImage(placeholder,error)#defaults") != pictures.getValue("AsyncImage(placeholder,error)#explicit"))
  }

  private class Outcome(val pixels: Int, val nativeHash: Int, val nativeShowsTheImage: Boolean, val nativeDescription: List<String>?, val guestDescription: List<String>?)

  private fun renderPair(native: @Composable () -> Unit, guest: @Composable () -> Unit): Outcome {
    var outcome: Outcome? = null
    runComposeUiTest {
      mainClock.autoAdvance = false
      val host = guestOnHost(guest)
      try {
        var showGuest by mutableStateOf(false)
        setContent {
          Box(Modifier.size(200.dp, 200.dp).testTag("slot")) {
            Box(Modifier.testTag("content")) { if (showGuest) host.root.Render(null) else native() }
          }
        }
        repeat(SETTLE) {
          mainClock.advanceTimeByFrame()
          waitForIdle()
        }
        val nativeImage = onNodeWithTag("slot").captureToImage()
        val nativeDescription = descriptionOf(onNodeWithTag("content", useUnmergedTree = true).fetchSemanticsNode())
        showGuest = true
        repeat(SETTLE) {
          mainClock.advanceTimeByFrame()
          host.pump(mainClock.currentTime * 1_000_000)
          waitForIdle()
        }
        val guestImage = onNodeWithTag("slot").captureToImage()
        val guestDescription = descriptionOf(onNodeWithTag("content", useUnmergedTree = true).fetchSemanticsNode())
        outcome = Outcome(differingPixels(nativeImage, guestImage), nativeImage.toPixelMap().buffer.contentHashCode(), showsTheImage(nativeImage), nativeDescription, guestDescription)
      } finally {
        host.close()
      }
    }
    return outcome!!
  }

  private fun descriptionOf(node: SemanticsNode): List<String>? =
    node.children.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription) }

  private fun differingPixels(a: ImageBitmap, b: ImageBitmap): Int {
    if (a.width != b.width || a.height != b.height) return -1
    val pa = a.toPixelMap()
    val pb = b.toPixelMap()
    var n = 0
    for (y in 0 until a.height) for (x in 0 until a.width) if (pa[x, y] != pb[x, y]) n++
    return n
  }

  /** Some pixel is neither the background nor transparent: the fake bitmap was drawn. */
  private fun showsTheImage(image: ImageBitmap): Boolean {
    val map = image.toPixelMap()
    val first = map[0, 0]
    for (y in 0 until image.height) for (x in 0 until image.width) if (map[x, y] != first) return true
    return false
  }

  private class GuestOnHost(val root: ScopedChildren, private val guestAdapter: DefaultGuestProtocolAdapter, private val hostAdapter: HostProtocolAdapter<@Composable (Modifier) -> Unit>, private val protocol: KeliverComposeHostProtocol, private val clock: BroadcastFrameClock, private val close: () -> Unit) {
    fun pump(frameTimeNanos: Long = 0L) {
      clock.sendFrame(frameTimeNanos)
      val changes = guestAdapter.takeChanges()
      if (changes.isEmpty()) return
      val text = Json.encodeToString(ListSerializer(Change.serializer()), changes)
      hostAdapter.sendChanges(Json.decodeFromString(ListSerializer(Change.serializer()), text).mapNotNull { UiChange.fromProtocol(protocol, it) })
    }

    fun close() = close.invoke()
  }

  /** The guest composition, through the protocol as JSON, into core's and coil's generated renderers (core-composeui's harness, reduced). */
  @OptIn(KeliverGeneratedApi::class)
  private fun guestOnHost(content: @Composable () -> Unit): GuestOnHost {
    val guestAdapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
    val clock = BroadcastFrameClock()
    val scope = CoroutineScope(Dispatchers.Unconfined + clock)
    val composition = ProtocolRedwoodComposition(
      scope = scope,
      guestAdapter = guestAdapter,
      widgetVersion = UInt.MAX_VALUE,
      onBackPressedDispatcher = object : OnBackPressedDispatcher {
        override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
          override fun cancel() = Unit
        }
      },
      saveableStateRegistry = null,
      uiConfigurations = MutableStateFlow(UiConfiguration()),
    )
    val root = ScopedChildren()
    val protocol = KeliverComposeHostProtocol.create(Json.Default, dev.keliver.protocol.host.ProtocolMismatchHandler.Throwing)
    val hostAdapter = HostProtocolAdapter(
      guestVersion = guestRedwoodVersion,
      container = root,
      protocol = protocol,
      widgetSystem = KeliverComposeWidgetSystem(
        KeliverCompose = object : KeliverComposeWidgetFactory<@Composable (Modifier) -> Unit> {},
        KeliverComposeCore = ComposeUiKeliverComposeCoreWidgetFactory(),
        KeliverComposeCoil = ComposeUiKeliverComposeCoilWidgetFactory(),
        KeliverComposeMaterial3Pickers = null,
        KeliverComposeMaterial3Overlays = null,
        absentWidget = {
          object : Widget<@Composable (Modifier) -> Unit> {
            override val value: @Composable (Modifier) -> Unit = {}
            override var modifier: KeliverModifier = KeliverModifier
          }
        },
      ),
      eventSink = { event -> guestAdapter.sendEvent(event.toProtocol()) },
      leakDetector = LeakDetector.none(),
    )
    composition.setContent(content)
    return GuestOnHost(root, guestAdapter, hostAdapter, protocol, clock) {
      composition.cancel()
      scope.cancel()
    }.also { it.pump() }
  }

  private companion object {
    const val SETTLE = 20

    /**
     * Answers every request with one 60 x 40 bitmap, its left half red and its right half green (so
     * alignment, scaling and cropping show), from memory: no network, no disk.
     */
    val FakeImages = object : Interceptor {
      private val image = Bitmap().apply {
        allocPixels(ImageInfo.makeS32(60, 40, ColorAlphaType.PREMUL))
        for (y in 0 until 40) for (x in 0 until 60) erase(if (x < 30) 0xFFE53935.toInt() else 0xFF43A047.toInt(), org.jetbrains.skia.IRect.makeXYWH(x, y, 1, 1))
        setImmutable()
      }.asImage()

      override suspend fun intercept(chain: Interceptor.Chain): ImageResult = SuccessResult(image = image, request = chain.request, dataSource = DataSource.MEMORY)
    }
  }
}
