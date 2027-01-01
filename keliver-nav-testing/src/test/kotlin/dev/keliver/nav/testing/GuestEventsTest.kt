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
@file:OptIn(
  ExperimentalKeliverHostFeaturesApi::class,
  InternalCoroutinesApi::class,
  KeliverGeneratedApi::class,
  RedwoodCodegenApi::class,
)

package dev.keliver.nav.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.BackHandler
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalOnBackPressedDispatcher
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.drawBehind
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.layout.onSizeChanged
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.protocol.Change
import dev.keliver.protocol.Create
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.treehouse.AppLifecycle
import dev.keliver.treehouse.CancellableService
import dev.keliver.treehouse.OnBackPressedCallbackService
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import java.lang.ref.WeakReference
import kotlin.coroutines.CoroutineContext
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/**
 * Design §57.1 and §37.6 through what a real guest is made of: `asZiplineTreehouseUi`, the generated widgets, the lifecycle's frames,
 * back, save and close. The rules in detail are `EventQueueTest`'s (keliver-treehouse-guest).
 *
 * [thread] is the guest's thread: the host's calls and the guest's own tasks, one after the other, in the order they were posted.
 */
class GuestEventsTest {
  private val thread = ArrayDeque<() -> Unit>()
  private val log = mutableListOf<String>()
  private val sent = mutableListOf<Change>()
  private val backs = mutableListOf<OnBackPressedCallbackService>()
  private var frameAsked = false

  /** Where the host keeps the guest's uncaught errors, in a test that expects one. */
  private var uncaught: MutableList<Throwable>? = null

