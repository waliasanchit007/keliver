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
import androidx.compose.runtime.snapshots.SnapshotStateSet
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RecordedDrawForm
import dev.keliver.compose.wire.WireDepth
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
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
internal const val MAX_RUNS = 112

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

  /** A moving value is an input, and not one of these; what derives from other states changes with them, and they are named too. */
  fun read(state: Any) {
    if (state !in seen && state !in new && !isDerived(state) && movingRead(state) == null) new += state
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
    is SnapshotStateSet<*> -> s.toSet()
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
  /** The one of [reads] that moves, and where the [others] stand. */
  val moving: Any,
  val others: List<Double>,
  val rest: DoubleArray,
  val model: DrawingModel,
  /** The part of [model] that the drawing at [rest] is of, or null ([DrawingModel.drawn]). */
  val drawn: ModelPart?,
  val flat: Boolean,
  /** Where [model] was seen to hold: further than it was fitted, if that was [DrawingModel.inside]. */
  val seen: List<Axis>,
  /** The ways, each from one colour to another, on which a colour's channels were seen together. */
  val ways: List<List<List<Double>>>,
) {
  /** For another target, which is [drawn]. */
  fun at(rest: DoubleArray, drawn: ModelPart) = Fit(key, stamps, reads, more, moving, others, rest, model, drawn, flat, seen, ways)
}

/** Where the values stand that do not move. */
internal fun othersOf(stands: List<Stand>, moving: Any): List<Double> = stands.filter { it.read != moving }.flatMap { it.numbers.toList() }

/**
 * The search for a [Fit], which stops when the frame's budget is spent and goes on at the next frame ([go]). [prior] is an earlier fit
 * that may still hold. [inputs] are the values read at rest, and where each stands ([stood], as numbers); only [moving] is on its way.
 *
 * Each trial run has a snapshot of its own, in which the moving values have the run's values, and which is then thrown away: a
 * `derivedStateOf` that reads them is computed again in each run, and no one else ever sees what it was there. So [go] is for a frame and
 * not for a composition, whose own snapshot and observers such a snapshot would be part of.
 */
