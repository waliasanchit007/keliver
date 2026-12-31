/*
 * Copyright (C) 2027 Keliver contributors.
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
@file:OptIn(RedwoodCodegenApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.bench

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyWindowSizing
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Text
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/*
 * A lazy list's first window (docs/COMPOSE_GENERATOR_DESIGN.md §61): the guest's work in the frame that first shows the rows, and in
 * the frames until the window is full. QuickJsProfile.kt `firstwindow=1` runs it, one call per frame, timed on the JVM's clock.
 *
 * `now` is the list as it ships. `staged` is the PROPOSED behaviour, written here in the rows because the runtime does not have it:
 * the rows the screen holds are composed first and every other row of the window is one Spacer, then two rows a frame get their
 * content. How many rows the screen holds is given ([FirstWindowCase.fit]), so the cost of finding it out is not in these numbers.
 */
internal enum class FirstWindowCase(val rows: Int, val fit: Int, val late: Boolean) {
  /** 20 rows of 26 widgets; four fill the screen. */
  tall(20, 4, late = false),

  /** 40 rows of 48 dp: a screen holds as many as the window has, so nothing may be left for later. */
  small(40, 15, late = false),

  /** A conversation of rows of different kinds and heights, newest at the bottom, whose history arrives after the first frame. */
  chat(30, 4, late = true),
}

internal class FirstWindowRun(private val case: FirstWindowCase, private val staged: Boolean) {
  private val dispatcher = ManualDispatcher()
  private val clock = BroadcastFrameClock()
  private var frameNanos = 0L
  private val errors = ArrayList<Throwable>()
  private val scope = CoroutineScope(dispatcher + clock + Job() + CoroutineExceptionHandler { _, t -> errors += t })
  private var bytes = 0
  private val adapter = ProfileAdapter(
    json = Json,
    hostVersion = guestRedwoodVersion,
    widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory,
    encoding = Encoding.KOTLINX,
    timeCalls = false,
    sendChanges = { changes -> bytes += JSON.stringify(changes).length },
  )
  private var count by mutableIntStateOf(if (case.late) 0 else case.rows)
  private val composition = run {
    LazyWindowSizing.forgetMeasuredViewports()
    ProtocolRedwoodComposition(
      scope = scope,
      guestAdapter = adapter,
      widgetVersion = 1U,
      onBackPressedDispatcher = object : OnBackPressedDispatcher {
        override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
          override fun cancel() = Unit
        }
      },
      saveableStateRegistry = null,
      uiConfigurations = MutableStateFlow(UiConfiguration()),
    )
  }

  /** What precedes the measured frame: for a late history, the page without it, laid out and reported by the host. */
  fun prepare(): String {
    if (case.late) {
      compose()
      adapter.emitChanges()
      report(last = 0)
      do {
        val more = frame()
      } while (more)
    }
    return state(more = true)
  }

  /** The measured frame: the first one that has the rows. */
  fun first(): String {
    reset()
    if (case.late) {
      count = case.rows
      frame()
    } else {
      compose()
      adapter.emitChanges()
    }
    // The host lays the rows out and says what it shows; the guest hears it before its next frame.
    val result = state(more = true)
    report(last = case.fit - 1)
    return result
  }

  /** One later frame. */
  fun next(): String {
    reset()
    return state(more = frame())
  }

  fun close() {
    composition.cancel()
    scope.cancel()
    dispatcher.drain()
  }

  private fun compose() = composition.setContent { FirstWindowList(case, count, staged) }

  private fun reset() {
    adapter.stats.reset()
    bytes = 0
  }

  private fun report(last: Int) {
    val id = adapter.lazyColumns.single()
    adapter.sendEvent(Event(Id(id), EventTag(LAZY_VIEWPORT_TAG), listOf(JsonPrimitive(0), JsonPrimitive(last), JsonPrimitive(0))))
  }

  /** One frame as `StandardAppLifecycle.sendFrame` runs it; false when nothing waited for it. */
  private fun frame(): Boolean {
    dispatcher.drain()
    val waited = clock.hasAwaiters
    if (waited) {
      frameNanos += 16_666_667L
      clock.sendFrame(frameNanos)
    }
    dispatcher.drain()
    adapter.emitChanges()
    if (errors.isNotEmpty()) throw errors.first()
    return waited
  }

  private fun state(more: Boolean) = """{"more":$more,"creates":${adapter.stats.creates},"bytes":$bytes}"""
}

