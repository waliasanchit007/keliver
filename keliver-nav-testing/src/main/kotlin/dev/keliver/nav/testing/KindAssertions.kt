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
@file:OptIn(ExperimentalKeliverNavKindApi::class)

package dev.keliver.nav.testing

import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.KeliverNavDataArrives
import dev.keliver.nav.KeliverNavKind
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/*
 * NF5 B2 S5, the tests of a SIMPLE kind (docs/SHOW_BEFORE_COMPUTE.md 3.4, "Generated tests per declared kind"). An app's test
 * calls each with its kind and its fixtures; every failure names the kind, the sample route and the rule.
 *
 * Wall time is never asserted: time is virtual, and a check counts calls and compares trees.
 */

/** How long a visit runs before it is judged: frames of 100 ms of virtual time. */
private const val VISIT_FRAMES = 6
private const val VISIT_STEP_MILLIS = 100L

/** How long a prepared or a parked kind is watched: 30 s of virtual time, in frames of one second. */
private const val WATCH_FRAMES = 30
private const val WATCH_STEP_MILLIS = 1_000L

private fun fail(assertion: String, kindId: String, sample: Any?, rule: String, detail: String): Nothing {
  val where = if (sample == null) "no route (prepared, not yet bound)" else "sample route $sample"
  throw AssertionError("$assertion failed: kind '$kindId', $where. Rule: $rule. $detail")
}

/** A kind with no sample says so; a revealable kind with fewer than two fails (a rebind needs two items). Never passes silently. */
private fun <R : Any, A : R> KeliverNavKind<R, A>.requireSamples(assertion: String) {
  if (samples.isEmpty()) {
    fail(assertion, id, null, "a kind's generated tests open it with its declared samples", "The kind declares no samples: add `samples = listOf(…)` to its declaration (two or more for a revealable kind). Nothing was tested.")
  }
  if (revealable && samples.size < 2) {
    fail(assertion, id, samples.first(), "a revealable kind declares at least two samples (a rebind needs an item to rebind from)", "It declares ${samples.size}: add another.")
  }
}

private fun <R : Any, A : R> TestScope.guest(
  kind: KeliverNavKind<R, A>,
  fixtures: KindFixtures<R, A>,
  mode: KindCapabilityMode,
): KindGuest<R, A> = KindGuest(this, kind, fixtures, KindCallLog(mode))

private fun Throwable.isCapabilityCall(): Boolean = generateSequence(this) { it.cause }.any { it is KindCapabilityCalled }

/**
 * Runs [block] on the guest, closes it, then reports what only the end of the run shows (O4, O6): a call made from another thread
 * than the test's, and an exception an effect threw (a capability that was told to fail is not one: it is the point of the run).
 */
private fun <R : Any, A : R, T> KindGuest<R, A>.use(assertion: String, kind: KeliverNavKind<R, A>, sample: Any?, block: (KindGuest<R, A>) -> T): T {
  val result = try {
    block(this)
  } finally {
    close()
  }
  val offThread = log.callsOffTheTestThread
  if (offThread.isNotEmpty()) {
    fail(assertion, kind.id, sample, "the test runs on virtual time on ONE thread, so every capability call is made on it", "A call was made from another thread: ${offThread.take(3).joinToString()}. Work on `Dispatchers.IO` or `Default` is outside virtual time, so the test cannot tell what it did. The app's fakes must answer on the dispatcher they are called on, and the kind's repository must take its dispatcher from the app (give it the test's), not name `Dispatchers.IO`.")
  }
  val threw = uncaught.filterNot { it.isCapabilityCall() }
  if (threw.isNotEmpty()) {
    fail(assertion, kind.id, sample, "an effect of the kind does not throw", "It threw: ${threw.take(3).joinToString { "$it" }}.")
  }
  return result
}

/** The first place two dumps differ, a few characters around it. */
private fun firstDifference(a: String, b: String): String {
  val i = a.indices.firstOrNull { it >= b.length || a[it] != b[it] } ?: a.length
  fun around(s: String) = s.substring((i - 60).coerceAtLeast(0), (i + 80).coerceAtMost(s.length))
  return "first difference at character $i: «${around(a)}» against «${around(b)}»"
}

