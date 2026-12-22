/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.threeway

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.gatea.compose.ExtraRetained
import dev.keliver.compose.gatea.compose.ExtraRetainedEntry
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.nf5.b1.EntryComposition
import dev.keliver.nf5.b1.SectionSet
import dev.keliver.nf5.b1.SubcomposedEntry
import kotlin.coroutines.ContinuationInterceptor
import kotlin.js.Date
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.plus
import kotlinx.coroutines.Dispatchers

/*
 * NF5 B1's A12 kit (`x=b1`, the host's `bench=b1`; docs/nf5-b1/README.md, "A12 shells run"). Bench
 * code only. The app as shipped, plus a stack that composes a loading shell (B1Shells.kt) or the
 * detail HIDDEN in its own sub-composition (the spike's EntryComposition, compiled in from
 * keliver-compose-gatea-composeui/src/b1Guest), started by the host through [ThreewayB1]: in one go
 * (`now`), or as a pausable composition the host resumes one slice per call (`start`, `slice`). Each
 * call is synchronous on the Zipline thread, so the host times it with its own clock.
 */

/**
 * The kit's stack: the shown screens as plain entries of gate A's retained container, and, while
 * [target] is set, one hidden entry FIRST (the container shows its last entry, so the list stays on
 * screen and the hidden entry is never laid out).
 */
internal object B1KitStack : ThreewayStack {
  /** What to compose hidden; null: nothing (the hidden entry and its composition are disposed). */
  var target: B1Shell? by mutableStateOf(null)

  /** The hidden entry's composition, once the main composition made its node; null otherwise. */
  var entry: EntryComposition? = null
    private set

  /** The content [entry] composes when the host says `now` or `start`; null once started. */
  private var body: (@Composable () -> Unit)? = null

  /** NF5 B1 sections: the hidden entry's sections (a [B1Shell] with `sections` > 0 and a sectioned body), else null. */
  private var sectionSet: SectionSet? = null

  /**
   * Runs one guest frame on the spot: every recomposer recomposes and applies, then each UI sends the batch
   * its composition made (`StandardAppLifecycle.sendFrame`; set by the service in Main.kt). The `emit`,
   * `nowframe` and `bind*` commands use it to time the batch inside a command, as the profile's `b1emit` does.
   */
  var sendFrame: ((Long) -> Unit)? = null
  private var frameNanos = 0L

  private fun frame(): Long = frameNanos.also { frameNanos += FRAME_NANOS }

  /** A bound shell's compositions' frame clocks (the entry's, then each section's), stepped one by one by `bindstep`. */
  private val clocks = ArrayList<BroadcastFrameClock>()

  /** The shell is composed fresh, in one go with its sections (the tap's cheap form: `prep:fresh-<shell>`), not prepared. */
  private var fresh = false

  /** MS4-20d's arm (`anim-<kind>-<n>`): [animRows] rows of [OpenValues] of [animKind] beside the detail; 0: none. */
  private var animRows: Int = 0
  private var animKind: String = "plain"

  /** The next open's item (ThreewayApp's `next`: the list's first row before any open), for [B1Shell.Full]. */
  private var item: Any? = null

  private var locals: androidx.compose.runtime.CompositionLocalContext? = null

  @Composable
  override fun Show(keys: List<Any>, next: Any?, onBack: () -> Unit, content: @Composable (Any) -> Unit) {
    item = next
    val scope = rememberCoroutineScope()
    ExtraRetained(backHandled = 0, onBack = {}, modifier = Fill) {
      val t = target
      if (t != null) key(SLOT, t) { Hidden(t, content, scope) }
      for (k in keys) {
        key(k) {
          ExtraRetainedEntry(key = "shown", hostBack = false, modifier = Fill) { content(k) }
        }
      }
    }
  }

