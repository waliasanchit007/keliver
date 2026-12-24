/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.host.threeway

import android.os.Looper
import android.os.SystemClock
import android.util.Printer

/**
 * NF5 B5 (docs/nf5-b5/README.md), benchmark-only: what the main thread did between a tap's UP and the end of the frame that
 * made the first draw after it (`x=mainlog`). Each main-thread message is recorded with its start and end by the looper's own
 * message logging (the callback string names it), so a [Window] says how much of the tap's frame was a message, which message
 * was the longest and how long the frame's own message ran. **A stage of its own**: the logging allocates a string per
 * message, so no timing stage runs with it (the kit's `frame` stage only).
 *
 * The clock is injected ([nanoClock]): the window's arithmetic is a plain function of recorded messages and is tested on the
 * JVM (`B5ProbesTest`) with no looper and no real time.
 */
internal class MainLog(private val nanoClock: () -> Long = SystemClock::elapsedRealtimeNanos) : Printer {
  internal class Msg(val name: String, val startNs: Long) {
    var endNs: Long = -1
  }

  /** What the main thread did in one tap's frame. Times in ms; [top] is `name:ms` of the three longest messages. */
  internal class Window(
    val messages: Int,
    val busyMs: Double,
    val maxMs: Double,
    val maxName: String,
    val frameMs: Double,
    val frameName: String,
    val top: String,
  )

  private val msgs = ArrayList<Msg>()
  private var current: Msg? = null
  private var armedAtNs = 0L
  private var frameStartNs = -1L

  fun install() {
    Looper.getMainLooper().setMessageLogging(this)
  }

  /** The tap's UP is about to be dispatched: forget everything before it. */
  fun arm() {
    msgs.clear()
    armedAtNs = nanoClock()
    frameStartNs = -1L
  }

  /** The first draw after the UP is happening inside the message in progress: that is the tap's frame. */
  fun onFirstDraw() {
    if (frameStartNs < 0) frameStartNs = current?.startNs ?: nanoClock()
  }

  override fun println(line: String) {
    if (line.startsWith(">>>>> ")) {
      // ">>>>> Dispatching to Handler (h) {id} callback: what" -> "callback"
      val callback = line.substringAfter("} ", "").substringBefore('@').substringBefore(": ").takeLast(80)
      current = Msg(callback, nanoClock())
    } else if (line.startsWith("<<<<< ")) {
      val m = current ?: return
      m.endNs = nanoClock()
      if (m.startNs >= armedAtNs && msgs.size < 4_000) msgs += m
      current = null
    }
  }

  /** The window from the arm to the end of the frame message, or null when no draw was seen after the arm. */
  fun window(): Window? = windowOf(msgs, frameStartNs)

  companion object {
    /** Pure: the messages that started at or before [frameStartNs], measured. Null without a frame. */
    internal fun windowOf(all: List<Msg>, frameStartNs: Long): Window? {
      if (frameStartNs < 0) return null
      val inWindow = all.filter { it.endNs >= 0 && it.startNs <= frameStartNs }
      if (inWindow.isEmpty()) return null
      fun ms(m: Msg) = (m.endNs - m.startNs) / 1e6
      val longest = inWindow.maxByOrNull(::ms)!!
      val frame = inWindow.firstOrNull { it.startNs == frameStartNs }
      val top = inWindow.sortedByDescending(::ms).take(3).joinToString(";") { "${it.name.replace(' ', '_')}:${String.format(java.util.Locale.US, "%.1f", ms(it))}" }
      return Window(
        messages = inWindow.size,
        busyMs = inWindow.sumOf(::ms),
        maxMs = ms(longest),
        maxName = longest.name,
        frameMs = frame?.let(::ms) ?: -1.0,
        frameName = frame?.name ?: "-",
        top = top,
      )
    }
  }
}

/**
 * What the container's reveal reported ([dev.keliver.compose.core.composeui.LocalRevealReports]: the same names the production
 * host's `KeliverRevealCounts` records), kept so that EACH open can say how it was opened (README section 4). Main thread only.
 * [since] turns two snapshots into the open's `n_h*` fields.
 */
internal class RevealTally {
  private val counts = HashMap<String, Int>()
  private var liveMs = -1L