private fun hintKindCallLog(declared: KeliverNavDataArrives): String = when (declared) {
  KeliverNavDataArrives.Cache -> "route the fake storage through `log.callNow(KindChannel.Storage, \"read key\") { … }` (or `log.call(KindChannel.Storage, …)` if it suspends)"
  else -> "route the fake HTTP, and the fake bridge that fetches, through `log.call(KindChannel.Network, \"GET /path\", label = \"http\") { … }` (the channel says what the call is, the label is the app's own word for it)"
}

/**
 * B3: for a `Fetch` or `Cache` kind, an answered visit to [sample] records at least one call. If it records none, the app's fakes
 * do not go through [KindCallLog] and every check that counts calls proves nothing.
 */
private fun <R : Any, A : R> requireRecorded(assertion: String, kind: KeliverNavKind<R, A>, sample: A, recorded: List<KindCall>) {
  if (kind.dataArrives != KeliverNavDataArrives.Arguments && recorded.isEmpty()) {
    fail(assertion, kind.id, sample, "a kind that declares ${kind.dataArrives} makes a call after the bind, and the test sees it", "The answered visit recorded no call: the app's fakes do not go through KindCallLog, so this test proves nothing. ${hintKindCallLog(kind.dataArrives).replaceFirstChar { it.uppercase() }}.")
  }
}

/**
 * I6: the kind's shell, composed Prepared against capabilities that fail on any call, runs frames (30 s of virtual time); nothing
 * may be called. A load, an analytics event or a read marked "seen" in a plain effect body, in the composition itself or in a
 * coroutine started there and delayed fails it.
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertInertWhenPrepared(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertInertWhenPrepared"
  kind.requireSamples(name)
  runTest {
    val g = guest(kind, fixtures, KindCapabilityMode.FailOnAnyCall)
    g.use(name, kind, null) {
      g.prepare()
      g.runFor(WATCH_FRAMES, WATCH_STEP_MILLIS)
    }
    val called = g.log.calls
    if (called.isNotEmpty()) {
      fail(name, kind.id, null, "I6: a prepared screen runs before any tap, so it calls no capability (HTTP, bridge, storage, analytics)", "It called: ${called.joinToString()}. Put the call in a LaunchedEffect keyed on the route (held until the bind), not in the composition or a SideEffect/DisposableEffect body.")
    }
    // The run above proves nothing if the app's fakes do not record: one answered visit must record a call (a kind whose data is its route's records none).
    val sample = kind.samples.first()
    val answered = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce)
    var recorded: List<KindCall> = emptyList()
    answered.use(name, kind, sample) {
      answered.prepare()
      val mark = answered.log.calls.size
      answered.bind(sample)
      answered.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
      recorded = answered.log.calls.drop(mark)
    }
    requireRecorded(name, kind, sample, recorded)
  }
}

/**
 * I6: bind to each sample route, run its effects, pop. After the park no coroutine from the visit is alive (in the application's
 * scope, nor in the guest's own) and no call is made in the following frames (the capabilities fail, and 30 s of virtual time pass).
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertInertAfterVisit(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertInertAfterVisit"
  kind.requireSamples(name)
  runTest {
    for (sample in kind.samples) {
      val g = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce)
      var after: List<KindCall> = emptyList()
      var visit: List<KindCall> = emptyList()
      var before = 0
      var alive = 0
      var guestBefore = 0
      var guestAlive = 0
      g.use(name, kind, sample) {
        g.prepare()
        before = g.appJobsAlive
        guestBefore = g.guestJobsAlive
        val bindMark = g.log.calls.size
        g.bind(sample)
        g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
        visit = g.log.calls.drop(bindMark)
        g.pop()
        alive = g.appJobsAlive
        guestAlive = g.guestJobsAlive
        g.log.mode = KindCapabilityMode.FailOnAnyCall
        val mark = g.log.calls.size
        g.runFor(WATCH_FRAMES, WATCH_STEP_MILLIS)
        after = g.log.calls.drop(mark)
      }
      requireRecorded(name, kind, sample, visit)
      // A per-visit event (a "screen viewed", a mark as read) happens once in a visit: LaunchedOnceShown restarts when its keys change.
      // Only a call the fixture's fake MARKED `oncePerVisit` is held to it: a poll, an event logged for two rows or a call made again on
      // recomposition may repeat, and the app writes nothing for the harness.
      val twice = visit.filter { it.oncePerVisit }.groupingBy { it }.eachCount().filterValues { it > 1 }
      if (twice.isNotEmpty()) {
        fail(name, kind.id, sample, "I7: what the fixture marks as once per visit (an analytics event, a read marked seen) happens once in the visit to $sample", "In one visit it happened more than once: ${twice.entries.joinToString { "${it.key} x${it.value}" }}. An effect that restarts when a key changes runs again: key `LaunchedOnceShown`/`LaunchedEffect` on the route alone, never on data that arrives during the visit, and do not write the same event in two effects.")
      }
      val rule = "I6: after the park nothing of the visit is alive: no coroutine, no call"
      val hint = "Launch the visit's work in a LaunchedEffect keyed on the route, not into a scope that outlives it."
      if (alive > before) {
        fail(name, kind.id, sample, rule, "${alive - before} coroutine(s) started during the visit are still running in the application's scope after the pop. $hint")
      }
      if (guestAlive > guestBefore) {
        fail(name, kind.id, sample, rule, "${guestAlive - guestBefore} coroutine(s) started during the visit are still running in the guest's own scope after the pop (a collector or a loop launched into a scope that the composition outlives the visit with, such as one the app provides). $hint")
      }
      if (after.isNotEmpty()) {
        fail(name, kind.id, sample, rule, "After the pop, with every capability failing, it called: ${after.take(5).joinToString()}${if (after.size > 5) " (and ${after.size - 5} more)" else ""}. $hint")
      }
    }
  }
}

/** What every event of the kind's content did, one line each; and the events the harness could not fire. */
private class EventOutcomes(val lines: List<String>, val notFired: List<String>, val threw: List<String>)

