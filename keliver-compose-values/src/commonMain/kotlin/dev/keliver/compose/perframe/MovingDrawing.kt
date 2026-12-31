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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.COLOR_READ
import dev.keliver.compose.animation.core.DP_READ
import dev.keliver.compose.animation.core.DecodedSpec
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.remote.PerFrameField
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameRemoteInput
import dev.keliver.compose.wire.RecordedDrawForm
import dev.keliver.compose.wire.RecordedDrawInput
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** One drawing's block at one size, for [MovingDrawing.record] to run. */
@KeliverGeneratedApi
public interface DrawingRun {
  /** The drawing as it is sent. */
  public fun still(): JsonArray

  /** A trial run, whose failures are not the app's to see. */
  public fun trial(): JsonArray

  /** A trial run that writes the numbers of [trial]'s JSON, in its order, without making the JSON where it can. */
  public fun flat(into: FlatRecording) {
    into.json(trial())
  }

  /** False: a run read the size, which is not known yet. What it recorded is not going to be drawn. */
  public val ready: Boolean get() = true

  /** An earlier run of this very block read the size on the way, which is not known yet: as if this one had. */
  public fun needsSize() {}
}

/**
 * Runs the recordings of one drawing at [place] (`Canvas { … }`, as a message names it), and knows which moving values they read
 * (docs/MOVING_DRAWINGS.md). It lives as long as the drawing. How the drawing follows the values takes some twenty runs of its block:
 * they are spread over the guest's frames ([DrawingBudget], [frame]), and what was sent before stays on screen meanwhile.
 */
@KeliverGeneratedApi
public class MovingDrawing(private val place: String) {
  private val ranges = HashMap<Any, SeenRange>()

  /** Raised when a job has ended: the recording, which read it, is made again. */
  private var ended by mutableIntStateOf(0)

  /** How often [frame] has asked for a new recording, by changing a state the recording read. */
  internal val askedAgain: Int get() = ended
  private var job: DrawingJob? = null
  private var fit: Fit? = null
  private var failure: Failure? = null
  private var sent: JsonArray? = null

  /** Recordings in a row that found the job unfinished, and until when none is started after too many. */
  private var unfinished = 0
  private var pausedUntil: Long? = null

  /** How long the next pause is: twice as long as the last one, until a search is finished. */
  private var pause = PAUSE_MILLIS

  /** What was [sent] is of an earlier recording than the last one: for so many frames now, and so for [tooLate]. */
  private var old = false
  private var behind = 0
  private var tooLate = false

  /** The targets that the drawing jumped to, because how it gets there was not known in time. */
  private var jumpedTo: List<Double>? = null

  /** An animation that jumped does not go back on its way when it is known: that is for its next target. */
  private var staysThere = false

  private var refused = 0
  private var references: List<Pair<ReadHandle<*>, AnimatedRef>> = emptyList()
  private var generation = 0

  /** The drawing [key] does not follow its values where they [stood]; or it [waits] for its size to find out. */
  private class Failure(val key: Any?, val stamps: Stamps, val stood: List<Double>, val waits: Boolean)

  /**
   * A number that changes when an animation the last recording named has another spec, or an infinite one another end, which no state read
   * shows. Asked in composition, and captured by the recording's lambda, so that a changed one records again.
   */
  public fun references(): Int {
    if (references.any { (handle, ref) -> handle.ref != ref }) {
      references = emptyList()
      generation++
    }
    return generation
  }

  /**
   * Runs [record] at rest: an animated value gives its target, as ever, and a gesture's field stays an ordinary read. In a debug build
   * ([debug]) each animated value read is reported once: the drawing shows its target at once, where Compose moves.
   */
  public fun <R> still(debug: Boolean, record: () -> R): R {
    val run = ProbeRun().apply { remoteLive = true }
    val result = probing(run, record)
    if (debug) {
      for (read in run.discovered.keys) AnimationMismatches.report("`$place` reads ${named(read)}. $JUMPS $INSTEAD")
    }
    return result
  }