  fun record(name: String, kind: String, detail: String?) {
    counts[name] = (counts[name] ?: 0) + 1
    if (name == "nav.revealSkipped") {
      val key = "nav.revealSkipped:${detail ?: ""}"
      counts[key] = (counts[key] ?: 0) + 1
    }
    if (name == "nav.revealLive") liveMs = detail?.toLongOrNull() ?: -1L
  }

  fun snapshot(): Map<String, Int> = HashMap(counts)

  /**
   * The fields of one open: what was reported since [before] was taken. `n_hLive`: reveals that went live; `n_hDeclined`: the guest
   * declined; `n_hSkipped`: a tap that could not reveal, `n_hNotPrepared` of them because nothing was prepared; `n_hTimeout`:
   * `revealTimeout` and `cancelTimeout`; `n_hLiveMs`: the container's own tap-to-live time, when one went live.
   */
  fun since(before: Map<String, Int>): Map<String, Long> {
    fun d(name: String) = ((counts[name] ?: 0) - (before[name] ?: 0)).toLong()
    val out = linkedMapOf(
      "n_hLive" to d("nav.revealLive"),
      "n_hDeclined" to d("nav.revealDeclined"),
      "n_hSkipped" to d("nav.revealSkipped"),
      "n_hNotPrepared" to d("nav.revealSkipped:notPrepared"),
      "n_hTimeout" to d("nav.revealTimeout") + d("nav.cancelTimeout"),
    )
    if (out.getValue("n_hLive") > 0 && liveMs >= 0) out["n_hLiveMs"] = liveMs
    return out
  }
}

/**
 * THE ONE CLOCK of the kit's numbers: microseconds on `SystemClock.elapsedRealtimeNanos` (monotonic; it never steps with the wall
 * clock). Every host-side time of an open (the UP, the data's draw, the destination's first draw, the guest's frames) is read here;
 * a number of an open is a difference of two of them. The guest's own marks (`click`, `composed`, ...) come from QuickJS's
 * `Date.now()` in whole milliseconds on the wall clock (there is no other clock in the guest): they are never subtracted from a
 * host time except through [wallOffsetUs], and only to a tolerance of a few milliseconds (the call-to-frame association).
 */
internal object B5Clock {
  fun nowUs(): Long = SystemClock.elapsedRealtimeNanos() / 1000

  /** `wall - monotonic` in microseconds at this instant: a wall-clock millisecond `w` is about `w * 1000 - wallOffsetUs()` here. */
  fun wallOffsetUs(): Long = System.currentTimeMillis() * 1000 - nowUs()
}

/**
 * The guest's frames, from the host's side of Zipline: one entry per `AppLifecycle.sendFrame` call, whose duration (call to return)
 * is the frame's compose, the preparation call inside it and the batch it sends (`sendChanges` runs inside the call): B1's
 * "call + emit". WITH START AND END on [B5Clock], so that a frame is found by WHEN it ran (a window between two taps, the frame
 * that held a preparation call, the frame in flight at a tap), never by a counter that was reset at the wrong moment. This class
 * keeps no clock. Any thread.
 */
internal class FrameLog(private val capacity: Int = 2048) {
  internal class Frame(val startUs: Long, val endUs: Long) {
    val durUs: Long get() = endUs - startUs
  }

  private val frames = ArrayList<Frame>()
  private var openStartUs = 0L

  @Synchronized
  fun begin(us: Long) {
    openStartUs = us
  }

  @Synchronized
  fun end(us: Long) {
    if (openStartUs == 0L) return
    if (frames.size >= capacity) frames.subList(0, capacity / 4).clear()
    frames += Frame(openStartUs, us)
    openStartUs = 0L
  }

  /** The start of the frame in flight, or 0 when the guest is idle. */
  @Synchronized
  fun inFlightSinceUs(): Long = openStartUs

  /** The frames that STARTED in `[fromUs, toUs)`. */
  @Synchronized
  fun between(fromUs: Long, toUs: Long): List<Frame> = frames.filter { it.startUs >= fromUs && it.startUs < toUs }

  /** The end of the frame that started at [startUs], or null when it is still running (or fell out of the log). */
  @Synchronized
  fun endOf(startUs: Long): Long? = frames.lastOrNull { it.startUs == startUs }?.endUs

