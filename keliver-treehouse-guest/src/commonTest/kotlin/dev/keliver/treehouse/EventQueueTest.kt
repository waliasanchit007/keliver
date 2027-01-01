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
@file:OptIn(RedwoodCodegenApi::class)

package dev.keliver.treehouse

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNull
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.EventDelivery
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventSink
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

/**
 * U91 and U87 (docs/COMPOSE_GENERATOR_DESIGN.md §57.1): what [EventQueue] merges, what it holds, and that nothing changes places.
 *
 * [thread] is the guest's thread: the host's calls and the guest's own tasks, one after the other, in the order they were posted.
 */
class EventQueueTest {
  private val thread = ArrayDeque<() -> Unit>()
  private val dispatcher = object : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) {
      thread.addLast { block.run() }
    }
  }
  private var framesAsked = 0
  private val clock = BroadcastFrameClock { framesAsked++ }
  private val scope = CoroutineScope(dispatcher + clock + Job())

  /** What the app's handlers were called with, and the frames sent, in order. */
  private val log = mutableListOf<String>()

  private val widgets = Widgets()
  private val events = EventQueue(scope, clock, widgets)

  private var text by mutableStateOf("")

  /** What the host was sent of [text]: with how many of the field's events were handled. */
  private var host = "" to 0
  private var answered = 0

  /** The recomposer is waiting before the first event comes. */
  @BeforeTest fun start() = run()

  @AfterTest fun close() {
    events.close()
    scope.cancel()
    recomposer.dispose()
  }

  // Compose's recomposer, as far as frames go: a write is applied by a task of its own, that wakes the recomposer in another, and only
  // then is it in line for a frame.
  private val heard = Channel<Unit>(Channel.CONFLATED)
  private val recomposer = Snapshot.registerApplyObserver { _, _ -> heard.trySend(Unit) }
  private var applying = false
  private val writes = Snapshot.registerGlobalWriteObserver {
    if (!applying) {
      applying = true
      scope.launch {
        applying = false
        Snapshot.sendApplyNotifications()
      }
    }
  }

  init {
    scope.launch {
      for (ignored in heard) clock.withFrameNanos { host = text to answered }
    }
  }

  @AfterTest fun forgetWrites() = writes.dispose()

  // The host's half: each event is a call that waits for the guest's thread.

  private fun hostSends(widget: Int, tag: Int, vararg args: Int) {
    val event = Event(Id(widget), EventTag(tag), args.map(::JsonPrimitive))
    thread.addLast { events.sendEvent(event) }
  }

  private fun hostTypes(field: Int, value: String) {
    val event = Event(Id(field), EventTag(TEXT), listOf(JsonPrimitive(value)))
    thread.addLast { events.sendEvent(event) }
  }

  private fun frame() {
    events.beforeFrame()
    clock.sendFrame(0L)
    log += "frame"
    events.frameSent()
  }

  /** Everything that waits for the thread, and what that posts. */
  private fun run() {
    while (thread.isNotEmpty()) thread.removeFirst()()
  }

  private fun settle() {
    do {
      run()
      val asked = framesAsked
      if (clock.hasAwaiters) frame()
      run()
    } while (clock.hasAwaiters || asked != framesAsked)
  }

  /** The widgets, as the generated code writes their event lambdas. */
  private inner class Widgets : EventSink {
    val handlers = mutableMapOf<Int, (String) -> Unit>()
    val gone = mutableSetOf<Int>()

    override fun sendEvent(event: Event) {
      val id = event.id.value
      if (id in gone) {
        log += "stale $id"
        return
      }
      val arg = event.args.joinToString(",") { (it as JsonPrimitive).content }
      val handler = handlers[id] ?: { log += "$id:${event.tag.value}($arg)" }
      when (event.tag.value) {
        VALUE -> if (EventDelivery.current?.newestIsEnough() != true) handler(arg)
        TEXT -> if (EventDelivery.current?.textIsAhead() != true) {
          answered++
          handler(arg)
        }
        else -> handler(arg)
      }
    }
  }

  @Test fun aSlowHandlerAnd200Values() {
    // Each call to the handler takes the time in which the finger makes five more moves.
    var moves = 0
    val seen = mutableListOf<Int>()
    fun move() {
      if (moves < 200) hostSends(SLIDER, VALUE, ++moves)
    }
    widgets.handlers[SLIDER] = {
      seen += it.toInt()
      repeat(5) { move() }
    }
    move()
    run()
    assertThat(seen.last()).isEqualTo(200)
    assertThat(seen).isEqualTo(seen.sorted())
    // One call for each five moves, so the handler is never behind by more than what came while it ran.
    assertThat(seen).hasSize(41)
  }

  @Test fun aQuickHandlerGetsEveryValue() {
    for (i in 1..5) {
      hostSends(SLIDER, VALUE, i)
      run()
    }
    assertThat(log).containsExactly("1:2(1)", "1:2(2)", "1:2(3)", "1:2(4)", "1:2(5)")
  }

  @Test fun theEndOfADragComesAfterTheNewestValue() {
    hostSends(SLIDER, VALUE, 1)
    hostSends(SLIDER, VALUE, 2)
    hostSends(SLIDER, VALUE, 3)
    hostSends(SLIDER, FINISHED)
    hostSends(SLIDER, VALUE, 4)
    hostSends(SLIDER, VALUE, 5)
    run()
    assertThat(log).containsExactly("1:2(3)", "1:3()", "1:2(5)")
  }

  @Test fun twoSlidersAtOnceKeepTheirOrder() {
    hostSends(SLIDER, VALUE, 1)
    hostSends(SLIDER, VALUE, 2)
    hostSends(OTHER_SLIDER, VALUE, 10)
    hostSends(OTHER_SLIDER, VALUE, 11)
    hostSends(SLIDER, VALUE, 3)
    run()
    assertThat(log).containsExactly("1:2(2)", "2:2(11)", "1:2(3)")
  }

  @Test fun clicksAreNeverMergedAndAValueIsHandledBeforeThem() {
    hostSends(SLIDER, VALUE, 1)
    hostSends(BUTTON, CLICK)
    hostSends(BUTTON, CLICK)
    hostSends(SLIDER, VALUE, 2)
    run()
    assertThat(log).containsExactly("1:2(1)", "3:1()", "3:1()", "1:2(2)")
  }

  /** What a drag modifier reports is a distance: the host adds up what may be added (§57), and the guest hands on each that comes. */
  @Test fun deltasAreNeverMergedHere() {
    for (i in 1..3) hostSends(SLIDER, DRAG, i)
    run()
    assertThat(log).containsExactly("1:-1000(1)", "1:-1000(2)", "1:-1000(3)")
  }

  @Test fun aFrameDrawsTheValueThatWaits() {
    hostSends(SLIDER, VALUE, 1)
    thread.removeFirst()()
    assertThat(log).isEmpty()
    frame()
    assertThat(log).containsExactly("1:2(1)", "frame")
    run()
    assertThat(log).hasSize(2)
  }

  @Test fun aSheetDismissedBetweenTwoValues() {
    hostSends(SLIDER, VALUE, 1)
    hostSends(SHEET, CLICK)
    hostSends(SLIDER, VALUE, 2)
    hostSends(SLIDER, VALUE, 3)
    hostSends(BUTTON, CLICK)
    widgets.handlers[SHEET] = {
      log += "dismissed"
      widgets.gone += SLIDER
    }
    run()
    // The values that come after it find no widget: each is dropped where it always was, and none waits.
    assertThat(log).containsExactly("1:2(1)", "dismissed", "stale 1", "stale 1", "3:1()")
  }

  @Test fun aHandlerThatThrowsHasHadItsEvent() {
    widgets.handlers[SLIDER] = { error("the app's own") }
    hostSends(SLIDER, VALUE, 1)
    hostSends(BUTTON, CLICK)
    thread.removeFirst()()
    val failure = runCatching { thread.removeFirst()() }.exceptionOrNull()
    assertThat(failure?.message).isEqualTo("the app's own")
    assertThat(EventDelivery.current).isNull()
    hostSends(BUTTON, CLICK)
    run()
    assertThat(log).containsExactly("3:1()")
  }

  // Text.

  private fun chat() {
    widgets.handlers[FIELD] = {
      text = it
      log += "text '$it'"
    }
    widgets.handlers[BUTTON] = {
      log += "sent '$text'"
      text = ""
    }
    hostTypes(FIELD, "hello")
    settle()
    log.clear()
  }

  @Test fun aClearOnSendIsSentBeforeTheKeystrokesThatWaited() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "helloy")
    hostTypes(FIELD, "helloyo")
    run()
    // The clear is not handled away: both keystrokes wait for the frame.
    assertThat(log).containsExactly("sent 'hello'")
    frame()
    assertThat(host).isEqualTo("" to 1)
    settle()
    assertThat(log).containsExactly("sent 'hello'", "frame", "text 'helloy'", "text 'helloyo'", "frame")
    assertThat(host).isEqualTo("helloyo" to 3)
  }

  @Test fun aSecondSendWaitsBehindTheKeystrokeBeforeIt() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "helloy")
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "helloyo")
    settle()
    assertThat(log).containsExactly(
      "sent 'hello'",
      "frame",
      "text 'helloy'",
      "sent 'helloy'",
      "frame",
      "text 'helloyo'",
      "frame",
    )
  }

  /** The handler clears through a flow, as a view model does: its collector writes the state some tasks later. */
  @Test fun aClearThatArrivesThroughAFlow() {
    chat()
    val flow = MutableStateFlow("hello")
    scope.launch { flow.collect { text = it } }
    settle()
    widgets.handlers[BUTTON] = { flow.value = "" }
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "helloy")
    run()
    assertThat(answered).isEqualTo(1)
    frame()
    assertThat(host).isEqualTo("" to 1)
    settle()
    assertThat(host).isEqualTo("helloy" to 2)
  }

  /** A change that no event made: a message sent from a coroutine. */
  @Test fun aClearThatNoEventMade() {
    chat()
    text = ""
    hostTypes(FIELD, "helloy")
    run()
    assertThat(answered).isEqualTo(1)
    settle()
    assertThat(host).isEqualTo("helloy" to 2)
    assertThat(log).containsExactly("frame", "text 'helloy'", "frame")
  }

  /** The field's own handler is what a keystroke is for: the next one does not wait for a frame, however slow the frames are. */
  @Test fun aHeldKeyIsNotHeldBack() {
    chat()
    hostTypes(FIELD, "hell")
    hostTypes(FIELD, "hel")
    hostTypes(FIELD, "he")
    run()
    assertThat(log).containsExactly("text 'hell'", "text 'hel'", "text 'he'")
  }

  @Test fun everyTextIsHandledAndNoneIsMerged() {
    chat()
    hostSends(BUTTON, CLICK)
    for (i in 1..20) hostTypes(FIELD, "x".repeat(i))
    settle()
    assertThat(answered).isEqualTo(21)
    assertThat(host).isEqualTo("x".repeat(20) to 21)
  }

  /** A handler that changes nothing on the screen: the text waits for a frame, which is asked for, and does not wait for ever. */
  @Test fun aHandlerThatChangesNoState() {
    chat()
    widgets.handlers[BUTTON] = {}
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "hello!")
    settle()
    assertThat(host).isEqualTo("hello!" to 2)
  }

  /** An app that writes state all the time (a clock on the screen) delays a text by one frame at most. */
  @Test fun aStateThatChangesInEveryFrame() {
    chat()
    var ticks by mutableStateOf(0)
    hostTypes(FIELD, "hello!")
    ticks++
    hostTypes(FIELD, "hello!!")
    var frames = 0
    while (answered < 3) {
      run()
      ticks++
      frame()
      ticks++
      frames++
    }
    run()
    assertThat(frames).isLessThan(4)
    assertThat(text).isEqualTo("hello!!")
  }

  /** A pasted code that one box's handler splits over all: what was typed into another box before that was drawn waits. */
  @Test fun aTextOfAnotherFieldWaits() {
    chat()
    hostTypes(FIELD, "12")
    hostTypes(OTHER_FIELD, "3")
    run()
    assertThat(log).containsExactly("text '12'")
    settle()
    assertThat(log).containsExactly("text '12'", "frame", "5:4(3)")
  }

  /** A frame that comes before the recomposer has heard of the clear does not draw it, so it lets nothing go. */
  @Test fun aFrameThatIsTooEarlyDoesNotCount() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "helloy")
    thread.removeFirst()()
    thread.removeFirst()()
    frame()
    assertThat(host).isEqualTo("hello" to 1)
    run()
    assertThat(answered).isEqualTo(1)
    settle()
    assertThat(log).containsExactly("sent 'hello'", "frame", "frame", "text 'helloy'", "frame")
  }

  /** Back and save come after the events that wait, and must see what they did; the queue goes on after them. */
  @Test fun aFlushHandlesATextThatWaits() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "helloy")
    hostSends(SLIDER, VALUE, 1)
    run()
    assertThat(log).containsExactly("sent 'hello'")
    events.flush()
    assertThat(log).containsExactly("sent 'hello'", "text 'helloy'", "1:2(1)")
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "helloyo")
    run()
    assertThat(log.last()).isEqualTo("sent 'helloy'")
    settle()
    assertThat(host).isEqualTo("helloyo" to 3)
  }

  /** Any frame sends what was changed before it, asked for by a text or not. */
  @Test fun aTextAfterAClickThatWasDrawnIsHandledAtOnce() {
    chat()
    hostSends(BUTTON, CLICK)
    settle()
    log.clear()
    hostTypes(FIELD, "y")
    run()
    assertThat(log).containsExactly("text 'y'")
  }

  /** A field whose handler hands its text to a flow: each letter's own change is drawn before the next is typed. */
  @Test fun lettersThroughAFlowAreHandledAtOnce() {
    chat()
    val flow = MutableStateFlow("hello")
    scope.launch { flow.collect { text = it } }
    settle()
    widgets.handlers[FIELD] = {
      log += "text '$it'"
      flow.value = it
    }
    log.clear()
    for (letters in listOf("hello!", "hello!!", "hello!!!")) {
      hostTypes(FIELD, letters)
      run()
      assertThat(log).containsExactly("text '$letters'")
      settle()
      log.clear()
    }
    assertThat(host).isEqualTo("hello!!!" to 4)
  }

  /** A chat field that sends on Enter clears itself in its own handler: what was typed behind it waits, as behind a button. */
  @Test fun aFieldThatClearsItself() {
    chat()
    widgets.handlers[FIELD] = {
      text = it
      log += "text '${it.trim()}'"
      if (it.endsWith("\n")) text = ""
    }
    hostTypes(FIELD, "hello\n")
    hostTypes(FIELD, "hello\ny")
    run()
    assertThat(log).containsExactly("text 'hello'")
    frame()
    assertThat(host).isEqualTo("" to 2)
    settle()
    assertThat(answered).isEqualTo(3)
  }

  /** The user deletes the whole text: that is the field's own answer, and nothing waits for it. */
  @Test fun aTextDeletedByTheUserHoldsNothingBack() {
    chat()
    hostTypes(FIELD, "")
    hostTypes(FIELD, "y")
    run()
    assertThat(log).containsExactly("text ''", "text 'y'")
  }

  @Test fun aScreenThatClosesLosesNoEvent() {
    chat()
    hostSends(BUTTON, CLICK)
    hostTypes(FIELD, "helloy")
    hostSends(SLIDER, VALUE, 1)
    hostSends(SLIDER, VALUE, 2)
    run()
    assertThat(log).containsExactly("sent 'hello'")
    events.close()
    assertThat(log).containsExactly("sent 'hello'", "text 'helloy'", "1:2(2)")
  }

  private companion object {
    const val SLIDER = 1
    const val OTHER_SLIDER = 2
    const val BUTTON = 3
    const val FIELD = 4
    const val OTHER_FIELD = 5
    const val SHEET = 6

    const val CLICK = 1
    const val VALUE = 2
    const val FINISHED = 3
    const val TEXT = 4
    const val DRAG = -1000
  }
}