/**
 * Fires each event the bound kind offers, with no arguments, putting the stack back after each. An event with arguments the harness
 * cannot make up is in `notFired`: the caller says so, never skips in silence.
 */
private fun <R : Any, A : R> KindGuest<R, A>.fireAll(): EventOutcomes {
  val stack0 = stack
  val lines = mutableListOf<String>()
  val notFired = mutableListOf<String>()
  val threw = mutableListOf<String>()
  var i = 0
  while (i < tree.kindEventCandidates(bound = true).size && i < 200) {
    val event = tree.kindEventCandidates(bound = true)[i]
    if (event.notFiredBecause != null) {
      notFired += "$event (${event.notFiredBecause})"
    } else {
      when (val r = fire(event)) {
        FireResult.NotAnEvent -> Unit
        FireResult.NeedsArguments -> notFired += "$event (its arguments are of a type other than Boolean, Int, Double or String)"
        is FireResult.Done -> {
          lines += "#$i $event${if (r.args.isEmpty()) "" else " with ${r.args}"}: calls ${r.calls}, stack after ${r.stack}${r.threw?.let { ", $it" }.orEmpty()}"
          r.threw?.let { threw += "$event: $it" }
        }
      }
    }
    restoreStack(stack0)
    runFor(3, 100)
    i++
  }
  return EventOutcomes(lines, notFired, threw)
}