  /** The longest frame holding [atUs] (within [slackUs] each side), or null. The frame in flight is not included. */
  @Synchronized
  fun holding(atUs: Long, slackUs: Long): Frame? = frames.filter { atUs >= it.startUs - slackUs && atUs <= it.endUs + slackUs }.maxByOrNull { it.durUs }
}

/** What the frames between two taps were: the window's fields (`n_pf*`). */
internal object FrameWindow {
  fun fields(window: List<FrameLog.Frame>): Map<String, Long> = linkedMapOf(
    "n_pfFrames" to window.size.toLong(),
    "n_pfMaxUs" to (window.maxOfOrNull { it.durUs } ?: 0L),
    "n_pfOver100" to window.count { it.durUs > 100_000L }.toLong(),
    "n_pfOver200" to window.count { it.durUs > 200_000L }.toLong(),
  )
}

/** Whether a step of a series is an OPEN (a detail comes on screen): `open`, B-3's aimed `open-prep`, the quick re-tap's `open-re`. */
internal fun isOpenStep(bench: String): Boolean = bench == "open" || bench == "open-prep" || bench == "open-re"

/**
 * What the guest still did AFTER a back's own frame (`n_after*`, README section 4): keliver-nav tells a popped entry's content of its
 * park one frame later, so the shell composes when the list is already on screen. The work did not go away; these fields say how
 * long it is and when it ends. [fields] gets every guest frame that started between the back's UP and the reading: the FIRST is the
 * back's own (it composes the list), the others are what was left after it.
 */
internal object BackFrames {
  /** A frame at least this long is work a tap could meet; shorter ones (the tell itself, an empty frame) do not move `n_afterEndUs`. */
  const val LONG_US = 8_000L

  fun fields(frames: List<FrameLog.Frame>, upUs: Long): Map<String, Long> {
    val own = frames.firstOrNull() ?: return emptyMap()
    val after = frames.drop(1)
    return linkedMapOf(
      "n_afterOwnUs" to own.durUs,
      "n_afterFrames" to after.size.toLong(),
      "n_afterMaxUs" to (after.maxOfOrNull { it.durUs } ?: 0L),
      "n_afterSumUs" to after.sumOf { it.durUs },
      // From the UP to the end of the last long frame; 0: none was long.
      "n_afterEndUs" to (after.lastOrNull { it.durUs >= LONG_US }?.let { it.endUs - upUs } ?: 0L),
    )
  }
}

/**
 * B1's "call + emit" PER CALL: each preparation call the guest's listener reported (its end on the wall clock in ms, its length in
 * ms) is looked up in the [FrameLog] as the frame that held it, and that frame's duration is the call's call + emit. A frame that
 * holds a call cannot be shorter than the call: [Result.below] counts the calls whose frame is shorter than the call by more than
 * the call's own millisecond truncation, which only a broken window or a broken clock produces (analyse.sh says KIT FAULT).
 */
internal object CallFrames {
  internal class Result(
    val calls: Int,
    val found: Int,
    val missing: Int,
    val below: Int,
    val maxFrameUs: Long,
    val frameOfCallUs: List<Long>,
    /** The start of every frame that held a call, to ask whether the frame in flight at a tap was one of them. */
    val callFrameStarts: Set<Long>,
  )

  /** [calls]: (end in wall ms, length in ms). */
  fun associate(calls: List<Pair<Long, Long>>, log: FrameLog, wallOffsetUs: Long, slackUs: Long = 3_000): Result {
    var found = 0
    var below = 0
    var max = 0L
    val perCall = ArrayList<Long>()
    val starts = HashSet<Long>()
    for ((endWallMs, callMs) in calls) {
      // The guest truncated the end to a whole millisecond: it was somewhere in [endWallMs, endWallMs + 1) ms.
      val endUs = endWallMs * 1000 - wallOffsetUs + 500
      val f = log.holding(endUs, slackUs + 500)
      if (f == null) {
        perCall += -1L
        continue
      }
      found++
      perCall += f.durUs
      starts += f.startUs
      if (f.durUs > max) max = f.durUs
      if (f.durUs / 1000.0 + 1.0 < callMs) below++
    }
    return Result(calls.size, found, calls.size - found, below, max, perCall, starts)
  }

  fun fields(r: Result): Map<String, Long> = linkedMapOf(
    "n_cfCalls" to r.calls.toLong(),
    "n_cfFound" to r.found.toLong(),
    "n_cfMissing" to r.missing.toLong(),
    "n_cfBelow" to r.below.toLong(),
    "n_cfMaxUs" to r.maxFrameUs,
  )
}

