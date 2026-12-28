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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.ColorImage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePainter
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageCallbacks as GuestCallbacks
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageDefaults as GuestDefaults
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageExplicit as GuestExplicit
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageOnState as GuestOnState
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithAMark as GuestWithAMark
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithPainterSlotsDefaults as GuestSlotsDefaults
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithPainterSlotsExplicit as GuestSlotsExplicit
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithPainterSlotsFailing as GuestSlotsFailing
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithoutModel as GuestWithoutModel
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithoutModelFallbackNull as GuestWithoutModelFallbackNull
import dev.keliver.compose.coil.composeui.samples.guest.AsyncImageWithoutModelOwnFallback as GuestWithoutModelOwnFallback
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageCallbacks as NativeCallbacks
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageDefaults as NativeDefaults
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageExplicit as NativeExplicit
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageOnState as NativeOnState
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithAMark as NativeWithAMark
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithPainterSlotsDefaults as NativeSlotsDefaults
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithPainterSlotsExplicit as NativeSlotsExplicit
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithPainterSlotsFailing as NativeSlotsFailing
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithoutModel as NativeWithoutModel
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithoutModelFallbackNull as NativeWithoutModelFallbackNull
import dev.keliver.compose.coil.composeui.samples.native.AsyncImageWithoutModelOwnFallback as NativeWithoutModelOwnFallback
import dev.keliver.compose.core.composeui.ComposeUiKeliverComposeCoreWidgetFactory
import dev.keliver.compose.core.composeui.ScopedChildren
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.root.widget.KeliverComposeWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetSystem
import dev.keliver.compose.wire.ImageStateWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.Event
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
    // The loader fails this model, so the error painter is drawn (the other samples load the fake image).
    Sample("AsyncImage(placeholder,error)#failing", { NativeSlotsFailing() }, { GuestSlotsFailing() }),
    // MS4-08: without a model Coil asks no loader and draws the fallback: the error painter when it is left out, nothing for a null.
    Sample("AsyncImage(placeholder,error)#no model", { NativeWithoutModel() }, { GuestWithoutModel() }),
    Sample("AsyncImage(placeholder,error)#no model, fallback null", { NativeWithoutModelFallbackNull() }, { GuestWithoutModelFallbackNull() }),
    Sample("AsyncImage(placeholder,error)#no model, own fallback", { NativeWithoutModelOwnFallback() }, { GuestWithoutModelOwnFallback() }),
  )

  /** The models the loader should see for [id]. */
  private fun expectedModelsOf(id: String): Set<String> = when {
    "#no model" in id -> emptySet()
    id.endsWith("#failing") -> setOf(MISSING_MODEL)
    else -> setOf(IMAGE_MODEL)
  }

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
      if (o.nativeDescription != o.guestDescription) problems += "$id: content description native ${o.nativeDescription}, guest ${o.guestDescription}"
      // The request the loader saw: the same model, once or more, on both sides, and the sample's own (a guest that dropped or
      // mangled the URL would otherwise still match on a loader that answers anything).
      if (o.nativeRequests != o.guestRequests) problems += "$id: requests native ${o.nativeRequests}, guest ${o.guestRequests}"
      if (o.nativeRequests.toSet() != expectedModelsOf(id)) problems += "$id: the loader should see only ${expectedModelsOf(id)}, saw ${o.nativeRequests}"
      // The picture shows what the sample is about (a sample that draws only the background proves nothing).
      problems += shows(id, o.nativeColours)
      println("coil same-source: $id: ${o.pixels} differing pixels, description ${o.guestDescription}, requests ${o.guestRequests.toSet()}")
    }
    assertEquals(emptyList(), problems)
  }

  /** What the native picture of [id] must contain, in the fake's and the painters' own colours. */
  private fun shows(id: String, colours: Set<Color>): List<String> = when {
    id.endsWith("#no model") -> listOfNotNull("$id: the fallback left out is the error painter, which is not drawn".takeIf { ERROR_COLOUR !in colours })
    id.endsWith("fallback null") -> listOfNotNull("$id: something is drawn for a null fallback: $colours".takeIf { colours.size != 1 })
    id.endsWith("own fallback") -> listOfNotNull("$id: the fallback's colour is not drawn alone".takeIf { FALLBACK_COLOUR !in colours || ERROR_COLOUR in colours })
    id.endsWith("#failing") -> listOfNotNull(
      "$id: the error painter's colour is not drawn".takeIf { ERROR_COLOUR !in colours },
      "$id: the fake image is drawn although the load failed".takeIf { RED in colours || GREEN in colours },
    )
    id.endsWith("#defaults") -> listOfNotNull(
      "$id: the fake image's own red and green are not both drawn".takeIf { RED !in colours || GREEN !in colours },
    )
    // An explicit sample tints, fades and crops the image, so its colours are not the fake's: it must still draw
    // its own colours (the background and the two halves, at least) and neither painter's colour.
    else -> listOfNotNull(
      "$id: fewer than 3 colours (the background and the image's two halves)".takeIf { (colours - PLACEHOLDER_COLOUR - ERROR_COLOUR).size < 3 },
      "$id: a painter's colour is drawn although the image loaded".takeIf { PLACEHOLDER_COLOUR in colours || ERROR_COLOUR in colours },
    )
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
    assertTrue(pictures.getValue("AsyncImage(placeholder,error)#defaults") != pictures.getValue("AsyncImage(placeholder,error)#failing"))
  }

  /** The loader answers only the sample's model: any other model is an error result, and every request is recorded. */
  @Test fun theFakeLoaderAnswersOnlyTheExpectedModelAndRecordsRequests() {
    val o = renderPair({ NativeDefaults() }, { GuestDefaults() })
    assertEquals(setOf(IMAGE_MODEL), o.nativeRequests.toSet())
    assertEquals(setOf(IMAGE_MODEL), o.guestRequests.toSet())
    // A model the loader was not told to answer fails, and the error painter shows (the #failing sample).
    val failing = renderPair({ NativeSlotsFailing() }, { GuestSlotsFailing() })
    assertEquals(setOf(MISSING_MODEL), failing.guestRequests.toSet())
    assertTrue(ERROR_COLOUR in failing.nativeColours)
  }

  // ---- an image's state (§50) -------------------------------------------------------------------------------------------

  private fun states(
    model: String,
    native: @Composable (String, MutableList<String>) -> Unit,
    guest: @Composable (String, MutableList<String>) -> Unit,
  ): List<String> {
    val nativeLog = mutableListOf<String>()
    val guestLog = mutableListOf<String>()
    renderPair({ native(model, nativeLog) }, { guest(model, guestLog) })
    // The one difference: a guest is told a failure's kind (guestImageError), never the exception's message.
    fun List<String>.withoutWhy() = map { if (it.startsWith("error ")) "error" else it }
    assertEquals(nativeLog.withoutWhy(), guestLog.withoutWhy(), "$model: the same states with the same values, in order")
    return guestLog
  }

  @Test fun onStateIsGivenTheStatesCoilGives() {
    assertEquals(listOf("loading", "success 60x40"), states(IMAGE_MODEL, { m, log -> NativeOnState(m, log) }, { m, log -> GuestOnState(m, log) }).takeLast(2))
    val failed = states(MISSING_MODEL, { m, log -> NativeOnState(m, log) }, { m, log -> GuestOnState(m, log) })
    // The fake loader's IllegalStateException names the address; the guest is told its kind only.
    assertEquals("error ${GuestImageErrors.NOT_AN_IMAGE}", failed.last())
  }

  @Test fun onLoadingOnSuccessAndOnErrorAreCalledAsCoilCallsThem() {
    assertEquals(listOf("loading", "success 60"), states(IMAGE_MODEL, { m, log -> NativeCallbacks(m, log) }, { m, log -> GuestCallbacks(m, log) }))
    assertEquals(2, states(MISSING_MODEL, { m, log -> NativeCallbacks(m, log) }, { m, log -> GuestCallbacks(m, log) }).size)
  }

  @Test fun whatAScreenDrawsFromTheStateIsNatives() {
    val loaded = renderPair({ NativeWithAMark(IMAGE_MODEL) }, { GuestWithAMark(IMAGE_MODEL) })
    assertEquals(0, loaded.pixels)
    assertTrue(PLACEHOLDER_COLOUR !in loaded.nativeColours, "the loading mark is gone")
    val failed = renderPair({ NativeWithAMark(MISSING_MODEL) }, { GuestWithAMark(MISSING_MODEL) })
    assertEquals(0, failed.pixels)
    assertTrue(ERROR_COLOUR in failed.nativeColours, "the error mark is drawn")
  }

  @Test fun noStateCrossesUnlessTheScreenAsks() {
    assertEquals(0, renderPair({ NativeDefaults() }, { GuestDefaults() }).events, "an image without handlers sends nothing")
    assertEquals(0, renderPair({ NativeSlotsFailing() }, { GuestSlotsFailing() }).events)
    assertTrue(renderPair({ NativeOnState(IMAGE_MODEL, mutableListOf()) }, { GuestOnState(IMAGE_MODEL, mutableListOf()) }).events in 1..3)
  }

  /** What an event looks like on its way to the guest: a test of a newer host changes it. */
  private var onTheWire: (String) -> String = { it }

  /** The host's events that have not arrived yet; null when each arrives at once. */
  private var held: MutableList<String>? = null

  @OptIn(KeliverGeneratedApi::class)
  @Test
  fun aStateOfANewerHostIsReportedAndCallsNoHandler() {
    val reports = mutableListOf<String>()
    val before = WireMismatches.sink
    WireMismatches.reset()
    onTheWire = {
      // Here, not before: building the host in this process points the sink at the host's own channel.
      WireMismatches.sink = { message -> reports += message }
      it.replace("\"loading\"", "\"warming\"")
    }
    try {
      val guestLog = mutableListOf<String>()
      renderPair({ NativeOnState(IMAGE_MODEL, mutableListOf()) }, { GuestOnState(IMAGE_MODEL, guestLog) })
      assertEquals(listOf("success 60x40"), guestLog.filter { it != "empty" }, "the states it knows still arrive")
      assertTrue(reports.any { "ImageStateWire" in it }, "said: $reports")
    } finally {
      WireMismatches.sink = before
    }
  }

  // A model that changes in place while states of the one before are on their way (each model but IMAGE_MODEL fails, naming itself).

  /** A screen of one image whose model the test changes: what its callbacks were given, and when the messages of the host arrive. */
  private inner class OneImage(private val test: ComposeUiTest, first: String, private val guest: @Composable (String, MutableList<String>) -> Unit) {
    private var model by mutableStateOf(first)
    private val log = mutableListOf<String>()
    private val host = guestOnHost { guest(model, log) }

    init {
      held = mutableListOf()
      test.mainClock.autoAdvance = false
      test.setContent { host.root.Render(null) }
    }

    /** The guest composes [next] and its changes reach the host, which has not drawn yet. */
    fun change(next: String) {
      model = next
      Snapshot.sendApplyNotifications()
      host.pump(test.mainClock.currentTime * 1_000_000)
    }

    /** The host draws, and its image loads or fails. */
    fun draw() = repeat(SETTLE) {
      test.mainClock.advanceTimeByFrame()
      test.waitForIdle()
    }

    /** The host's messages arrive; what the callbacks were given of them. */
    fun arrive(): List<String> {
      val messages = held.orEmpty().toList()
      held?.clear()
      messages.forEach { host.arrive(it) }
      return log.toList().also { log.clear() }
    }

    fun close() = host.close()
  }

  private fun oneImage(first: String, guest: @Composable (String, MutableList<String>) -> Unit, block: OneImage.() -> Unit) = runComposeUiTest {
    val image = OneImage(this, first, guest)
    try {
      image.block()
    } finally {
      held = null
      image.close()
    }
  }

  private fun withEachKindOfHandler(test: (guest: @Composable (String, MutableList<String>) -> Unit) -> Unit) {
    test { m, log -> GuestCallbacks(m, log) }
    test { m, log -> GuestOnState(m, log) }
  }

  private fun List<String>.kinds() = filter { it != "empty" }.map { it.substringBefore(' ') }

  @Test fun aLateStateOfTheModelBeforeIsNotGivenToTheNewOnes() = withEachKindOfHandler { guest ->
    oneImage(MISSING_MODEL, guest) {
      draw()
      change(IMAGE_MODEL)
      assertEquals(emptyList(), arrive(), "the error is the old model's")
      draw()
      assertEquals(listOf("loading", "success"), arrive().kinds())
    }
  }

  @Test fun aModelThatChangesTwiceQuicklyGetsTheLastOnesStatesOnly() = withEachKindOfHandler { guest ->
    oneImage(MISSING_MODEL, guest) {
      draw()
      change("fake://other")
      change(IMAGE_MODEL)
      assertEquals(emptyList(), arrive())
      draw()
      assertEquals(listOf("loading", "success"), arrive().kinds())
      // The one between was drawn, and its states were on their way.
      change("fake://other")
      draw()
      change(MISSING_MODEL)
      draw()
      val states = arrive()
      assertEquals(listOf("loading", "error"), states.kinds())
      assertEquals("error ${GuestImageErrors.NOT_AN_IMAGE}", states.last())
    }
  }

  @Test fun aModelThatComesBackGetsTheStatesOfItsNewRequestOnly() = withEachKindOfHandler { guest ->
    oneImage(IMAGE_MODEL, guest) {
      draw()
      change(MISSING_MODEL)
      draw()
      change(IMAGE_MODEL)
      assertEquals(emptyList(), arrive(), "neither the first request's nor the second's")
      draw()
      assertEquals(listOf("loading", "success"), arrive().kinds())
    }
  }

  /** The host draws after both changes: its image never stopped being the first, so Coil has nothing new to say, and the guest is waiting. */
  @Test fun aModelThatComesBackBeforeTheHostDrewIsToldItsStatesAgain() = withEachKindOfHandler { guest ->
    oneImage(IMAGE_MODEL, guest) {
      draw()
      assertEquals(listOf("loading", "success"), arrive().kinds())
      val requests = FakeImages.requests.size
      change(MISSING_MODEL)
      change(IMAGE_MODEL)
      draw()
      assertEquals(listOf("loading", "success"), arrive().kinds())
      assertEquals(requests, FakeImages.requests.size, "the image was not asked for again")
      draw()
      assertEquals(emptyList(), arrive(), "once")
    }
  }

  /**
   * Coil may load the same model again (its size changed), and a screen without `onLoading` sends nothing that says so: the end of the new
   * load replaces the end of the one before, so what is told again is one end, the last.
   */
  @Test fun onlyTheLastEndIsToldAgainWithoutAnOnLoading() {
    val request = ImageRequest.Builder(PlatformContext.INSTANCE).data(IMAGE_MODEL).build()
    val failed = AsyncImagePainter.State.Error(null, ErrorResult(null, request, IllegalStateException("no network")))
    val loaded = AsyncImagePainter.State.Success(ColorPainter(Color.Red), SuccessResult(ColorImage(), request))
    for ((first, last) in listOf(failed to loaded, loaded to failed)) {
      val sent = mutableListOf<Pair<String, Int?>>()
      val event = { wire: ImageStateWire ->
        sent += wire.state to wire.request
        Unit
      }
      val reports = ImageReports()
      reports.show(IMAGE_MODEL, 1)
      reports.send(first, event)
      reports.send(last, event)
      assertEquals(listOf(first.toWire(1).state to 1, last.toWire(1).state to 1), sent.toList())
      sent.clear()
      assertTrue(reports.show(IMAGE_MODEL, 3), "the model came back before the host drew")
      reports.repeat()
      assertEquals(listOf<Pair<String, Int?>>(last.toWire(3).state to 3), sent.toList())
    }
  }

  /** A host built before the number sends states without one: each is given to the handler, as before. */
  @Test fun aStateWithoutANumberIsGivenAsBefore() = withEachKindOfHandler { guest ->
    onTheWire = { it.replace(Regex(",\"r\":[0-9]+"), "") }
    oneImage(MISSING_MODEL, guest) {
      draw()
      assertEquals(listOf("loading", "error"), arrive().kinds())
      change(IMAGE_MODEL)
      draw()
      assertEquals(listOf("loading", "success"), arrive().kinds())
    }
  }

  /** The guest copy of the state samples differs in its imports only. */
  @Test fun theStateSamplesDifferOnlyInImports() {
    fun body(side: String) = java.io.File("src/jvmTest/kotlin/dev/keliver/compose/coil/composeui/samples/$side/ImageStateSamples.kt")
      .readLines().filterNot { it.startsWith("import ") || it.startsWith("package ") }
    assertEquals(body("native"), body("guest"))
  }

  /** A guest's `file:` or `content:` image reaches no loader: the request has no data, so it draws the error painter or nothing. */
  @Test fun aGuestsFileAndContentImagesAreNotLoaded() {
    for (address in listOf("file:///etc/passwd", "content://contacts/people/1/photo")) {
      val o = renderPair({ NativeDefaults() }, { dev.keliver.coil3.compose.AsyncImage(model = address, contentDescription = "refused") })
      assertTrue(o.guestRequests.none { it == address }, "$address: the loader saw ${o.guestRequests}")
    }
  }

  private class Outcome(
    val pixels: Int,
    val nativeHash: Int,
    val nativeColours: Set<Color>,
    val nativeDescription: List<String>?,
    val guestDescription: List<String>?,
    val nativeRequests: List<String>,
    val guestRequests: List<String>,
    /** The events the host sent the guest. */
    val events: Int,
  )

  private fun renderPair(native: @Composable () -> Unit, guest: @Composable () -> Unit): Outcome {
    var outcome: Outcome? = null
    runComposeUiTest {
      mainClock.autoAdvance = false
      val host = guestOnHost(guest)
      try {
        var showGuest by mutableStateOf(false)
        // setContent starts the native request at once, so the record starts before it.
        FakeImages.requests.clear()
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
        val nativeRequests = FakeImages.requests.toList()
        FakeImages.requests.clear()
        showGuest = true
        repeat(SETTLE) {
          mainClock.advanceTimeByFrame()
          host.pump(mainClock.currentTime * 1_000_000)
          waitForIdle()
        }
        val guestImage = onNodeWithTag("slot").captureToImage()
        val guestDescription = descriptionOf(onNodeWithTag("content", useUnmergedTree = true).fetchSemanticsNode())
        outcome = Outcome(
          differingPixels(nativeImage, guestImage),
          nativeImage.toPixelMap().buffer.contentHashCode(),
          coloursOf(nativeImage),
          nativeDescription,
          guestDescription,
          nativeRequests,
          FakeImages.requests.toList(),
          host.events(),
        )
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

  /** The distinct colours of the picture. */
  private fun coloursOf(image: ImageBitmap): Set<Color> {
    val map = image.toPixelMap()
    val colours = mutableSetOf<Color>()
    for (y in 0 until image.height) for (x in 0 until image.width) colours += map[x, y]
    return colours
  }

  private class GuestOnHost(val root: ScopedChildren, private val guestAdapter: DefaultGuestProtocolAdapter, private val hostAdapter: HostProtocolAdapter<@Composable (Modifier) -> Unit>, private val protocol: KeliverComposeHostProtocol, private val clock: BroadcastFrameClock, val events: () -> Int, val arrive: (String) -> Unit, private val close: () -> Unit) {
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
    var events = 0
    val arrive: (String) -> Unit = { text -> guestAdapter.sendEvent(Json.decodeFromString(Event.serializer(), onTheWire(text))) }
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
      eventSink = { event ->
        events++
        val text = Json.encodeToString(Event.serializer(), event.toProtocol())
        held?.add(text) ?: arrive(text)
      },
      leakDetector = LeakDetector.none(),
    )
    composition.setContent(content)
    return GuestOnHost(root, guestAdapter, hostAdapter, protocol, clock, { events }, arrive) {
      composition.cancel()
      scope.cancel()
    }.also { it.pump() }
  }

  private companion object {
    const val SETTLE = 20
    const val IMAGE_MODEL = "fake://image"
    const val MISSING_MODEL = "fake://missing"
    val RED = Color(0xFFE53935)
    val GREEN = Color(0xFF43A047)

    // The samples' ColorPainters (samples/{guest,native}/CoilSamples.kt).
    val PLACEHOLDER_COLOUR = Color(0xFF999999)
    val ERROR_COLOUR = Color(0xFFCC3333)
    val FALLBACK_COLOUR = Color(0xFF3366CC)

    /**
     * Answers ONLY [IMAGE_MODEL], with one 60 x 40 bitmap, its left half [RED] and its right half [GREEN] (so
     * alignment, scaling and cropping show), from memory: no network, no disk. Any other model is an error result
     * (so the error painter is drawn). Every request's model is recorded in [requests], so native and guest can
     * be compared on what they asked for.
     */
    val FakeImages = FakeImageInterceptor()

    class FakeImageInterceptor : Interceptor {
      // Coil's coroutine appends while the test thread reads and clears: a thread-safe list.
      val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
      private val image = Bitmap().apply {
        allocPixels(ImageInfo.makeS32(60, 40, ColorAlphaType.PREMUL))
        for (y in 0 until 40) for (x in 0 until 60) erase(if (x < 30) 0xFFE53935.toInt() else 0xFF43A047.toInt(), org.jetbrains.skia.IRect.makeXYWH(x, y, 1, 1))
        setImmutable()
      }.asImage()

      override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val data = chain.request.data
        requests += data.toString()
        return if (data == IMAGE_MODEL) {
          SuccessResult(image = image, request = chain.request, dataSource = DataSource.MEMORY)
        } else {
          ErrorResult(image = null, request = chain.request, throwable = IllegalStateException("the fake loader answers only $IMAGE_MODEL, not $data"))
        }
      }
    }
  }
}