  /**
   * The commands of [run] at rest and, when they read values the host moves, the form that says how they follow them, as the last
   * command. [key]: an equal one means the same block with the same captures. While that form is looked for, the last recording again, for
   * [LATE] frames at most, and then the drawing at its target; [later] asks for [frame] to be called on the next frames.
   *
   * A drawing that cannot follow is recorded as on a host that moves nothing ([still]) and says so once, in every build.
   */
  public fun record(key: Any?, run: DrawingRun, later: () -> Unit): JsonArray {
    ended
    // It could not follow, several times over: not tried on every recording for ever. It has said so.
    if (refused >= GIVE_UP) return plain(run)
    val probe = ProbeRun()
    val still = probing(probe) { run.still() }
    if (!run.ready) return still
    if (probe.discovered.isEmpty()) {
      job = null
      return send(still)
    }
    var inputs: Map<Any, Any?> = probe.discovered
    try {
      if (inputs.size > RecordedDrawForm.MAX_INPUTS) throw Unfollowable("it reads ${inputs.size} moving values (at most ${RecordedDrawForm.MAX_INPUTS})")
      // One turn for a job that has just ended, one for a job of this recording, and the answer.
      repeat(4) {
        job?.takeIf { it.result != null }?.let(::finish)
        inputs = inputs(key, probe)
        val stands = stands(inputs, ::rangeOf)
        references = inputs.keys.filterIsInstance<ReadHandle<*>>().map { it to it.ref }
        // Nothing can move before the next target, which records again.
        if (stands.all { it.settled } || stands.all { it.axes(0, inside = true).isEmpty() }) {
          job = null
          unfinished = 0
          jumpedTo = null
          tooLate = false
          return send(atRest(still, stands))
        }
        val here = numbersOf(stands)
        if (tooLate) jumpedTo = here
        tooLate = false
        if (jumpedTo != here) jumpedTo = null
        // A gesture has no target, and an infinite animation no other: those set off when it is known how.
        staysThere = jumpedTo != null && stands.all { it.arrives }
        if (staysThere) {
          if (job != null) later()
          return send(atRest(still, stands))
        }
        answer(key, still, stands, run)?.let { return it }
        pausedUntil?.let { if (PerFrameBudget.clock() < it) return plain(run) }
        pausedUntil = null

        later()
        val now = job?.takeIf { it.key == key && it.stamps.fresh() } ?: job(key, still, stands, inputs, run).also { job = it }
        // A page's first frame does not wait: the drawing is right at rest, and nothing has moved yet.
        if (sent == null || (jumpedTo != null && ++unfinished <= PATIENCE)) return send(atRest(still, stands))
        DrawingBudget.recorded(still.size)
        if (DrawingBudget.left > 0) now.go()
        if (now.result == null || !DrawingBudget.takes(now.sending)) {
          if (++unfinished <= PATIENCE) return sent!!.also { old = true }
          unfinished = 0
          pausedUntil = PerFrameBudget.clock() + pause
          pause = min(2 * pause, LONGEST_PAUSE_MILLIS)
          throw Unfollowable("it is recorded again before it is known how it follows them, $PATIENCE times in a row (does state it reads change on every frame?)", passing = true)
        }
      }
      throw Unfollowable("state it reads has another value each time it is read")
    } catch (e: Unfollowable) {
      job = null
      return refuse(e, inputs.keys, run)
    }
  }

  /**
   * One guest frame ([nanos], the same for all drawings): goes on with the job as far as the frame's budget allows. Returns whether to call
   * it for the next frame too.
   */
  public fun frame(nanos: Long): Boolean {
    DrawingBudget.begin(nanos)
    val now = job ?: return false
    if (old) behind++
    if (now.result == null) {
      if (!now.stamps.fresh()) {
        job = null
        tooLate = behind >= LATE
        ended++
        return false
      }
      if (DrawingBudget.left > 0) now.go()
    }
    val result = now.result
    if (result != null && staysThere && result.isSuccess) {
      finish(now)
      return false
    }
    if (result != null && DrawingBudget.takes(now.sending)) {
      ended++
      return false
    }
    if (behind >= LATE) {
      tooLate = true
      ended++
    }
    return true
  }