/**
 * I7: a fresh bind to `N` and a bind to `N` after a visit to `M` fold to the same tree, ids aside, both while the data is awaited
 * (capabilities that never answer) and once it has arrived; and each event of the rebound tree does what the same event of the
 * fresh tree does (the calls it makes, the stack it leaves). Fails a kind that keeps M's state under N, or a handler that still acts
 * on M.
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertRebindEquivalent(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertRebindEquivalent"
  kind.requireSamples(name)
  if (kind.samples.size < 2) {
    fail(name, kind.id, kind.samples.first(), "I7: a rebind is checked from one sample to another", "The kind declares one sample: add another.")
  }
  val notFired = linkedSetOf<String>()
  val lateNotRun = linkedSetOf<String>()
  val threw = linkedSetOf<String>()
  runTest {
    for (n in kind.samples) {
      for (m in kind.samples) {
        if (m == n) continue
        // M's visit is always answered (its data is loaded: that is what N must not show); N's own data is awaited or arrives.
        for (mode in listOf(KindCapabilityMode.NeverAnswer, KindCapabilityMode.AnswerAtOnce)) {
          val fresh = guest(kind, fixtures, mode).use(name, kind, n) { g ->
            g.prepare()
            g.bind(n)
            g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
            g.tree.kindDump(bound = true)
          }
          val rebound = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce).use(name, kind, n) { g ->
            g.prepare()
            g.bind(m)
            g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
            g.pop()
            g.log.mode = mode
            g.bind(n)
            g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
            g.tree.kindDump(bound = true)
          }
          if (fresh != rebound) {
            fail(name, kind.id, n, "I7: a kind rebound to $n after a visit to $m draws what a fresh bind to $n draws, whatever it showed before", "With $n's data ${if (mode == KindCapabilityMode.NeverAnswer) "never answered" else "answered at once"} after a visit to $m that was answered, ${firstDifference(fresh, rebound)}. A remember not keyed on the route, or a produceState (which keeps its value when its key changes), shows the previous visit's value until the new one arrives.")
          }
          // A LATE answer: M's request is still out when the kind is rebound to N, and comes back after N is bound (and, in the
          // second run, after N's own answer). Nothing of M may show: the effect that made the request ends with the visit.
          var held = 0
          val late = guest(kind, fixtures, KindCapabilityMode.HoldUntilReleased).use(name, kind, n) { g ->
            g.prepare()
            g.bind(m)
            g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
            held = g.log.heldCount
            g.pop()
            g.log.mode = mode
            g.bind(n)
            // The same frames and the same time as the fresh bind to N (so that an animation is at the same phase in both), the
            // answer coming back in the middle of them.
            g.runFor(VISIT_FRAMES / 2, VISIT_STEP_MILLIS)
            g.log.releaseHeld()
            g.runFor(VISIT_FRAMES - VISIT_FRAMES / 2, VISIT_STEP_MILLIS)
            g.tree.kindDump(bound = true)
          }
          if (held == 0 && kind.dataArrives != KeliverNavDataArrives.Arguments) {
            lateNotRun += "$m -> $n"
          }
          if (held > 0 && late.isEmpty() && fresh.isNotEmpty()) {
            fail(name, kind.id, n, "I6: a visit left while its request is still out leaves nothing running, so the entry is parked and the next tap binds it", "After the visit to $m (its request not yet answered) the entry was not parked but disposed, so the rebind to $n composed nothing prepared: something of the visit still runs after the pop (a loop that is not keyed on the route, such as an animation that runs for as long as the data is awaited). Key it on the route, so that the park ends it.")
          }
          if (held > 0 && fresh != late) {
            fail(name, kind.id, n, "I7: an answer to the visit to $m that arrives after the kind was rebound to $n shows nothing of $m", "$m's $held request(s) still out were answered after the rebind, with $n's data ${if (mode == KindCapabilityMode.NeverAnswer) "never answered" else "answered at once"}: ${firstDifference(fresh, late)}. A request launched into a scope that outlives the visit (the application's, or one remembered without the route as its key) writes into state the next visit reads; launch it in a LaunchedEffect keyed on the route, which the park cancels.")
          }
        }
        // The events: handlers reach the tree only as present or absent, so fire them (data answered, as a user taps).
        val fresh = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce).use(name, kind, n) { g ->
          g.prepare()
          g.bind(n)
          g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
          g.fireAll()
        }
        val rebound = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce).use(name, kind, n) { g ->
          g.prepare()
          g.bind(m)
          g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
          g.pop()
          g.bind(n)
          g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
          g.fireAll()
        }
        notFired += fresh.notFired
        notFired += rebound.notFired
        threw += fresh.threw
        threw += rebound.threw
        if (fresh.lines != rebound.lines) {
          val i = fresh.lines.indices.firstOrNull { it >= rebound.lines.size || fresh.lines[it] != rebound.lines[it] } ?: fresh.lines.size
          fail(name, kind.id, n, "I7: each event of a kind rebound to $n after a visit to $m does what the same event of a fresh bind to $n does", "A fresh bind: ${fresh.lines.getOrNull(i) ?: "(no such event)"}. After the visit to $m: ${rebound.lines.getOrNull(i) ?: "(no such event)"}. A handler remembered without the route as its key still acts on $m.${notFiredNote(notFired)}")
        }
      }
    }
  }
  if (lateNotRun.isNotEmpty()) {
    println("$name: kind '${kind.id}': the late-answer check did not run for ${lateNotRun.joinToString()}: no request was still out after the visit's ${VISIT_FRAMES * VISIT_STEP_MILLIS} ms of virtual time (a kind that declares ${kind.dataArrives} makes one; one that starts after a longer delay is not seen).")
  }
  if (threw.isNotEmpty()) println("$name: kind '${kind.id}': the app's own handler threw when fired, the same in both runs (so it passes; listed so that it is seen): ${threw.joinToString()}.")
  if (notFired.isNotEmpty()) println("$name: kind '${kind.id}': events not fired (the harness cannot make up their arguments): ${notFired.joinToString()}.")
}

private fun notFiredNote(notFired: Set<String>): String =
  if (notFired.isEmpty()) "" else " Events not fired (the harness cannot make up their arguments): ${notFired.joinToString()}."

/** What the fixtures say the route and the data of [kind]'s samples put on screen: the strings a shell must not hold. */
private fun <R : Any, A : R> KindFixtures<R, A>.itemStrings(kind: KeliverNavKind<R, A>): List<Pair<A, String>> =
  kind.samples.flatMap { s -> (routeStrings(s) + dataStrings(s)).map { s to it } }