  @Composable
  private fun Hidden(shell: B1Shell, content: @Composable (Any) -> Unit, scope: kotlinx.coroutines.CoroutineScope) {
    val applier = currentComposer.applier
    locals = currentCompositionLocalContext
    val node = remember { arrayOfNulls<Any>(1) }
    // The entry's key carries the epoch (B1Wire.entryKey): a bind (the `bind*` commands) changes it, so the main
    // composition has its part of the bind. 1 in every case but a bind's, so the other arms' key is as it was.
    SubcomposedEntry(key = "b1|P|${B1BindState.epoch}|${shell.code}", hostBack = false, modifier = Fill, onNode = { node[0] = it })
    SideEffect {
      if (entry == null) {
        val effects = scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher ?: Dispatchers.Unconfined
        // A bound shell's compositions each get a frame clock of their own (created in order: the entry's,
        // then each section's), so the bind steps one composition per call ([command] `bindstep`); every
        // other shell runs on the guest's own clock, as it did.
        clocks.clear()
        B1BindState.inPlace = shell.inPlace
        val loopScope: () -> CoroutineScope = if (shell.bound) {
          { BroadcastFrameClock().let { c -> clocks += c; scope + c } }
        } else {
          { scope }
        }
        entry = EntryComposition(applier, node[0]!!, loopScope(), effects)
        val shellBody = b1ShellContent(shell)
        val sectioned = b1SectionedBody(shell, SectionEnv(applier, loopScope, effects, prepared = !fresh) { sectionSet = it })
        val detail = item
        val rows = animRows
        val kind = animKind
        body = when {
          sectioned != null -> sectioned
          shellBody != null -> { { Column(Fill.background(Color.White)) { shellBody() } } }
          // The detail as ThreewayApp composes it, hidden: it does not report `composed`.
          // MS4-20d's arm: the animated (or plain) value rows are composed in the same pass.
          detail != null -> {
            {
              CompositionLocalProvider(LocalDetailHidden provides true) { content(detail) }
              if (rows > 0) OpenValues(rows, kind)
            }
          }
          else -> null
        }
      }
    }
    DisposableEffect(Unit) {
      onDispose {
        sectionSet?.dispose()
        sectionSet = null
        entry?.dispose()
        entry = null
        body = null
      }
    }
  }

