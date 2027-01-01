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
import androidx.compose.runtime.snapshots.Snapshot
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
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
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

  /** Whether the app is a debug build, which is told when a drawing jumps because it was not known in time how it follows. */
  public val debug: Boolean get() = false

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
  internal var fit: Fit? = null
    private set
  private var failure: Failure? = null
  private var sent: JsonArray? = null

  /** The values the host was told of with the last recording: it runs their animations. None after one that could not follow ([plainBefore]). */
  private var told: Set<Any> = emptySet()
  private var plainBefore = false

  /** Recordings in a row that found the job unfinished, and until when none is started after too many. */
  private var unfinished = 0
  private var pausedUntil: Long? = null

  /** How long the next pause is: twice as long as the last one, until a search is finished. */
  private var pause = PAUSE_MILLIS

  /** What was [sent] is of an earlier recording than the last one: for so many frames now, and so for [tooLate]. */
  private var old = false
  private var behind = 0
  private var tooLate = false

  /**
   * The targets the drawing jumped to, because how it gets there was not known in time, and when the host's animations are there too.
   * Until then it goes back on its way for nothing, not for what is found nor for another target: the host would draw that from where its
   * animation is.
   */
  private var jumpedTo: List<Double>? = null
  private var jumpedUntil: Long? = null

  /** It stays there, and reads a value that never comes to rest: recorded again afterwards, to follow that one. */
  private var goesOn = false

  /** The job that asks whether the fit that was sent at once for another target is right on the way there too. */
  private var checks: DrawingJob? = null

  private var refused = 0
  private var references: List<Pair<ReadHandle<*>, AnimatedRef>> = emptyList()
  private var generation = 0

  /** The drawing [key] does not follow its values where they [stood]; or it [waits] for its size to find out. */
  /** [cause]: null, it waits for a size. */
  private class Failure(val key: Any?, val stamps: Stamps, val stood: List<Double>, val cause: String?)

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
    val still = Snapshot.observe(readObserver = probe::observed) { probing(probe) { run.still() } }
    probe.end()
    if (!run.ready) return still
    goesOn = false
    if (probe.behind == null && probe.discovered.isEmpty()) {
      job = null
      told = emptySet()
      return send(still)
    }
    var inputs: Map<Any, Any?> = probe.discovered
    try {
      if (inputs.size > RecordedDrawForm.MAX_INPUTS) throw Unfollowable("it reads ${inputs.size} moving values (at most ${RecordedDrawForm.MAX_INPUTS})")
      probe.behind?.let { throw behindDerived(it) }
      job?.takeIf { it.result != null }?.let(::finish)
      inputs = inputs(key, probe)
      val stands = stands(inputs, ::rangeOf)
      references = inputs.keys.filterIsInstance<ReadHandle<*>>().map { it to it.ref }
      val moving = stands.filter { it.moves }
      // One that has arrived on most phones is still on its way on one that is told to animate slowly.
      val mover = if (moving.isEmpty()) stands.singleOrNull { !it.settled && it.axes(0, inside = true).isNotEmpty() } else moving.singleOrNull()
      // Nothing can move before the next target, which records again.
      if (mover == null && moving.isEmpty()) {
        job = null
        unfinished = 0
        tooLate = false
        jumpedUntil = null
        return send(still, stands, null)
      }
      val cause = if (mover == null) several(moving.size) else if (moving.isEmpty()) null else mover.strays
      if (cause != null) {
        if (moving.none { it.arrives }) throw Unfollowable(cause)
        job = null
        say(cause, inputs.keys)
      }
      if (staysAtTarget(stands, inputs.keys, run, cause != null)) {
        // Looked for all the same: the next target is followed.
        if (cause == null && job?.let { it.key == key && it.stamps.fresh() } != true) {
          job = if (known(key, stands, mover!!)) null else job(key, still, stands, mover, inputs, run)
        }
        goesOn = stands.any { !it.arrives }
        if (!idle) later()
        return send(still, stands, null)
      }
      answer(key, still, stands, mover!!, inputs, run)?.let { all ->
        if (job != null) later()
        return all
      }
      pausedUntil?.let { if (PerFrameBudget.clock() < it) return plain(run) }
      pausedUntil = null

      later()
      if (job?.let { it.key == key && it.moving == mover.read && it.stamps.fresh() } != true) job = job(key, still, stands, mover, inputs, run)
      // A page's first frame does not wait: the drawing is right at rest, and nothing has moved yet.
      if (sent == null) return send(still, stands, null)
      DrawingBudget.recorded(still.size)
      if (++unfinished <= PATIENCE) return sent!!.also { old = true }
      unfinished = 0
      pausedUntil = PerFrameBudget.clock() + pause
      pause = min(2 * pause, LONGEST_PAUSE_MILLIS)
      throw Unfollowable("it is recorded again before it is known how it follows them, $PATIENCE times in a row (does state it reads change on every frame?)", passing = true)
    } catch (e: Unfollowable) {
      job = null
      return refuse(e, inputs.keys, run)
    }
  }

  /** Whether the drawing shows its targets while the host's animations are still on their way ([jumpedUntil]). [jumps]: it has to. */
  private fun staysAtTarget(stands: List<Stand>, inputs: Set<Any>, run: DrawingRun, jumps: Boolean): Boolean {
    val now = PerFrameBudget.clock()
    val here = numbersOf(stands)
    val late = tooLate && !jumps
    tooLate = false
    if (jumpedUntil?.let { now >= it } == true) jumpedUntil = null
    // What gets another target meanwhile jumps to it too.
    if (late || (if (jumpedUntil == null) jumps else jumpedTo != here)) {
      jumpedTo = here
      jumpedUntil = stands.maxOf { it.until(now) }.takeIf { it > now }
    }
    if (jumps) {
      unfinished = 0
      return true
    }
    if (!late) return jumpedUntil != null
    unfinished = 0
    if (run.debug) {
      AnimationMismatches.report(
        "`$place` reads ${inputs.joinToString(" and ") { named(it) }}. How it follows that was not known within $LATE guest frames, so it jumped to " +
          "the target; the next one may move. Fewer commands, or fewer drawings that get a new target at once, are found sooner. (Debug builds only.)",
      )
    }
    return true
  }

  /**
   * One guest frame ([nanos], the same for all drawings): goes on with the job as far as the frame's budget allows. Returns whether to call
   * it for the next frame too.
   */
  public fun frame(nanos: Long): Boolean {
    DrawingBudget.begin(nanos)
    if (goesOn && jumpedUntil?.let { PerFrameBudget.clock() < it } != true) {
      goesOn = false
      jumpedUntil = null
      if (job == null) {
        ended++
        return false
      }
    }
    val now = job ?: return goesOn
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
    // Nothing else is drawn for it: the drawing stays at its target, or moves already as was found again.
    if (result != null && result.isSuccess && (jumpedUntil != null || (checks === now && result.getOrNull()?.model === fit?.model))) {
      finish(now)
      return goesOn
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
  public val idle: Boolean get() = job == null && !goesOn

  private fun rangeOf(read: Any) = ranges.getOrPut(read) { SeenRange() }

  private fun job(key: Any?, still: JsonArray, stands: List<Stand>, mover: Stand, inputs: Map<Any, Any?>, run: DrawingRun): DrawingJob {
    val prior = fit?.takeIf { f -> f.moving == mover.read && f.reads == stands.map { it.read } && covers(f, stands, mover) }
    return DrawingJob(key, LinkedHashMap(inputs), mover.read, still, run, prior, numbersOf(stands), ::rangeOf)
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

  private fun covers(fit: Fit, stands: List<Stand>, mover: Stand) =
    mover.axes(stands.indexOf(mover), inside = false, sampled = false).all { a -> fit.seen.any { it.slot == a.slot && it.low <= a.low && it.high >= a.high } }

  /** Whether it is known how this very drawing follows [mover], wherever that goes now, while the others stand where they do. */
  private fun known(key: Any?, stands: List<Stand>, mover: Stand): Boolean = fit?.let { f ->
    f.key == key && f.moving == mover.read && f.stamps.fresh() && f.reads == stands.map { it.read } && f.others == othersOf(stands, mover.read) &&
      covers(f, stands, mover) && mover.ends.let { it == null || it[0] == it[1] || it in f.ways }
  } == true

  /** What is known about this very drawing at these values, or null. */
  private fun answer(key: Any?, still: JsonArray, stands: List<Stand>, mover: Stand, inputs: Map<Any, Any?>, run: DrawingRun): JsonArray? {
    failure?.takeIf { it.key == key && it.stamps.fresh() && it.stood == numbersOf(stands) }?.let {
      it.cause?.let { cause ->
        say(cause, inputs.keys)
        return plain(run)
      }
      run.needsSize()
      return still
    }
    if (!known(key, stands, mover)) return null
    var f = fit!!
    val rest = restOf(f.model.axes, stands)
    if (!rest.contentEquals(f.rest)) {
      // Another target: it follows as before, if that is what it draws there. A few trial runs then ask whether it does on the way too.
      val drawn = f.model.parts.firstOrNull { it.holds(rest) }?.takeIf { it.isStill(rest, still) } ?: return null
      checkHostReads(still, f.model, drawn)
      // Else in a later frame, as one that is looked for.
      if (!DrawingBudget.takes(sending(still, f.model))) return null
      f = f.at(rest, drawn)
      fit = f
      job = job(key, still, stands, mover, inputs, run).also { checks = it }
    }
    unfinished = 0
    refused = 0
    pause = PAUSE_MILLIS
    return send(still, stands, f.model.json(f.drawn))
  }

  /**
   * [still] with the values it reads, so that the host starts its animations, and how it follows them ([parts]; null: nothing moves). The
   * host animates a value from the first target it is told for this drawing: one on its way already is at its target there, which is said.
   */
  private fun send(still: JsonArray, stands: List<Stand>, parts: List<JsonElement>?): JsonArray {
    val all = JsonArray(still + RecordedDrawForm.command(RecordedDrawForm.json(stands.map { it.input() }, parts)))
    for (s in stands) {
      // One that could not follow has said that it jumps, and may be about to say so again.
      if (s.read !in told && s.arrives && !s.arrived && (parts != null || !plainBefore)) {
        AnimationMismatches.report(
          if (plainBefore) {
            "`$place` follows ${named(s.read)} again only from its next target on: here it is at its target at once, where Compose moves."
          } else {
            "`$place` begins to read ${named(s.read)} while it is on its way: here it is at its target at once, where Compose moves. Read it " +
              "every time the drawing is recorded, also where it is not drawn."
          },
        )
      }
    }
    told = stands.mapTo(HashSet()) { it.read }
    plainBefore = false
    return send(all)
  }

  /** Takes a job's result over. Throws what it found against following. */
  private fun finish(done: DrawingJob) {
    job = null
    checks = null
    done.result!!.fold({ fit = it }) { e ->
      fit = null
      if (e !is Unfollowable && e !is NeedsSize) throw e
      failure = Failure(done.key, done.stamps, done.stood, if (e is Unfollowable) e.message else null)
      if (e is Unfollowable) throw e
    }
  }

  private fun refuse(e: Unfollowable, inputs: Set<Any>, run: DrawingRun): JsonArray {
    if (!e.passing) refused++
    say(e.message!!, inputs)
    return plain(run)
  }

  private fun say(cause: String, inputs: Set<Any>) {
    val reads = inputs.joinToString(" and ") { named(it) }
    AnimationMismatches.report("`$place` reads $reads, but cannot follow it: $cause. It jumps to the target, where Compose moves. $INSTEAD")
  }

  private fun plain(run: DrawingRun): JsonArray {
    told = emptySet()
    plainBefore = true
    return send(still(debug = false) { run.still() })
  }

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

/**
 * With one value on its way, runs a sixteenth of its range apart see every condition that holds as long. What two that move at once decide
 * together (`if (p > 0.8f && q < 0.1f)`) may hold between any number of runs, and no run says that there is such a condition.
 */
internal fun several(moving: Int) =
  "$moving of its values are on their way at once (it follows one at a time); draw what each of them moves in a `Canvas` of its own, or compute all of it from one animated value"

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

  /** Where it stands until its animation sets off, or null: nowhere else, or nobody knows. */
  val start: DoubleArray?
    get() {
      val from = (read as? ReadHandle<*>)?.cameFrom
      if (from == null || !arrives || arrived) return null
      if (from !is Color) return doubleArrayOf(targetOf(from).toDouble()).takeIf { it[0].isFinite() }
      return try {
        channels(argbOf(from))
      } catch (e: Unfollowable) {
        null
      }
    }

  /** Whether it moves now, as far as the guest knows. */
  val moves: Boolean get() = !arrived && axes(0, inside = true).isNotEmpty()

  /** The ends of a colour's way, which is a straight line in the space it is mixed in. Null for a number, or if it is on no such line. */
  val ends: List<List<Double>>?
    get() {
      if (!isColor) return null
      val ref = (read as ReadHandle<*>).ref
      if (ref.decoded()?.let(::leavesTheLine) == true) return null
      val other = if (ref.infiniteTo != null) {
        (ref.infiniteTo as? JsonPrimitive)?.content?.toULongOrNull()?.let { channels(argbOf(Color(it))) }
      } else if (read.direct) {
        // Nobody asks where it came from once it has arrived.
        if (arrived) numbers else start
      } else {
        null
      }
      return other?.let { listOf(it.toList(), numbers.toList()) }
    }

  /** Places on the way between [ends], with what a spring goes past them, a sixteenth of it apart at most. */
  fun way(): List<DoubleArray> {
    val (a, b) = ends ?: return emptyList()
    if (a == b) return emptyList()
    val past = overshoot((read as ReadHandle<*>).ref)
    val steps = ceil(16 * (1 + 2 * past)).toInt()
    return List(steps + 1) { mixed(a.toDoubleArray(), b.toDoubleArray(), -past + (1 + 2 * past) * it / steps) }
  }

  /** Why it cannot be followed where it moves now, though it is the only one that does; or null. */
  val strays: String?
    get() = if (isColor && ends == null) "${named(read)} goes to a third colour before it has arrived, or through keyframes" else null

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

  /** Whether it stands at [value] by now on a phone that animates at the usual speed. */
  val arrived: Boolean
    get() {
      return arrives && (read as ReadHandle<*>).hasArrived()
    }

  /** When the host's animation is over, if the recording that names its target is sent [now]. */
  fun until(now: Long): Long = if (!arrives || arrived) now else now + usualMillis((read as ReadHandle<*>).ref)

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

/** Whether the host's animation has arrived at the target by now, on a phone that animates at the usual speed. */
internal fun ReadHandle<*>.hasArrived(): Boolean = movedAt?.let { PerFrameBudget.clock() - it > usualMillis(ref) } ?: true

private fun usualMillis(ref: AnimatedRef): Long = (1.5 * millis(ref)).toLong() + 200

/** Keyframes may lead a colour through others. */
private fun leavesTheLine(spec: DecodedSpec): Boolean = when (spec) {
  is DecodedSpec.Keyframes -> true
  is DecodedSpec.Repeatable -> leavesTheLine(spec.animation)
  is DecodedSpec.Infinite -> leavesTheLine(spec.animation)
  else -> false
}

/** The colour the host draws at the share [u] of the way from [a] to [b], channel by channel: Compose mixes them in Oklab. */
internal fun mixed(a: DoubleArray, b: DoubleArray, u: Double): DoubleArray {
  val from = oklab(a)
  val to = oklab(b)
  val x = DoubleArray(3) { from[it] + (to[it] - from[it]) * u }
  val l = (x[0] + 0.3963377774 * x[1] + 0.2158037573 * x[2]).pow(3)
  val m = (x[0] - 0.1055613458 * x[1] - 0.0638541728 * x[2]).pow(3)
  val s = (x[0] - 0.0894841775 * x[1] - 1.2914855480 * x[2]).pow(3)
  fun channel(light: Double) = (if (light <= 0.0031308) 12.92 * light else 1.055 * light.pow(1 / 2.4) - 0.055).coerceIn(0.0, 1.0)
  return doubleArrayOf(
    (a[0] + (b[0] - a[0]) * u).coerceIn(0.0, 1.0),
    channel(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s),
    channel(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s),
    channel(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s),
  )
}

private fun oklab(c: DoubleArray): DoubleArray {
  val (r, g, b) = List(3) { c[it + 1].let { x -> if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) } }
  val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
  val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
  val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
  return doubleArrayOf(
    0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
    1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
    0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
  )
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