  private val lifecycle = StandardAppLifecycle(KeliverComposeProtocolWidgetSystemFactory, Json, UInt.MAX_VALUE).also {
    // A guest has one thread. On the JVM the lifecycle's scope, internal to the guest's module, would take the default pool.
    val scope = StandardAppLifecycle::class.java.getDeclaredField("coroutineScope").apply { isAccessible = true }
    val here = object : CoroutineDispatcher(), Delay {
      override fun dispatch(context: CoroutineContext, block: Runnable) {
        thread.addLast { block.run() }
      }

      override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        thread.addLast { with(continuation) { resumeUndispatched(Unit) } }
      }
    }
    scope.set(it, (scope.get(it) as CoroutineScope).let { old -> CoroutineScope(old.coroutineContext + here) })
    it.start(Frames())
  }
  private var ui: ZiplineTreehouseUi? = null

  @AfterTest fun stop() {
    ui?.close()
    run()
  }

  private fun show(content: @Composable () -> Unit) {
    val screen = object : TreehouseUi {
      @Composable
      override fun Show() = content()
    }
    ui = screen.asZiplineTreehouseUi(lifecycle).also { it.start(Screen()) }
    settle()
  }

  private fun run() {
    while (thread.isNotEmpty()) thread.removeFirst()()
  }

  private fun frame() {
    frameAsked = false
    log += "frame"
    lifecycle.sendFrame(0L)
  }

  private fun settle() {
    run()
    while (frameAsked) {
      frame()
      run()
    }
  }

  /** The host's call waits for the guest's thread. */
  private fun hostSends(widget: Int, tag: Int, vararg args: JsonPrimitive) {
    val id = sent.filterIsInstance<Create>().first { it.tag.value % GROUP == widget }.id
    val event = Event(id, EventTag(tag), args.toList())
    thread.addLast { ui!!.sendEvent(event) }
  }

  private fun hostTypes(text: String) = hostSends(FIELD, CHANGE, JsonPrimitive(text))

  /** What the host was sent of the field's text, newest last. */
  private fun texts(): List<String> = sent.filterIsInstance<PropertyChange>()
    .filter { it.widgetTag.value % GROUP == FIELD && it.propertyTag.value == VALUE }
    .map { (it.value as JsonPrimitive).content }

  @Composable private fun Chat(clearsItself: Boolean = false) {
    var text by rememberSaveable { mutableStateOf("") }
    var volume by remember { mutableStateOf(0f) }
    BackHandler { log += "back with '$text'" }
    Column {
      BasicTextField(text, onValueChange = {
        log += "text '$it'"
        text = it
        if (clearsItself && it.endsWith("\n")) {
          log += "sent"
          text = ""
        }
      })
      Slider(volume, onValueChange = {
        log += "slider $it"
        volume = it
      })
      Button(onClick = {
        log += "sent '$text'"
        text = ""
      }) {}
    }
  }

  /** [Chat] with "hello" typed and drawn. */
  private fun chat(clearsItself: Boolean = false) {
    show { Chat(clearsItself) }
    hostTypes("hello")
    settle()
    log.clear()
    sent.removeAll { it is PropertyChange }
  }

  @Test fun aSlidersBacklogIsItsNewestValue() {
    chat()
    for (i in 1..4) hostSends(SLIDER, CHANGE, JsonPrimitive(i / 4f))
    hostSends(BUTTON, CLICK)
    run()
    assertEquals(listOf("slider 1.0", "sent 'hello'"), log)
  }

  @Test fun aTextWaitsUntilTheClearIsSent() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes("helloy")
    run()
    assertEquals(listOf("sent 'hello'"), log)
    settle()
    assertEquals(listOf("sent 'hello'", "frame", "text 'helloy'", "frame"), log)
    assertEquals(listOf("", "helloy"), texts())
  }

  /** The user types after a click whose frame was sent: nothing is ahead of the text. */
  @Test fun aTextLongAfterAClickIsHandledAtOnce() {
    chat()
    hostSends(BUTTON, CLICK)
    settle()
    log.clear()
    hostTypes("y")
    run()
    assertEquals(listOf("text 'y'"), log)
  }

  @Test fun aFieldThatClearsItselfIsSentBeforeTheNextText() {
    chat(clearsItself = true)
    hostTypes("hello\n")
    hostTypes("hello\ny")
    run()
    assertEquals(listOf("text 'hello\n'", "sent"), log)
    settle()
    assertEquals(listOf("", "hello\ny"), texts())
  }

  @Test fun backSeesTheTextThatWaits() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes("helloy")
    thread.addLast { backs.last().handleOnBackPressed() }
    run()
    assertEquals(listOf("sent 'hello'", "text 'helloy'", "back with 'helloy'"), log)
  }

  @Test fun theSavedStateHasTheTextThatWaits() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes("helloy")
    var saved: StateSnapshot? = null
    thread.addLast { saved = ui!!.snapshotState() }
    run()
    assertEquals(listOf("sent 'hello'", "text 'helloy'"), log)
    assertTrue("helloy" in saved!!.content.toString(), saved!!.content.toString())
  }

  /** The host takes a failed save for a guest that cannot save, so the handler's error must reach it another way. */
  @Test fun anErrorInAHandlerThatASaveRunsIsTold() {
    val told = mutableListOf<Throwable>().also { uncaught = it }
    show {
      var text by remember { mutableStateOf("") }
      Column {
        BasicTextField(text, onValueChange = {
          check(it != "bad") { "the app's own error" }
          text = it
        })
        Button(onClick = { text = "" }) {}
      }
    }
    hostTypes("hello")
    settle()
    hostSends(BUTTON, CLICK)
    hostTypes("bad")
    var thrown: Throwable? = null
    thread.addLast { thrown = runCatching { ui!!.snapshotState() }.exceptionOrNull() }
    run()
    assertEquals("the app's own error", thrown?.message)
    assertEquals(listOf(thrown), told.toList<Throwable?>())
  }

  @Test fun aScreenThatClosesHandlesTheTextThatWaits() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes("helloy")
    thread.addLast {
      ui!!.close()
      ui = null
    }
    run()
    assertEquals(listOf("sent 'hello'", "text 'helloy'"), log)
  }

  // §37.6: a lambda's probe leaves a frame to the user.

  private fun showMoving(modifier: @Composable () -> Modifier = { Modifier }) = show {
    // The first place is probed while the screen settles; [more] adds one that waits.
    val x by animateFloatAsState(1f)
    Slider(0f, onValueChange = {})
    Button(onClick = {}) {}
    Box(modifier())
    if (more) Box(Modifier.offset { IntOffset((x * 300f).roundToInt(), 0) })
  }

  private var more by mutableStateOf(false)

  /** Shows the lambda, and sends five frames, each after [event]: how many of them had passed when it was probed. */
  private fun framesBeforeTheProbe(event: () -> Unit): Int {
    more = true
    run()
    frame()
    run()
    repeat(5) { passed ->
      val before = PerFrameProbeStats.totalCalls
      event()
      run()
      frame()
      run()
      if (PerFrameProbeStats.totalCalls - before > PROBE) return passed
    }
    return 5
  }

  @Test fun aQuietScreenIsProbedInTheNextFrame() {
    showMoving()
    assertEquals(0, framesBeforeTheProbe {})
  }

  @Test fun aSlidersMoveHasTheFrame() {
    showMoving()
    assertEquals(5, framesBeforeTheProbe { hostSends(SLIDER, CHANGE, JsonPrimitive(0.5f)) })
  }

  @Test fun aButtonsClickHasTheFrame() {
    showMoving()
    assertEquals(5, framesBeforeTheProbe { hostSends(BUTTON, CLICK) })
  }

  @Test fun aReportOfASizeDoesNotDelayAProbe() {
    var sizes = 0
    showMoving { Modifier.onSizeChanged { sizes++ } }
    assertEquals(
      0,
      framesBeforeTheProbe {
        // A modifier's event: the words of the size, then the handle of the first lambda.
        for (word in listOf(-1 - 40, -1 - 20, 0)) hostSends(BOX, MODIFIER, JsonPrimitive(word))
      },
    )
    assertEquals(1, sizes)
  }

  /** The same for a drawing, whose size the host reports by itself. */
  @Test fun aReportOfADrawingsSizeDoesNotDelayAProbe() {
    var width = 0f
    showMoving {
      Modifier.drawBehind {
        width = size.width
        drawCircle(Color.Red, radius = size.width / 2)
      }
    }
    assertEquals(
      0,
      framesBeforeTheProbe {
        for (word in listOf(-1 - 40, -1 - 20, 0)) hostSends(BOX, MODIFIER, JsonPrimitive(word))
      },
    )
    assertEquals(40f, width)
  }

  /** A host up to 0.5.0 keeps the service of a back callback for as long as the app runs ([backs] here). The screen must not stay with it. */
  @Test fun aClosedScreenIsNotKeptByItsBackCallback() {
    fun open(): WeakReference<Any> {
      val data = Any()
      show { BackHandler { log += "back $data" } }
      return WeakReference(data)
    }
    val data = open()
    ui!!.close()
    ui = null
    run()
    assertEquals(1, backs.size)
    repeat(50) {
      if (data.get() != null) {
        System.gc()
        Thread.sleep(20)
      }
    }
    assertNull(data.get())
  }

  /** The same while the screen stays: a handler that left the composition. A press that already waited still reaches it, as before. */
  @Test fun aBackHandlerThatLeftIsReleasedBehindThePressesThatWait() {
    var shown by mutableStateOf(true)
    show { if (shown) BackHandler { log += "back" } }
    shown = false
    Snapshot.sendApplyNotifications()
    run()
    thread.addLast { backs.single().handleOnBackPressed() }
    frame()
    run()
    assertEquals(1, log.count { it == "back" })
    backs.single().handleOnBackPressed()
    assertEquals(1, log.count { it == "back" })
  }

  /** A handler whose dispatcher changes gives its callback a second time before the first service is released. */
  @Test fun aBackCallbackGivenAgainStillTellsWhetherItIsEnabled() {
    var dispatcher: OnBackPressedDispatcher? = null
    show { dispatcher = LocalOnBackPressedDispatcher.current }
    val callback = object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        log += "back"
      }
    }
    dispatcher!!.addCallback(callback).cancel()
    dispatcher!!.addCallback(callback)
    run()
    callback.isEnabled = false
    assertEquals(listOf(true, false), backs.map { it.isEnabled.value })
    callback.isEnabled = true
    backs.last().handleOnBackPressed()
    assertEquals(1, log.count { it == "back" })
    assertEquals(true, backs.last().isEnabled.value)
  }

  /** The app's own error while its screen ends does not keep the screen. */
  @Test fun aScreenWhoseEffectsThrowAtTheEndIsNotKeptByItsBackCallback() {
    show {
      BackHandler { log += "back" }
      DisposableEffect(Unit) { onDispose { error("at the end") } }
    }
    assertFailsWith<IllegalStateException> { ui!!.close() }
    ui = null
    run()
    backs.single().handleOnBackPressed()
    assertEquals(0, log.count { it == "back" })
  }

  private inner class Screen : ZiplineTreehouseUi.Host {
    override val stateSnapshot: StateSnapshot? get() = null
    override val uiConfigurations = MutableStateFlow(UiConfiguration())

    override fun sendChanges(changes: List<Change>) {
      sent += changes
    }

    override fun addOnBackPressedCallback(onBackPressedCallbackService: OnBackPressedCallbackService): CancellableService {
      backs += onBackPressedCallbackService
      return object : CancellableService {
        override fun cancel() = Unit
        override fun close() = Unit
      }
    }
  }

  private inner class Frames : AppLifecycle.Host {
    override val hostProtocolVersion: RedwoodVersion get() = hostRedwoodVersion
    override val hostFeatures: List<String> get() = listOf(KeliverHostFeatures.RECORDED_DRAW_1)

    override fun requestFrame() {
      frameAsked = true
    }

    override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = error("unexpected")

    override fun onUnknownEventNode(id: Id, tag: EventTag) = error("unexpected")

    override fun handleUncaughtException(exception: Throwable) {
      (uncaught ?: throw exception) += exception
    }
  }

  /** The schema's tags: they are on the wire, so they never change. */
  private companion object {
    const val BOX = 2
    const val FIELD = 34
    const val SLIDER = 76
    const val BUTTON = 18

    /** A widget of a dependency of the root schema has the dependency's number before its tag. */
    const val GROUP = 1_000_000

    const val CLICK = 1
    const val VALUE = 1
    const val CHANGE = 2
    const val MODIFIER = 1000

    /** Fewer calls than any probe makes. */
    const val PROBE = 50L
  }
}