/** O8: an empty shell passes every shell check without testing anything. */
private fun <R : Any, A : R> failIfShellEmpty(assertion: String, kind: KeliverNavKind<R, A>, shell: List<GuestNode>) {
  if (shell.isEmpty()) {
    fail(assertion, kind.id, null, "M7: a revealable kind's shell draws its loading look", "The shell is empty (the kind draws nothing without a route): nothing was tested. Draw the loading look in `content(null)`, or declare the kind not revealable.")
  }
}

/**
 * M7: the shell holds nothing of an item: after a visit to each sample (and the park) it is the fresh shell, and neither holds a
 * string the samples' route or data puts on screen. (That no frame ever shows item 7 under item 8's tap is I14's host test, not this one.)
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertShellHasNoData(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertShellHasNoData"
  if (!kind.revealable) return
  kind.requireSamples(name)
  val strings = fixtures.itemStrings(kind)
  if (strings.isEmpty()) {
    fail(name, kind.id, kind.samples.first(), "M7: the shell holds no item's data, checked against the strings the fixtures name", "The fixtures' routeStrings and dataStrings are empty for every sample: name the strings the route and the data put on screen. Nothing was tested.")
  }
  runTest {
    val g = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce)
    g.use(name, kind, null) {
      g.prepare()
      failIfShellEmpty(name, kind, g.tree.kindContent(bound = false))
      val fresh = g.tree.kindDump(bound = false)
      val freshStrings = g.tree.kindStrings(bound = false)
      for ((sample, s) in strings) {
        if (freshStrings.any { it.contains(s) }) fail(name, kind.id, sample, "M7: the shell holds no item's data", "The fresh shell already holds «$s».")
      }
      for (sample in kind.samples) {
        g.bind(sample)
        g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
        g.pop()
        g.settle()
        val after = g.tree.kindDump(bound = false)
        val afterStrings = g.tree.kindStrings(bound = false)
        for ((owner, s) in strings) {
          if (afterStrings.any { it.contains(s) }) {
            fail(name, kind.id, sample, "M7: after a visit and the park the shell holds nothing of the item", "The shell after the visit holds «$s» (a string of $owner). A shell that keeps item 7's title shows it to the next tap.")
          }
        }
        if (after != fresh) {
          fail(name, kind.id, sample, "M7: after a visit and the park the shell is the fresh shell", firstDifference(fresh, after))
        }
      }
    }
  }
}

/** One sample's bound loading look: at the shell's age, after more frames at that same time, and after time has passed. */
private class Look(val sample: Any?, val now: List<GuestNode>, val again: List<GuestNode>, val later: List<GuestNode>)

