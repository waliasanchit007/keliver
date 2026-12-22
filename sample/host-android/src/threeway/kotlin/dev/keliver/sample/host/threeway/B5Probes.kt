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
 * The guest's frames between two taps, from the host's side of Zipline: one entry per `AppLifecycle.sendFrame` call, whose duration
 * (call to return) is the frame's compose, the preparation call inside it and the batch it sends (`sendChanges` runs inside the
 * call): B1's "call + emit". Durations come in nanoseconds from the caller's clock; this class keeps no clock. [take] returns what
 * was added since the last [take] and starts over. Any thread.
 */
internal class FrameStats {
  internal class Taken(val frames: Int, val maxNs: Long, val over100: Int, val over200: Int)

  private var frames = 0
  private var maxNs = 0L
  private var over100 = 0
  private var over200 = 0

  @Synchronized
  fun add(ns: Long) {
    frames++
    if (ns > maxNs) maxNs = ns
    if (ns > 100_000_000L) over100++
    if (ns > 200_000_000L) over200++
  }

  @Synchronized
  fun take(): Taken = Taken(frames, maxNs, over100, over200).also {
    frames = 0
    maxNs = 0L
    over100 = 0
    over200 = 0
  }

  companion object {
    /** The open's fields: the frames, the longest in microseconds (call + emit), and how many ran over 100 and 200 ms. */
    fun fields(t: Taken): Map<String, Long> = linkedMapOf(
      "n_pfFrames" to t.frames.toLong(),
      "n_pfMaxUs" to t.maxNs / 1000,
      "n_pfOver100" to t.over100.toLong(),
      "n_pfOver200" to t.over200.toLong(),
    )
  }
}
