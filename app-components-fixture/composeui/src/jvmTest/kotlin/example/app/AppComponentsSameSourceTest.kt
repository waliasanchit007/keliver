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
package example.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.composeui.ComposeUiKeliverComposeCoreWidgetFactory
import dev.keliver.compose.core.composeui.ScopedChildren
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.Create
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
import dev.keliver.widget.Widget
import example.app.root.protocol.guest.FixtureRootProtocolWidgetSystemFactory
import example.app.root.protocol.host.FixtureRootHostProtocol
import example.app.root.widget.FixtureRootWidgetFactory
import example.app.root.widget.FixtureRootWidgetSystem
import example.app.samples.guest.Basket as GuestBasket
import example.app.samples.native.Basket as NativeBasket
import example.app.schema.composeui.ComposeUiFixtureComponentsWidgetFactory
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * MS4-11's gate on the JVM (docs/COMPOSE_GENERATOR_DESIGN.md §27): one screen file using the fixture
 * app's two components (one with a content slot), compiled once against the app's real composables and
 * once against the generated guest stubs, renders the same pixels. The guest side goes through the app
 * root's protocol, as JSON, into the generated renderers, which call the app's real functions. The same
 * harness as keliver-compose-core-composeui's SameSourceTest, on the app's root.
 */
@OptIn(ExperimentalTestApi::class)
class AppComponentsSameSourceTest {
  private val items = listOf("Apples" to "3.20", "Bread" to "2.10", "Coffee beans" to "7.10")
  private val guests = mutableListOf<Guest>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
  }

  @Test fun samePixelsForAScreenUsingTheAppsComponents() = runComposeUiTest {
    var totals = 0
    var adds = 0
    val guest = guest { GuestBasket(items, onTotal = { totals++ }, onAdd = { adds++ }) }
    var showGuest by mutableStateOf(false)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Box(Modifier.size(360.dp, 760.dp).testTag("slot")) {
          if (showGuest) guest.root.Render(null) else NativeBasket(items, onTotal = {}, onAdd = {})
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(3) {
      waitForIdle()
      guest.pump()
    }
    waitForIdle()
    val drawn = onNodeWithTag("slot").captureToImage()
    savePng("ms4-11/basket-native.png", native)
    savePng("ms4-11/basket-guest.png", drawn)
    File("build/ms4-11/basket-wire.json").writeText(guest.wire.joinToString("\n"))

    // The app group's widgets travel at dependency tag 100: PriceTag (lock tag 1) four times, SectionCard (2) twice.
    assertEquals(4, guest.created[APP_WIRE_OFFSET + 1], "PriceTag widgets created")
    assertEquals(3, guest.created[APP_WIRE_OFFSET + 2], "SectionCard widgets created")
    assertEquals(2, guest.created[APP_WIRE_OFFSET + 3], "ProductRow widgets created (appended at level 2, tag 3)")
    assertTrue(guest.created.keys.any { it in CORE_WIRE_OFFSET until CORE_WIRE_OFFSET + 1_000_000 }, "core's widgets travel at tag 10")

    assertEquals(native.width to native.height, drawn.width to drawn.height, "sizes")
    assertEquals(0, differingPixels(native, drawn), "pixels that differ between the app's native components and the generated guest")

    // A modifier lambda on an app component reaches the guest (the modifier-event channel every generated widget has).
    onNodeWithText("Total").performClick()
    waitForIdle()
    guest.pump()
    assertEquals(1, totals)

    // An app component's own event parameter (`onAdd`) reaches the guest: the first row's button, then the second's.
    onAllNodesWithText("Add").onFirst().performClick()
    waitForIdle()
    guest.pump()
    assertEquals(1, adds)
    onAllNodesWithText("Add")[1].performClick()
    waitForIdle()
    guest.pump()
    assertEquals(2, adds)
  }

  /** The two copies of the sample differ only in their imports (and package). */
  @Test fun onlyImportsDiffer() {
    fun body(set: String) = File("src/jvmTest/kotlin/example/app/samples/$set/Basket.kt").readLines()
      .filter { !it.startsWith("import ") && !it.startsWith("package ") }
    assertEquals(body("native"), body("guest"))
  }

  private fun guest(content: @Composable () -> Unit): Guest {
    val guestAdapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = FixtureRootProtocolWidgetSystemFactory)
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
    val protocol = FixtureRootHostProtocol.create(Json.Default, ProtocolMismatchHandler.Throwing)
    // How a host registers the app's group (§27): the app root's widget system, with core's factory and the app's.
    val widgetSystem = FixtureRootWidgetSystem(
      FixtureRoot = object : FixtureRootWidgetFactory<@Composable (Modifier) -> Unit> {},
      KeliverComposeCore = ComposeUiKeliverComposeCoreWidgetFactory(),
      FixtureComponents = ComposeUiFixtureComponentsWidgetFactory(),
      absentWidget = {
        object : Widget<@Composable (Modifier) -> Unit> {
          override val value: @Composable (Modifier) -> Unit = {}
          override var modifier: KeliverModifier = KeliverModifier
        }
      },
    )
    val hostAdapter = HostProtocolAdapter(
      guestVersion = guestRedwoodVersion,
      container = root,
      protocol = protocol,
      widgetSystem = widgetSystem,
      eventSink = { event -> guestAdapter.sendEvent(event.toProtocol()) },
      leakDetector = LeakDetector.none(),
    )
    composition.setContent(content)
    return Guest(guestAdapter, hostAdapter, protocol, root, clock) {
      composition.cancel()
      scope.cancel()
    }.also {
      guests += it
      it.pump()
    }
  }

  private class Guest(
    private val guestAdapter: DefaultGuestProtocolAdapter,
    private val hostAdapter: HostProtocolAdapter<@Composable (Modifier) -> Unit>,
    private val protocol: FixtureRootHostProtocol,
    val root: ScopedChildren,
    private val clock: BroadcastFrameClock,
    val close: () -> Unit,
  ) {
    val wire = mutableListOf<String>()
    val created = mutableMapOf<Int, Int>()

    fun pump() {
      clock.sendFrame(0L)
      val changes = guestAdapter.takeChanges()
      if (changes.isEmpty()) return
      val text = Json.encodeToString(ListSerializer(Change.serializer()), changes)
      wire += text
      val decoded = Json.decodeFromString(ListSerializer(Change.serializer()), text)
      decoded.filterIsInstance<Create>().forEach { created[it.tag.value] = (created[it.tag.value] ?: 0) + 1 }
      hostAdapter.sendChanges(decoded.mapNotNull { UiChange.fromProtocol(protocol, it) })
    }
  }

  private fun differingPixels(a: ImageBitmap, b: ImageBitmap): Int {
    val pa = a.toPixelMap()
    val pb = b.toPixelMap()
    var n = 0
    for (y in 0 until a.height) for (x in 0 until a.width) if (pa[x, y] != pb[x, y]) n++
    return n
  }

  private fun savePng(path: String, image: ImageBitmap) {
    val pixels = image.toPixelMap()
    val out = java.awt.image.BufferedImage(image.width, image.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
    for (y in 0 until image.height) for (x in 0 until image.width) out.setRGB(x, y, pixels[x, y].toArgb())
    val file = File("build", path).also { it.parentFile.mkdirs() }
    javax.imageio.ImageIO.write(out, "png", file)
  }

  private companion object {
    /** The app's group at dependency tag 100 in its root (keliver-app-root.lock.json), times Redwood's `MAX_MEMBER_TAG`. */
    const val APP_WIRE_OFFSET = 100 * 1_000_000
    const val CORE_WIRE_OFFSET = 10 * 1_000_000
  }
}