  /** Whether [frame] has nothing to do. */
  public val idle: Boolean get() = job == null

  private fun rangeOf(read: Any) = ranges.getOrPut(read) { SeenRange() }

  /** The drawing with the values it reads, so that the host starts its animations, and nothing that moves. */
  private fun atRest(still: JsonArray, stands: List<Stand>) = JsonArray(still + RecordedDrawForm.command(RecordedDrawForm.json(stands.map { it.input() }, null)))

  private fun job(key: Any?, still: JsonArray, stands: List<Stand>, inputs: Map<Any, Any?>, run: DrawingRun): DrawingJob {
    val prior = fit?.takeIf { f -> f.reads == stands.map { it.read } && covers(f, stands) }
    return DrawingJob(key, LinkedHashMap(inputs), still, run, prior, numbersOf(stands), ::rangeOf)
  }

  private fun numbersOf(stands: List<Stand>) = stands.flatMap { it.numbers.toList() }

  /** The values read: those the last fit knows first and in its order, with those that only its trial runs read. */
  private fun inputs(key: Any?, probe: ProbeRun): Map<Any, Any?> {
    val known = fit ?: return probe.discovered
    val inputs = LinkedHashMap<Any, Any?>()
    for (read in known.reads) {
      if (read in probe.discovered) {
        inputs[read] = probe.discovered[read]
      } else if (known.key == key) {
        known.more[read]?.let { inputs[read] = it() }
      }
    }
    for ((read, value) in probe.discovered) inputs[read] = value
    return inputs
  }

  private fun covers(fit: Fit, stands: List<Stand>) = stands.withIndex().all { (n, s) ->
    s.axes(n, fit.model.inside, sampled = false).all { a -> fit.model.axes.any { it.slot == a.slot && it.low <= a.low && it.high >= a.high } }
  }

  /** What is known about this very drawing at these values, or null. */
  private fun answer(key: Any?, still: JsonArray, stands: List<Stand>, run: DrawingRun): JsonArray? {
    failure?.takeIf { it.key == key && it.stamps.fresh() && it.stood == numbersOf(stands) }?.let {
      if (!it.waits) return plain(run)
      run.needsSize()
      return still
    }
    val f = fit?.takeIf { it.key == key && it.stamps.fresh() && it.reads == stands.map { s -> s.read } && covers(it, stands) } ?: return null
    val rest = restOf(f.model.axes, stands)
    if (!rest.contentEquals(f.rest)) return null
    unfinished = 0
    refused = 0
    pause = PAUSE_MILLIS
    jumpedTo = null
    val form = RecordedDrawForm.json(stands.map { it.input() }, f.model.json(f.drawn))
    return send(JsonArray(still + RecordedDrawForm.command(form)))
  }

  /** Takes a job's result over. Throws what it found against following. */
  private fun finish(done: DrawingJob) {
    job = null
    done.result!!.fold({ fit = it }) { e ->
      fit = null
      if (e !is Unfollowable && e !is NeedsSize) throw e
      failure = Failure(done.key, done.stamps, done.stood, waits = e is NeedsSize)
      if (e is Unfollowable) throw e
    }
  }

  private fun refuse(e: Unfollowable, inputs: Set<Any>, run: DrawingRun): JsonArray {
    if (!e.passing) refused++
    val reads = inputs.joinToString(" and ") { named(it) }
    AnimationMismatches.report("`$place` reads $reads, but cannot follow it: ${e.message}. It jumps to the target, where Compose moves. $INSTEAD")
    return plain(run)
  }

  private fun plain(run: DrawingRun): JsonArray = send(still(debug = false) { run.still() })

  private fun send(recording: JsonArray): JsonArray = recording.also {
    sent = it
    old = false
    behind = 0
  }
}

/** Recordings in a row that could not follow, after which it is not tried again. A cause that passes does not count. */
private const val GIVE_UP = 3

/** Recordings in a row that may show the drawing as it was. */
private const val PATIENCE = 8
private const val PAUSE_MILLIS = 1000L
private const val LONGEST_PAUSE_MILLIS = 64_000L