/**
 * M7: the shell is the loading UI. Each sample route bound against capabilities whose loads never complete folds to the shell's tree,
 * except at the nodes the arguments feed (those that differ between this sample's bound tree and ANY other's). **Animated values are
 * compared:** the guest's frame clock is virtual time, so the bound kind and the shell are at the same phase when both are as old as
 * the prepare (an animation of time starts at its first frame). The one exemption left is a value that changes with FRAMES while
 * no time passes (a counter of frames, which is not an animation of time); it is printed, so it never hides.
 *
 * **What this covers:** the shell's FIRST phase only. The prepared shell's effects are held, so it never moves off the phase of its
 * first frame, and the comparison is of the bound kind at that phase. Two infinite animations of different periods therefore give
 * no false red, and an animation that differs only LATER in its cycle is not compared.
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertShellIsLoadingUi(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertShellIsLoadingUi"
  if (!kind.revealable) return
  kind.requireSamples(name)
  runTest {
    val shell = guest(kind, fixtures, KindCapabilityMode.NeverAnswer).use(name, kind, null) { g ->
      g.prepare()
      g.settle() // the frames a bind takes, so that the shell has seen as many as the bound kind below
      g.tree.kindContent(bound = false)
    }
    failIfShellEmpty(name, kind, shell)
    // Each sample's bound tree at the AGE of the shell's (no virtual time has passed since the prepare: the frame clock is virtual time,
    // so an animation that is a function of time is at the same phase in both), then after more frames at the same time (what
    // changes now is counted in FRAMES: it cannot be put at the shell's phase), then after time has passed (the structure must hold).
    val bound = kind.samples.map { sample ->
      guest(kind, fixtures, KindCapabilityMode.NeverAnswer).use(name, kind, sample) { g ->
        g.prepare()
        g.bind(sample)
        val now = g.tree.kindContent(bound = true)
        g.settle()
        val again = g.tree.kindContent(bound = true)
        g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
        Look(sample, now, again, g.tree.kindContent(bound = true))
      }
    }
    val firstSample = bound.first().sample
    val first = bound.first().now
    for (look in bound.drop(1)) {
      if (look.now.size != first.size) fail(name, kind.id, look.sample, "M7: the shell is the loading UI, whatever the route", "Bound to ${look.sample} the kind draws ${look.now.size} roots, bound to $firstSample ${first.size}.")
    }
    for ((index, look) in bound.withIndex()) {
      val sample = look.sample
      val tree = look.now
      if (tree.size != shell.size || look.again.size != tree.size || look.later.size != tree.size) {
        fail(name, kind.id, sample, "M7: a revealable kind's shell is its loading UI", "The shell draws ${shell.size} roots; bound with loads that never complete, the kind draws ${tree.size}.")
      }
      for (i in tree.indices) {
        // The nodes the arguments feed: what differs between this sample's tree and any other's, the loads being equally pending.
        val fed = mutableSetOf<Pair<String, Int>>()
        for ((j, other) in bound.withIndex()) {
          if (j == index) continue
          fed += tree[i].differences(other.now[i]) ?: fail(name, kind.id, sample, "M7: the shell is the loading UI, whatever the route", "The structure of the loading state depends on the route.")
        }
        tree[i].differences(look.later[i]) ?: fail(name, kind.id, sample, "M7: the loading look keeps its structure while nothing loads", "The structure of the loading state changes by itself.")
        // The one exemption left: a value that changes with frames while no time passes (a counter of frames, not an animation of
        // time) cannot be at the shell's phase, which has not run an effect. It is printed, so it never hides.
        val counted = tree[i].differences(look.again[i]) ?: fail(name, kind.id, sample, "M7: the loading look keeps its structure while nothing loads", "The structure of the loading state changes by itself.")
        if (counted.isNotEmpty()) println("$name: kind '${kind.id}', $sample: ${counted.size} value(s) of the loading look change with each FRAME at the same virtual time (a count of frames, not an animation of time) and are exempted from the comparison: ${counted.take(3).joinToString()}.")
        val mask = fed + counted
        val a = shell[i].dump(mask = mask)
        val b = tree[i].dump(mask = mask)
        if (a != b) {
          val unexplained = shell[i].differences(tree[i])?.filter { it !in mask }.orEmpty()
          val note = if (unexplained.isEmpty()) "" else ". The bound kind differs from the shell at ${unexplained.size} place(s) that the samples do not explain: every sample draws the same there, so the samples do not tell the argument that feeds it apart (if one does, declare samples whose arguments differ in it)"
          fail(name, kind.id, sample, "M7: a revealable kind's shell is its loading UI: the same tree, texts the arguments feed aside", firstDifference(a, b) + note)
        }
      }
    }
  }
}

/**
 * Decision 7: the kind's declared `dataArrives` is what it does. Each sample route bound (the calls counted from the bind, not
 * the prepare) against capabilities that never answer: a `Fetch` kind makes at least one network call and draws none of the sample's
 * fetched data until it is answered (and does once it is); an `Arguments` kind draws what its route carries with every capability
 * failing; a `Cache` kind calls only storage (which answers; anything else never does) and draws the cached data.
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertDataArrival(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertDataArrival"
  kind.requireSamples(name)
  runTest {
    for (sample in kind.samples) {
      val declared = kind.dataArrives
      val data = fixtures.dataStrings(sample)
      val route = fixtures.routeStrings(sample)
      // Arguments: the route carries the data, so what it puts on screen counts; Fetch and Cache: only what is fetched or cached.
      val strings = if (declared == KeliverNavDataArrives.Arguments) route + data else data
      if (strings.isEmpty()) {
        fail(name, kind.id, sample, "decision 7: the declared dataArrives is checked against the data the fixtures name", "The fixtures' ${if (declared == KeliverNavDataArrives.Arguments) "routeStrings and dataStrings are" else "dataStrings are"} empty for this sample: name the strings its ${if (declared == KeliverNavDataArrives.Arguments) "route" else "data"} puts on screen. Nothing was tested.")
      }
      val mode = when (declared) {
        KeliverNavDataArrives.Arguments -> KindCapabilityMode.FailOnAnyCall
        KeliverNavDataArrives.Cache -> KindCapabilityMode.AnswerStorageOnly
        else -> KindCapabilityMode.NeverAnswer
      }
      val g = guest(kind, fixtures, mode)
      var calls: List<KindCall> = emptyList()
      var drawn: List<String> = emptyList()
      g.use(name, kind, sample) {
        g.prepare()
        val mark = g.log.calls.size
        g.bind(sample)
        g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
        calls = g.log.calls.drop(mark)
        drawn = g.tree.kindStrings(bound = true)
      }
      val missing = strings.filter { s -> drawn.none { it.contains(s) } }
      val early = strings.filter { s -> drawn.any { it.contains(s) } }
      when (declared) {
        KeliverNavDataArrives.Arguments -> if (missing.isNotEmpty()) {
          fail(name, kind.id, sample, "decision 7: dataArrives = Arguments means the route carries everything the screen shows", "With every capability failing, the kind does not draw ${missing.joinToString { "«$it»" }}${if (calls.isNotEmpty()) " (it called ${calls.joinToString()})" else ""}. Declare Fetch or Cache, or put the data in the route.")
        }
        KeliverNavDataArrives.Fetch -> {
          if (calls.none { it.channel == KindChannel.Network }) {
            fail(name, kind.id, sample, "decision 7: dataArrives = Fetch means the kind starts a network call after the bind", "No network call was made after the bind (calls: ${calls.ifEmpty { null } ?: "none"}). If the kind does fetch, the app's fakes do not go through KindCallLog; ${hintKindCallLog(declared)}.")
          }
          if (early.isNotEmpty()) {
            fail(name, kind.id, sample, "decision 7: a Fetch kind draws none of the sample's data until the fetch is answered", "It drew ${early.joinToString { "«$it»" }} with a fetch that never answered.")
          }
          val answered = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce)
          var answeredStrings: List<String> = emptyList()
          var answeredCalls: List<KindCall> = emptyList()
          answered.use(name, kind, sample) {
            answered.prepare()
            val mark = answered.log.calls.size
            answered.bind(sample)
            answered.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
            answeredCalls = answered.log.calls.drop(mark)
            answeredStrings = answered.tree.kindStrings(bound = true)
          }
          requireRecorded(name, kind, sample, answeredCalls)
          val absent = strings.filter { s -> answeredStrings.none { it.contains(s) } }
          if (absent.isNotEmpty()) {
            fail(name, kind.id, sample, "decision 7: once the fetch is answered the data is drawn", "Answered at once, the kind does not draw ${absent.joinToString { "«$it»" }}.")
          }
        }
        KeliverNavDataArrives.Cache -> {
          val other = calls.filter { it.channel != KindChannel.Storage }
          if (other.isNotEmpty() || calls.isEmpty()) {
            fail(name, kind.id, sample, "decision 7: dataArrives = Cache means the kind reads only the app's storage", if (calls.isEmpty()) "It made no storage call. If the kind does read storage, the app's fakes do not go through KindCallLog; ${hintKindCallLog(declared)}." else "It also called ${other.joinToString()}.")
          }
          if (missing.isNotEmpty()) {
            fail(name, kind.id, sample, "decision 7: a Cache kind draws the cached data at the bind", "It does not draw ${missing.joinToString { "«$it»" }}.")
          }
        }
      }
    }
  }
}