/**
 * Whether a guest modifier element is the semantics block that carries [tag] (the destination's `testTag`). The element the HOST
 * receives is the generated `ExtraSemanticsImpl` (the schema's `ExtraSemantics` is the guest's class), so the name is a PREFIX: the
 * first two dry runs compared it exactly, no decoration was ever applied, and the destination probe read the data's own draw
 * (RevealDestinationProbeTest in `keliver-compose-core-composeui` shows both, on the real container).
 */
internal fun isDestinationTag(simpleName: String, text: String, tag: String): Boolean = simpleName.startsWith("ExtraSemantics") && text.contains(tag)

/**
 * The first frame in which a node of the DESTINATION is drawn: the open's own first draw (README section 4). Every arm reports
 * it the same way: [hit] is called from inside the frame's traversal by whatever the arm draws the destination with (the core
 * guest: the destination root's decoration, which runs in the layout and the draw of a SHOWN entry, never of a hidden one; native
 * and the guests' inline opens: the draw of the composition that applied the destination's first content), and the END of that
 * frame's main-thread work is stamped one message later. A hit before [arm] (the tap's UP) is ignored, and so is any later one: a
 * press highlight, a ripple or the list's own frame is never a hit.
 */
internal class DestinationProbe(private val clockUs: () -> Long, private val postAtFront: (() -> Unit) -> Unit) {
  @Volatile private var armed = false
  var firstUs = 0L
    private set
  var endUs = 0L
    private set

  fun arm() {
    firstUs = 0L
    endUs = 0L
    armed = true
  }

  /** A back or a reload has no destination: nothing of an earlier open is left to be read as its first draw (the second dry run's negative fields). */
  fun disarm() {
    armed = false
    firstUs = 0L
    endUs = 0L
  }

  /** Main thread, inside a frame's traversal. */
  fun hit() {
    if (!armed || firstUs != 0L) return
    firstUs = clockUs()
    postAtFront { endUs = clockUs() }
  }
}

/**
 * B-3's tap, aimed from the host's own signals instead of a guessed delay. The guest's frames are seen from the host's side of
 * Zipline ([FrameLog]'s begin and end); a preparation's call is a long frame (at least [longUs]). The rule: after [arm], wait for
 * the END of the first long frame (a preparation call; with [requireLong] false, the end of any frame: the baseline arm, which
 * has no preparation), then put the finger DOWN at the START of the next guest frame (the preparation's second call runs in it),
 * and the activity lifts it after the bench's usual hold. If nothing qualifies within [capUs] the finger goes down anyway and the
 * open says so ([missed]). The clock is the caller's: the state machine reads none.
 */
internal class TapAimer(private val longUs: Long = 8_000, private val capUs: Long = 3_000_000) {
  private var armedAtUs = -1L
  private var requireLong = true
  private var sawEnd = false
  private var fired = false
  @Volatile var missed = false
    private set

  // Called from the Zipline thread (frames) and the main thread (the cap): every method is synchronized.
  @Synchronized
  fun arm(nowUs: Long, requireLong: Boolean) {
    armedAtUs = nowUs
    this.requireLong = requireLong
    sawEnd = false
    fired = false
    missed = false
  }

  /** A guest frame ended: remembers it was the qualifying one (the finger goes down at the next frame's start, [frameStart]). */
  @Synchronized
  fun frameEnd(startUs: Long, endUs: Long) {
    if (armedAtUs < 0 || fired || startUs < armedAtUs) return
    if (!requireLong || endUs - startUs >= longUs) sawEnd = true
  }

  /** A guest frame started: true when this is the moment of the DOWN. */
  @Synchronized
  fun frameStart(us: Long): Boolean {
    if (armedAtUs < 0 || fired || us < armedAtUs || !sawEnd) return false
    fired = true
    return true
  }

  /** The cap: true when the finger must go down now because no frame qualified in time. */
  @Synchronized
  fun tick(nowUs: Long): Boolean {
    if (armedAtUs < 0 || fired || nowUs - armedAtUs < capUs) return false
    fired = true
    missed = true
    return true
  }

  @Synchronized
  fun disarm() {
    armedAtUs = -1L
  }
}