/** Frames for which the drawing may stay as it was. A chart of 30 bars, alone on its page, is found in as many. */
private const val LATE = 10

/** The values read, each where it stands. Throws [Unfollowable]. */
internal fun stands(inputs: Map<Any, Any?>, range: (Any) -> SeenRange): List<Stand> = inputs.map { (read, value) -> Stand(read, value, range(read)) }

/** The targets one value has had: it moves between them. A number is the first; a colour has four, each 0 to 1. */
internal class SeenRange {
  val low = DoubleArray(RecordedDrawForm.SLOTS) { Double.POSITIVE_INFINITY }
  val high = DoubleArray(RecordedDrawForm.SLOTS) { Double.NEGATIVE_INFINITY }
  var ref: AnimatedRef? = null

  /** What a number is sampled over: its targets, and room for the next ones. */
  private var from = Double.NaN
  private var to = Double.NaN

  fun add(numbers: DoubleArray) {
    for (i in numbers.indices) {
      low[i] = min(low[i], numbers[i])
      high[i] = max(high[i], numbers[i])
    }
  }

  /**
   * The range to sample. Most values go from 0 to 1, by a third at a time or all at once; one that leaves its range gets as much again, so
   * that a value that grows step by step is not fitted again at every step.
   */
  fun roomy(): Pair<Double, Double> {
    if (from.isNaN()) {
      from = low[0]
      to = high[0]
      if (from >= 0 && to <= 1) {
        from = 0.0
        to = 1.0
      }
    }
    val span = to - from
    if (low[0] < from) from = min(low[0], from - span)
    if (high[0] > to) to = max(high[0], to + span)
    return from to to
  }
}

/** One moving value the drawing reads, and where it stands ([value], its target): what is sent for it and where it can go. */
internal class Stand(val read: Any, private val value: Any?, private val range: SeenRange) {
  val isColor: Boolean = read is ReadHandle<*> && read.type == COLOR_READ

  /** [value] as numbers: a colour's channels, or one. */
  val numbers: DoubleArray = if (isColor) channels(argbOf(value as Color)) else doubleArrayOf(finite(if (read is RemoteRead) value as Float else targetOf(value)))

  init {
    range.add(numbers)
    if (read is ReadHandle<*> && read.ref != range.ref) {
      range.ref = read.ref
      read.ref.infiniteTo?.let(::passes)
      read.ref.decoded()?.let(::passThrough)
    }
  }

  /** Whether the host's animation has arrived by now, on a phone that is told to animate ten times slower too. */
  val settled: Boolean
    get() {
      if (read !is ReadHandle<*> || read.ref.infiniteTo != null) return false
      val since = read.movedAt ?: return true
      return PerFrameBudget.clock() - since > 10 * millis(read.ref) + 1000
    }

  /** Whether it comes to a stop at [value]. */
  val arrives: Boolean get() = read is ReadHandle<*> && read.ref.infiniteTo == null

  private fun finite(x: Float): Double = if (x.isFinite()) fr(x).toDouble() else throw Unfollowable("${named(read)} is $x", passing = true)

  private fun argbOf(c: Color): Int {
    if (c == Color.Unspecified) throw Unfollowable("${named(read)} is Color.Unspecified", passing = true)
    if (!c.isReference) return c.argb
    val theme = c.themeArgbOrNull()
      ?: throw Unfollowable("${named(read)} is `${c.referenceName}`, whose value only the host knows; animate a literal or a colorScheme colour", passing = true)
    return if (c.alpha == 1f) theme else (theme and 0xFFFFFF) or ((c.alpha * 255).roundToInt() shl 24)
  }

  private fun channels(argb: Int) = DoubleArray(RecordedDrawForm.SLOTS) { ((argb ushr (24 - 8 * it)) and 0xFF) / 255.0 }

  /** An end or a keyframe on the wire: a number, or a colour's bits as text. */
  private fun passes(json: JsonElement) {
    val p = json as? JsonPrimitive ?: return
    if (isColor) p.content.toULongOrNull()?.let { range.add(channels(argbOf(Color(it)))) } else p.doubleOrNull?.let { range.add(doubleArrayOf(finite(it.toFloat()))) }
  }

