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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.perframe

import androidx.compose.runtime.State
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RecordedDrawForm
import dev.keliver.compose.wire.WireDepth
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine
import kotlin.math.max
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the drawings of a page may do in one guest frame to find how they follow their animations (docs/MOVING_DRAWINGS.md, "Cost"), all
 * of them together. The guest has one thread, so whatever they take the page waits for. Counted in numbers looked at, not in
 * milliseconds, so that a drawing arrives after the same frames on every run.
 */
@KeliverGeneratedApi
public object DrawingBudget {
  /** About a millisecond on a laptop. Tests that compare every frame raise it. */
  public var perFrame: Int = PER_FRAME
    set(value) {
      field = value
      left = value
    }

  public const val PER_FRAME: Int = 900

  internal var left = PER_FRAME
  private var frame = 0L

  /** A frame begins; asked by every drawing with work to do. */
  internal fun begin(nanos: Long) {
    if (nanos == frame) return
    frame = nanos
    left = perFrame
  }

  /** Takes [units] of what is left, or leaves it for a later frame. A frame that has done nothing yet always gives them. */
  internal fun takes(units: Int): Boolean {
    if (left < units && left < perFrame) return false
    left -= units
    return true
  }

  /** A drawing of [commands] commands was recorded at rest in this frame. */
  internal fun recorded(commands: Int) {
    left -= RECORD * commands
  }
}

/** The most trial runs one new recording may cost, over all its restarts. */
internal const val MAX_RUNS = 96

/** Of them, for the first look, which has room beyond the targets ([SeenRange.roomy]): a number may be hard to follow only there. */
private const val ROOM_RUNS = 56

/** For [DrawingBudget], in its units: one command recorded, one recorded and sent as JSON, and one moving number as JSON. */
private const val RECORD = 30
private const val SEND = 50
private const val SEND_MOVE = 20

/** A trial run read the size, which is not known yet. */
internal class NeedsSize : Exception()

/** A trial run read values the runs before it did not. */
private class AlsoReads(val reads: Map<Any, Any?>, val readers: Map<Any, () -> Any?>) : Exception()

/** The states the trial runs read, with the values they had. A list or a map gives its own unchanging copy. */
internal class Stamps {
  private val seen = LinkedHashMap<Any, Any?>()
  private val new = LinkedHashSet<Any>()

  fun read(state: Any) {
    if (state !in seen) new += state
  }

  /** After a run, whose reads are the values these still have. */
  fun keep() {
    if (new.isEmpty()) return
    Snapshot.withoutReadObservation { for (s in new) seen[s] = now(s) }
    new.clear()
  }

  /** Whether all are as they were. Inside a recording it also subscribes the recording to them. */
  fun fresh(): Boolean {
    var fresh = true
    for ((s, v) in seen) if (now(s) != v) fresh = false
    return fresh
  }

  private fun now(s: Any): Any? = when (s) {
    is State<*> -> s.value
    is SnapshotStateList<*> -> s.toList()
    is SnapshotStateMap<*, *> -> s.toMap()
    else -> null
  }
}

/** How a drawing follows [reads]: true for the drawing [key] while [stamps] are fresh, and to be checked for any other. */
internal class Fit(
  val key: Any?,
  val stamps: Stamps,
  val reads: List<Any>,
  /** Of the values only a trial run read: how to read them. */
  val more: Map<Any, () -> Any?>,
  val rest: DoubleArray,
  val model: DrawingModel,
  /** The part of [model] that the drawing at [rest] is of, or null ([DrawingModel.drawn]). */
  val drawn: ModelPart?,
  val flat: Boolean,
)

/**
 * The search for a [Fit], which stops when the frame's budget is spent and goes on at the next frame ([go]). [prior] is an earlier fit
 * that may still hold. [inputs] are the values read at rest, and where each stands ([stood], as numbers).
 */