  /** The host's command (one synchronous call on the Zipline thread); a JSON object. */
  fun command(command: String): String {
    val name = command.substringBefore(':')
    val arg = command.substringAfter(':', "")
    return when (name) {
      "nop" -> "{}"
      // The hidden entry for a shell (B1Shells.kt's codes, or `full`); made in the next frame.
      // The answer's `sections` is the shell's section count (0: not sectioned; the host picks the loop by it).
      // `anim-<plain|animated>-<n>` (MS4-20d's arm) is the detail with n value rows beside it.
      // `fresh-<shell>`: the shell composed fresh (`now`, sections composed in the same call), the tap's cheap form.
      // The answer also says whether the shell is a bound one (the bind's cost: `bind*`).
      "prep" -> {
        B1BindState.reset()
        fresh = arg.startsWith("fresh-")
        if (arg.startsWith("anim-")) {
          val (_, kind, n) = arg.split('-')
          animKind = kind
          animRows = n.toInt()
          target = B1Shell.Full
        } else {
          animRows = 0
          target = B1Shell.of(arg.removePrefix("fresh-"))
        }
        Snapshot.sendApplyNotifications()
        """{"sections":${target?.sections ?: 0},"bound":${target?.bound ?: false}}"""
      }
      // Whether `prep`'s entry exists and waits for `now` or `start`; after `reset`, whether it is gone.
      "ready" -> """{"ready":${entry != null && body != null}}"""
      "gone" -> """{"gone":${entry == null}}"""
      // Composes and applies the content in one go (an unpaused Prepared entry).
      "now" -> timed { e, b -> e.setContentNow({ locals }, b) }
      // Starts the pausable composition; nothing is composed until `slice`.
      "start" -> timed { e, b -> e.startPaused({ locals }, b) }
      // One slice: pauses once <arg> pause checks passed; the last slice applies.
      "slice" -> {
        val e = entry ?: return """{"error":"no entry"}"""
        val checks = arg.toInt()
        var n = 0
        val began = Date.now()
        val done = e.slice { ++n > checks }
        """{"done":$done,"checks":$n,"guestMs":${Date.now() - began}}"""
      }
      // NF5 B1 sections: one CALL of a sectioned preparation, after `start`: the chrome first (it registers
      // the sections), then one section per call, each composed in one go and applied (the profile's
      // `b1call`). `done` is true when nothing is left. The batch the call's changes make is sent in
      // the guest's next frame, which this call does not include: the host's `emit` after it times that.
      "call" -> {
        val e = entry ?: return """{"error":"no entry"}"""
        val set = sectionSet ?: return """{"error":"not a sectioned shell"}"""
        val began = Date.now()
        if (!e.isComplete) e.slice { false } else set.sliceNext { false }
        val done = e.isComplete && !set.hasPending()
        """{"done":$done,"guestMs":${Date.now() - began}}"""
      }
      // The guest's frame, run now: what the guest does between two calls (the batch of the call before it,
      // and any recomposition that is due). The profile's `b1emit`.
      "emit" -> {
        val send = sendFrame ?: return """{"error":"no frame hook"}"""
        val began = Date.now()
        send(frame())
        """{"guestMs":${Date.now() - began}}"""
      }
      // MS4-20d's arm: `now`, then the held effects released (the animations' starts) and the frame run, in the
      // one timed command, so animated minus plain holds the animations' start and the batch.
      "nowframe" -> {
        val send = sendFrame ?: return """{"error":"no frame hook"}"""
        timed { e, b ->
          e.setContentNow({ locals }, b)
          e.held.release()
          sectionSet?.release()
          send(frame())
        }
      }
      // The bind (SECTIONS.md, "Bind cost"), on a prepared bound shell: the tap's own write, the entry's epoch
      // and route in ONE snapshot, then every composition's held effects released. `bindstep:<k>` then runs
      // composition k's frame (the entry's is 1) AND the guest's frame (the batch), in one command (`emit` after
      // the write is the main composition's frame and the batch, step 0's second half); `bindframes`
      // does all the frames in one command. Between the write and the frames the host polls `bindready`. A
      // composition whose recomposer was not invalidated is an error.
      "bindwrite" -> {
        bindWrite()
        """{"clocks":${clocks.size}}"""
      }
      "bindstep" -> {
        val send = sendFrame ?: return """{"error":"no frame hook"}"""
        val clock = clocks.getOrNull(arg.toInt() - 1) ?: return """{"error":"no composition $arg"}"""
        if (!clock.hasAwaiters) return """{"error":"composition $arg has nothing to recompose"}"""
        val began = Date.now()
        // The composition's frame AND the guest's own (the batch its changes make), in this one command: the
        // host's own frame cannot send the step's batch untimed between this command and an `emit`.
        clock.sendFrame(frame())
        send(frame())
        """{"guestMs":${Date.now() - began}}"""
      }
      // Whether every bound composition's recomposer is waiting for a frame. After `bindwrite` it is not at once:
      // the write wakes each recomposer's loop through its dispatcher (the guest's event loop), and only that
      // loop, once it has run, asks the frame clock for a frame. The host polls this between the write and the
      // frames (the hop is not compute, and is outside every timed command). The cause of the first dry run's
      // "composition 1 has nothing to recompose": the frames were asked for in the write's own command.
      "bindready" -> """{"ready":${clocks.isNotEmpty() && clocks.all { it.hasAwaiters }}}"""
      // Every bound composition's frame and then the guest's own (the main composition and the batch): the frames
      // of the bind in one command, after `bindwrite` and `bindready` (the profile's `b1bind` minus the write).
      "bindframes" -> {
        val send = sendFrame ?: return """{"error":"no frame hook"}"""
        val began = Date.now()
        for ((i, clock) in clocks.withIndex()) {
          if (!clock.hasAwaiters) return """{"error":"composition ${i + 1} has nothing to recompose"}"""
          clock.sendFrame(frame())
        }
        send(frame())
        """{"guestMs":${Date.now() - began}}"""
      }
      "reset" -> {
        target = null
        Snapshot.sendApplyNotifications()
        "{}"
      }
      else -> """{"error":"unknown command $name"}"""
    }
  }

  /** The tap's guest write at a bind (B1Nav.bind): epoch and route in one snapshot, then every composition's held effects released. */
  private fun bindWrite() {
    Snapshot.withMutableSnapshot {
      B1BindState.epoch = 2
      B1BindState.data = "A1042"
    }
    entry?.held?.release()
    sectionSet?.release()
  }

  private inline fun timed(start: (EntryComposition, @Composable () -> Unit) -> Unit): String {
    val e = entry ?: return """{"error":"no entry"}"""
    val b = body ?: return """{"error":"no content (full needs the list's data)"}"""
    body = null
    val began = Date.now()
    start(e, b)
    return """{"guestMs":${Date.now() - began}}"""
  }

  @Composable
  override fun rowPress(key: Any): Modifier = Modifier

  private const val SLOT = "b1-hidden"
  private const val FRAME_NANOS = 16_666_667L
  private val Fill = Modifier.fillMaxSize()
}