internal class DrawingJob(
  val key: Any?,
  private val inputs: LinkedHashMap<Any, Any?>,
  val moving: Any,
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
    get() = sending(still, result?.getOrNull()?.model)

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

  private val reads: (Any) -> Unit = {
    stamps.read(it)
    probe.observed(it)
  }
  private val writes: (Any) -> Unit = { wrote = true }

  /** Works until it is done or the budget is spent. */
  fun go() {
    if (!started) {
      started = true
      suspend { solve() }.startCoroutine(this)
    } else {
      waiting?.also { waiting = null }?.resume(Unit)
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
      // One more, which a trial run has read first.
      stands.count { it.read != moving && it.moves }.let { if (it > 0) throw Unfollowable(several(it + 1), passing = true) }
      val n = stands.indexOfFirst { it.read == moving }
      val mover = stands[n]
      try {
        val axes = known?.model?.axes ?: mover.axes(n, inside, sampled = room && !inside)
        val near = mover.axes(n, inside, sampled = false)
        room = room && axes.any { a -> near.none { it.slot == a.slot && it.low == a.low && it.high == a.high } }
        val rest = restOf(axes, stands)
        val sampler = DrawingSampler(
          axes,
          rest,
          startOf(axes, stands, rest),
          mover.arrives,
          mover.way().map { p -> DoubleArray(axes.size) { axes[it].near(p[axes[it].channel]) } },
          still,
          { flat(axes, stands, it, flat) },
          { p -> trial(axes, stands, p) { run.trial() } },
          ::spent,
          ::pause,
        )
        if (known != null) {
          val sure = known.key == key && known.stamps.fresh() && known.others == othersOf(stands, moving)
          val holds = try {
            sampler.holds(known.model, sure) && (sure || goesOnRight(sampler, known.model, known.seen.singleOrNull()))
          } catch (e: Unfollowable) {
            false
          }
          if (holds) return fit(if (sure) known.stamps else stamps, known.reads, stands, rest, known.model, sampler, flat, known.seen, if (sure) known.ways else emptyList())
          prior = null
          inside = known.model.inside
        }
        val model = sampler.fit(inside)
        val seen = if (inside) mover.axes(n, inside = false, sampled = false) else axes
        if (!goesOnRight(sampler, model, seen.singleOrNull())) throw Unfollowable("it draws something else where the animation swings past its target")
        return fit(stamps, inputs.keys.toList(), stands, rest, model, sampler, flat, seen, emptyList())
      } catch (e: AlsoReads) {
        inputs += e.reads
        more += e.readers
        prior = null
      } catch (e: NotFlat) {
        if (!flat) throw Unfollowable("it draws something else each time it runs")
        flat = false
      } catch (e: Unfollowable) {
        // It may fail only between targets it has not had, or where a spring overshoots: the host then draws a straight continuation there.
        if (inside || !e.wider || mover.isColor) throw e
        if (room && runs > ROOM_RUNS) room = false else inside = true
      }
    }
  }

  /**
   * Whether [model] is right where the value is [seen] and it was not fitted: where a spring swings past its targets. Where the drawing
   * throws there, Compose would too.
   */
  private suspend fun goesOnRight(sampler: DrawingSampler, model: DrawingModel, seen: Axis?): Boolean {
    val own = model.axes.singleOrNull()
    if (seen == null || own == null) return true
    val step = (seen.high - seen.low) / (POINTS - 1)
    for ((from, to) in listOf(own.low to min(own.low, seen.low), own.high to max(own.high, seen.high))) {
      val steps = ceil(abs(to - from) / step).toInt()
      for (k in 1..steps) {
        val p = doubleArrayOf(own.between(from, to, k / steps.toDouble()))
        try {
          if (!sampler.right(model, p)) return false
        } catch (e: Unfollowable) {
          if (!e.thrown) throw e
        }
      }
    }
    return true
  }

  private suspend fun fit(
    stamps: Stamps,
    reads: List<Any>,
    stands: List<Stand>,
    rest: DoubleArray,
    model: DrawingModel,
    sampler: DrawingSampler,
    flat: Boolean,
    seen: List<Axis>,
    ways: List<List<List<Double>>>,
  ): Fit {
    val drawn = model.drawn(rest, sampler.at(rest))
    checkHostReads(still, model, drawn)
    val way = stands.first { it.read == moving }.ends
    // Back again only if it is right at this end too, where the host draws the still drawing now.
    val seenWays = if (way == null) ways else if (sampler.right(model, rest)) ways + listOf(way, way.reversed()) else ways + listOf(way)
    return Fit(key, stamps, reads, more, moving, othersOf(stands, moving), rest, model, drawn, flat, seen, seenWays.distinct())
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
    probe.begin()
    val own = Snapshot.takeMutableSnapshot(reads, writes)
    val result = try {
      own.enter {
        for ((read, value) in values) if (read is ReadHandle<*>) put(read, value)
        wrote = false
        Result.success(probing(probe, record))
      }
    } catch (e: Throwable) { // On Kotlin/JS the engine's own errors (a RangeError) are no `Exception`.
      Result.failure(e)
    } finally {
      own.dispose()
    }
    probe.end()
    stamps.keep()
    if (!run.ready) throw NeedsSize()
    probe.behind?.let { throw behindDerived(it) }
    if (probe.discovered.isNotEmpty()) {
      val found = probe
      probe = ProbeRun()
      throw AlsoReads(found.discovered, found.readers)
    }
    if (wrote) throw Unfollowable("it writes guest state, and is run several times to see how it moves", wider = false)
    return result.getOrElse { throw Unfollowable("it throws on the way (${it.message ?: it})", thrown = true) }
  }
}

internal fun sending(still: JsonArray, model: DrawingModel?): Int = SEND * still.size + SEND_MOVE * (model?.parts?.sumOf { it.moves.size } ?: 0)

@Suppress("UNCHECKED_CAST")
private fun put(read: ReadHandle<*>, value: Any?) {
  (read.state as LoggedState<Any?>?)?.putForTrial(value)
}

/** A `derivedStateOf` in the drawing reads a gesture's field ([ProbeRun.behind]). */
internal fun behindDerived(read: RemoteRead) =
  Unfollowable("it is read in, or after, a `derivedStateOf`; compute what it draws from `${read.field.name}` in the drawing itself", wider = false)

/** Throws unless a host reads what is sent for [model]: it would leave the form out, and the drawing would jump without a word. */
internal fun checkHostReads(still: JsonArray, model: DrawingModel, drawn: ModelPart?) {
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

/** Where [axes] set off from: [rest] for a value that has arrived, or whose range does not reach there. */
private fun startOf(axes: List<Axis>, stands: List<Stand>, rest: DoubleArray): DoubleArray {
  val start = rest.copyOf()
  for (n in stands.indices) {
    val from = stands[n].start ?: continue
    val own = axes.indices.filter { axes[it].input == n }
    if (own.all { from[max(axes[it].channel, 0)] in axes[it].low..axes[it].high }) for (d in own) start[d] = from[max(axes[d].channel, 0)]
  }
  return start
}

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