internal class DrawingJob(
  val key: Any?,
  private val inputs: LinkedHashMap<Any, Any?>,
  private val still: JsonArray,
  private val run: DrawingRun,
  private var prior: Fit?,
  val stood: List<Double>,
  private val range: (Any) -> SeenRange,
) : Continuation<Fit> {
  override val context get() = EmptyCoroutineContext

  /** What it found, or why it found nothing. */
  var result: Result<Fit>? = null
    private set

  /** What it takes to record and send the drawing with what was found, for [DrawingBudget.takes]. */
  val sending: Int
    get() = SEND * still.size + SEND_MOVE * (result?.getOrNull()?.model?.parts?.sumOf { it.moves.size } ?: 0)

  val stamps = Stamps()
  private val more = LinkedHashMap<Any, () -> Any?>(prior?.takeIf { it.key == key }?.more.orEmpty())
  private var runs = 0
  private var room = true

  /** One of each for all runs: they are most of what a small drawing's run would cost. */
  private var probe = ProbeRun()
  private val values = HashMap<Any, Any?>()
  private var wrote = false
  private var started = false
  private var waiting: Continuation<Unit>? = null

  /** Works until it is done or the budget is spent. */
  fun go() {
    Snapshot.observe(readObserver = stamps::read, writeObserver = { wrote = true }) {
      if (!started) {
        started = true
        suspend { solve() }.startCoroutine(this)
      } else {
        waiting?.also { waiting = null }?.resume(Unit)
      }
    }
  }

  override fun resumeWith(result: Result<Fit>) {
    this.result = result
  }

  private fun spent(units: Int): Boolean {
    DrawingBudget.left -= units
    return DrawingBudget.left <= 0
  }

  private suspend fun pause() = suspendCoroutine { waiting = it }

  private suspend fun solve(): Fit {
    var inside = false
    var flat = prior?.flat ?: true
    while (true) {
      val known = prior
      if (inputs.size > RecordedDrawForm.MAX_INPUTS) {
        throw Unfollowable("it reads ${inputs.size} moving values (at most ${RecordedDrawForm.MAX_INPUTS})", wider = false)
      }
      val stands = stands(inputs, range)
      try {
        val axes = known?.model?.axes ?: stands.flatMapIndexed { n, s -> s.axes(n, inside, sampled = room && !inside) }
        val near = stands.flatMapIndexed { n, s -> s.axes(n, inside, sampled = false) }
        room = room && axes.any { a -> near.none { it.slot == a.slot && it.low == a.low && it.high == a.high } }
        val rest = restOf(axes, stands)
        val sampler = DrawingSampler(axes, rest, stands.none { it.read is RemoteRead }, still, { flat(axes, stands, it, flat) }, { p -> trial(axes, stands, p) { run.trial() } }, ::spent, ::pause)
        if (known != null) {
          val sure = known.key == key && known.stamps.fresh()
          val holds = try {
            sampler.holds(known.model, sure)
          } catch (e: Unfollowable) {
            false
          }
          if (holds) return fit(if (sure) known.stamps else stamps, known.reads, rest, known.model, sampler, flat)
          prior = null
          inside = known.model.inside
        }
        return fit(stamps, inputs.keys.toList(), rest, sampler.fit(inside), sampler, flat)
      } catch (e: AlsoReads) {
        inputs += e.reads
        more += e.readers
        prior = null
      } catch (e: NotFlat) {
        if (!flat) throw Unfollowable("it draws something else each time it runs")
        flat = false
      } catch (e: Unfollowable) {
        // It may fail only between targets it has not had, or where a spring overshoots: the host then draws a straight continuation there.
        if (inside || !e.wider) throw e
        if (room && runs > ROOM_RUNS) room = false else inside = true
      }
    }
  }

  /** The result, unless a host would not read what is sent for it: it would leave the form out, and the drawing would jump without a word. */
  private suspend fun fit(stamps: Stamps, reads: List<Any>, rest: DoubleArray, model: DrawingModel, sampler: DrawingSampler, flat: Boolean): Fit {
    val drawn = model.drawn(rest, sampler.at(rest))
    if (still.size >= WireDepth.MAX_COMMANDS) {
      throw Unfollowable("it has ${still.size} commands, and with how they move more than a host reads (${WireDepth.MAX_COMMANDS})", wider = false)
    }
    val count = ValueCount()
    for (command in still) count.add(command, 0)
    model.json(drawn)?.forEach { count.add(it, FORM_DEPTH) }
    if (count.values + FORM_VALUES > WireDepth.MAX_COMMAND_VALUES || count.deepest > WireDepth.MAX) {
      throw Unfollowable(
        "its commands and how they move are more than a host reads (${count.values} arrays and objects, ${count.deepest} inside each other; " +
          "at most ${WireDepth.MAX_COMMAND_VALUES} and ${WireDepth.MAX}); put what does not move in a drawing of its own",
        wider = false,
      )
    }
    return Fit(key, stamps, reads, more, rest, model, drawn, flat)
  }

  private fun flat(axes: List<Axis>, stands: List<Stand>, point: DoubleArray, flat: Boolean): FlatRecording {
    val into = FlatRecording()
    if (flat) trial(axes, stands, point) { run.flat(into) } else into.json(trial(axes, stands, point) { run.trial() })
    return into
  }

  /** Runs [record] with each value where [point] puts it. */
  private inline fun <R> trial(axes: List<Axis>, stands: List<Stand>, point: DoubleArray, record: () -> R): R {
    // Without room it may still be found. Never by leaving out where a spring overshoots: nobody has seen it fail there.
    if (++runs > if (room) ROOM_RUNS else MAX_RUNS) throw Unfollowable("how its numbers change is not found in $MAX_RUNS trial runs", wider = room)
    probe.values = values.also { valuesAt(axes, stands, point, it) }
    val result = try {
      Result.success(probing(probe, record))
    } catch (e: Throwable) { // On Kotlin/JS the engine's own errors (a RangeError) are no `Exception`.
      Result.failure(e)
    }
    stamps.keep()
    if (!run.ready) throw NeedsSize()
    if (probe.discovered.isNotEmpty()) {
      val found = probe
      probe = ProbeRun()
      throw AlsoReads(found.discovered, found.readers)
    }
    if (wrote) throw Unfollowable("it writes guest state, and is run several times to see how it moves", wider = false)
    return result.getOrElse { throw Unfollowable("it throws on the way (${it.message ?: it})") }
  }
}