  private fun passThrough(spec: DecodedSpec) {
    when (spec) {
      is DecodedSpec.Keyframes -> spec.entries.forEach { passes(it.value) }
      is DecodedSpec.Repeatable -> passThrough(spec.animation)
      is DecodedSpec.Infinite -> passThrough(spec.animation)
      else -> Unit
    }
  }

  fun input(): RecordedDrawInput = when {
    read is RemoteRead -> RecordedDrawInput(null, PerFrameForm.INPUT_FLOAT, 0f, 0, PerFrameRemoteInput(read.obj.id, read.obj.type, read.member))
    isColor -> RecordedDrawInput((read as ReadHandle<*>).ref, RecordedDrawForm.INPUT_COLOR, 0f, argbOf(value as Color), null)
    else -> RecordedDrawInput((read as ReadHandle<*>).ref, if (read.type == DP_READ) PerFrameForm.INPUT_DP else PerFrameForm.INPUT_FLOAT, numbers[0].toFloat(), 0, null)
  }

  /**
   * What it moves over, as input [n]: none when it has stood still. [inside]: over the targets alone, without what a spring or an easing adds
   * outside them. [sampled]: with room for the next targets, which is what a new fit is made for.
   */
  fun axes(n: Int, inside: Boolean, sampled: Boolean = !inside): List<Axis> {
    if (read is RemoteRead) return listOf(gesture(n, read.field))
    if (isColor) {
      // The host mixes colours in another colour space, so on the way a channel may leave the span of its two ends.
      val mixes = (1..3).any { range.low[it] < range.high[it] }
      return (0..3).mapNotNull { c -> if ((c > 0 && mixes) || range.low[c] < range.high[c]) Axis(n, c, 0.0, 1.0) else null }
    }
    var low = range.low[0]
    var high = range.high[0]
    if (low == high) return emptyList()
    if (sampled) {
      val (from, to) = range.roomy()
      low = min(low, from)
      high = max(high, to)
    }
    // Of the room too: a value that grows inside it overshoots further each time.
    val more = if (inside) 0.0 else (high - low) * overshoot((read as ReadHandle<*>).ref)
    low -= more
    high += more
    return listOf(Axis(n, -1, fr(low).toDouble(), fr(high).toDouble()))
  }

  /** A distance in pixels is looked at closely where a finger mostly is, and further out than any screen is long. */
  private fun gesture(n: Int, field: PerFrameField): Axis {
    val pixels = field.usualEnd - field.usualStart > 10
    val low = fr(max(field.domainStart.toDouble(), min(if (pixels) -PIXELS.last() else field.usualStart.toDouble(), range.low[0]))).toDouble()
    val high = fr(min(field.domainEnd.toDouble(), max(if (pixels) PIXELS.last() else field.usualEnd.toDouble(), range.high[0]))).toDouble()
    if (!pixels) return Axis(n, -1, low, high)
    val half = PIXELS.size
    val grid = DoubleArray(POINTS) {
      if (it == half) {
        0.0
      } else if (it < half) {
        -PIXELS[half - 1 - it]
      } else {
        PIXELS[it - half - 1]
      }
    }
    grid[0] = low
    grid[POINTS - 1] = high
    return Axis(n, -1, low, high, grid)
  }

  /** The value the drawing reads in a trial run. At rest it is the very one it reads outside one. */
  fun numberAt(x: Double): Any? = when {
    x == numbers[0] -> value
    read is RemoteRead -> x.toFloat()
    else -> (read as ReadHandle<*>).probeValue(x.toFloat())
  }

  /** [numberAt] for a colour, by its channels. */
  fun colorAt(at: DoubleArray): Any? =
    if (at.contentEquals(numbers)) value else Color(at.fold(0) { argb, c -> (argb shl 8) or (c * 255).roundToInt() })
}

/** Where a gesture's offset is looked at, on either side of 0: a condition is surely seen if it holds from one to the next. */
private val PIXELS = doubleArrayOf(40.0, 100.0, 200.0, 360.0, 640.0, 1200.0, 2200.0, 4096.0)