@Composable
private fun FirstWindowList(case: FirstWindowCase, count: Int, staged: Boolean) {
  val ready = remember { mutableIntStateOf(case.fit) }
  if (staged && count > 0) {
    // The window after the host's first report: 15 rows from the last one it shows.
    val end = minOf(count, case.fit + 14)
    LaunchedEffect(Unit) {
      while (ready.intValue < end)withFrameNanos { ready.intValue += ROWS_PER_FRAME }
    }
  }
  LazyColumn(reverseLayout = case == FirstWindowCase.chat) {
    items(count, key = { it }) { i ->
      if (!staged) {
        FirstWindowRow(case, i)
      } else {
        val real by remember { derivedStateOf { i < ready.intValue } }
        if (real) FirstWindowRow(case, i) else Spacer(Modifier.fillMaxWidth().height(48.dp))
      }
    }
  }
}

private const val ROWS_PER_FRAME = 2

@Composable
private fun FirstWindowRow(case: FirstWindowCase, i: Int) = when (case) {
  FirstWindowCase.tall -> TallRow(i)
  FirstWindowCase.small -> SmallRow(i)
  FirstWindowCase.chat -> when (i % 5) {
    0, 2 -> Bubble(i)
    1 -> TallRow(i)
    3 -> Choices(i)
    else -> Steps(i)
  }
}

private val card = Color(0xFFF3EDF7)
private val accent = Color(0xFF6750A4)

/** 26 widgets: a header, four lines of label and value, a line of text and two actions. */
@Composable
private fun TallRow(i: Int) {
  Column(Modifier.fillMaxWidth().padding(12.dp).background(card, RoundedCornerShape(12.dp)).padding(16.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(40.dp).background(accent, RoundedCornerShape(20.dp)))
      Column(Modifier.padding(start = 12.dp)) {
        Text("Trip $i", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Two nights, ${i % 4 + 1} guests", fontSize = 14.sp)
      }
    }
    repeat(4) { line ->
      Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Detail ${line + 1}", fontSize = 14.sp)
        Text("Value ${i * 7 + line}", fontSize = 14.sp, fontWeight = FontWeight.Medium)
      }
    }
    Text("The plan can change until the day before you leave.", Modifier.padding(top = 8.dp), fontSize = 14.sp)
    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Chip("Open")
      Chip("Share")
      Chip("Later")
    }
  }
}

/** Two widgets in a row of 48 dp, with their row: 3. */
@Composable
private fun SmallRow(i: Int) {
  Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Text("Row $i", Modifier.weight(1f), fontSize = 16.sp)
    Text("${i * 3}", fontSize = 14.sp)
  }
}

@Composable
private fun Bubble(i: Int) {
  Box(Modifier.fillMaxWidth().padding(12.dp)) {
    Column(Modifier.background(card, RoundedCornerShape(16.dp)).padding(12.dp)) {
      Text("Message $i: we would like to arrive late on Friday, is that possible, and is there a place to leave the car?", fontSize = 16.sp)
      Text("10:${10 + i}", fontSize = 12.sp)
    }
  }
}

@Composable
private fun Choices(i: Int) {
  Column(Modifier.fillMaxWidth().padding(12.dp)) {
    Text("What should we do next? ($i)", fontSize = 16.sp)
    repeat(4) { Row(Modifier.padding(top = 8.dp)) { Chip("Choice ${it + 1}") } }
  }
}

@Composable
private fun Steps(i: Int) {
  Column(Modifier.fillMaxWidth().padding(12.dp).background(card, RoundedCornerShape(12.dp)).padding(16.dp)) {
    Text("Your plan ($i)", fontSize = 18.sp, fontWeight = FontWeight.Bold)
    repeat(7) { step ->
      Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).background(accent, RoundedCornerShape(12.dp)))
        Column(Modifier.padding(start = 12.dp)) {
          Text("Step ${step + 1}", fontSize = 14.sp, fontWeight = FontWeight.Medium)
          Text("Takes ${step * 5 + 10} minutes", fontSize = 12.sp)
        }
      }
    }
  }
}

@Composable
private fun Chip(text: String) {
  Box(Modifier.background(accent, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
    Text(text, color = Color.White, fontSize = 14.sp)
  }
}

/** `fw:<case>,<now|staged>` starts a run; `fwprepare`, `fwfirst` and `fwnext` are its calls. */
internal object FirstWindowProfile {
  private var run: FirstWindowRun? = null

  fun init(arg: String): String {
    run?.close()
    run = FirstWindowRun(FirstWindowCase.valueOf(arg.substringBefore(',')), arg.substringAfter(',') == "staged")
    return "{}"
  }

  fun prepare(): String = run!!.prepare()
  fun first(): String = run!!.first()
  fun next(): String = run!!.next()
}