/** What [WireDepth.parseCommands] counts in a host: arrays and objects, and how many are inside each other. */
private class ValueCount {
  var values = 0
    private set
  var deepest = 0
    private set

  /** Adds [json], which stands inside [depth] others. */
  fun add(json: JsonElement, depth: Int) {
    if (json is JsonPrimitive) return
    values++
    if (depth + 1 > deepest) deepest = depth + 1
    if (json is JsonArray) {
      for (e in json) add(e, depth + 1)
    } else if (json is JsonObject) {
      for (e in json.values) add(e, depth + 1)
    }
  }
}

/** A part stands in the form's command, its arguments, the form and the list of parts; a host does not count the block's own array. */
private const val FORM_DEPTH = 4

/** The most arrays and objects of a form beside its parts: its command and its inputs, each with an animation's spec. */
private const val FORM_VALUES = 1000

/** Where [axes] stand now. */
internal fun restOf(axes: List<Axis>, stands: List<Stand>) = DoubleArray(axes.size) { stands[axes[it].input].numbers[max(axes[it].channel, 0)] }

/** Puts what each value reads as in a trial run at [point] into [values]. */
private fun valuesAt(axes: List<Axis>, stands: List<Stand>, point: DoubleArray, values: MutableMap<Any, Any?>) {
  for (n in stands.indices) {
    val s = stands[n]
    val at = if (s.isColor) s.numbers.copyOf() else s.numbers
    var x = at[0]
    for (d in axes.indices) {
      if (axes[d].input != n) continue
      if (s.isColor) at[axes[d].channel] = point[d] else x = point[d]
    }
    values[s.read] = if (s.isColor) s.colorAt(at) else s.numberAt(x)
  }
}