private fun AnimatedRef.decoded(): DecodedSpec? = spec?.takeUnless { it.isExplicitNull() }?.let {
  try {
    it.decode()
  } catch (e: IllegalArgumentException) {
    null
  }
}

/** How long the host's animation runs, in milliseconds. */
private fun millis(ref: AnimatedRef): Double {
  val own = ref.decoded()?.let(::millis) ?: DEFAULT_SPRING_MILLIS
  return if (ref.transition != 0) max(own, DEFAULT_SPRING_MILLIS) else own
}

private fun millis(spec: DecodedSpec): Double = when (spec) {
  is DecodedSpec.Tween -> spec.durationMillis.toDouble() + spec.delay
  is DecodedSpec.Snap -> spec.delay.toDouble()
  is DecodedSpec.Keyframes -> spec.durationMillis.toDouble() + spec.delay
  is DecodedSpec.Repeatable -> millis(spec.animation) * spec.iterations + spec.offsetMillis
  is DecodedSpec.Infinite -> Double.POSITIVE_INFINITY
  is DecodedSpec.Spring -> {
    // The slower of its two decays, down to a millionth of the way.
    val damping = spec.dampingRatio.toDouble()
    val decay = sqrt(spec.stiffness.toDouble()) * if (damping > 1) damping - sqrt(damping * damping - 1) else damping
    14_000 / decay
  }
}

private const val DEFAULT_SPRING_MILLIS = 400.0

/** How far past its targets an animation goes, as a share of the way. */
private fun overshoot(ref: AnimatedRef): Double {
  // A value of a transition that is interrupted goes on as a spring.
  val interrupted = if (ref.transition != 0) CARRIED else 0.0
  return max(interrupted, ref.decoded()?.let(::overshoot) ?: CARRIED)
}

private fun overshoot(spec: DecodedSpec): Double = when (spec) {
  is DecodedSpec.Spring -> spec.dampingRatio.toDouble().let { if (it >= 1) CARRIED else CARRIED + exp(-PI * it / sqrt(1 - it * it)) }
  is DecodedSpec.Tween -> overshoot(spec.easing)
  is DecodedSpec.Keyframes -> spec.entries.maxOfOrNull { overshoot(it.easing) } ?: 0.0
  is DecodedSpec.Repeatable -> overshoot(spec.animation)
  is DecodedSpec.Infinite -> overshoot(spec.animation)
  is DecodedSpec.Snap -> 0.0
}

/** A cubic easing whose handles leave 0..1 may too. */
private fun overshoot(easing: List<Float>?): Double =
  if (easing != null && easing.size == 4 && (easing[1] !in 0f..1f || easing[3] !in 0f..1f)) 0.5 else 0.0

/** What a spring adds that starts with the speed of the animation it replaces. */
private const val CARRIED = 0.05

private const val JUMPS =
  "On this host a drawing does not follow an animation: it jumps to the target, where Compose moves."

private const val INSTEAD =
  "Move or fade the whole drawing with `Modifier.graphicsLayer { … }`, which does follow it, or draw from an `Animatable` run in a " +
    "LaunchedEffect (one new recording crosses for each frame)."

/** Runs [block] with [run] answering the reads of values the host moves. */
internal inline fun <R> probing(run: ProbeRun, block: () -> R): R {
  val previous = PerFrameProbes.current
  PerFrameProbes.current = run
  try {
    return block()
  } finally {
    PerFrameProbes.current = previous
  }
}

/** A value the host moves, as a message names it: by the call that made it and its label. */
internal fun named(read: Any): String {
  if (read !is ReadHandle<*>) return "the host's per-frame field `${(read as RemoteRead).field.name}`"
  val type = read.kind.removePrefix("animate").removeSuffix("AsState")
  val call = when {
    read.ref.infiniteTo != null -> "rememberInfiniteTransition().animate$type"
    read.ref.transition != 0 -> "updateTransition().animate$type"
    else -> read.kind
  }
  return read.ref.label?.let { "the animated value '$it' ($call)" } ?: "an animated value ($call; give it a `label` to tell it apart)"
}
