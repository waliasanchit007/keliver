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
