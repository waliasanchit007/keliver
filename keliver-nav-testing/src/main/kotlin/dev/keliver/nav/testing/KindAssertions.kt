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

private fun <R : Any, A : R, T> KindGuest<R, A>.use(block: (KindGuest<R, A>) -> T): T = try {
  block(this)
} finally {
  close()
}

/** The first place two dumps differ, a few characters around it. */
private fun firstDifference(a: String, b: String): String {
  val i = a.indices.firstOrNull { it >= b.length || a[it] != b[it] } ?: a.length
  fun around(s: String) = s.substring((i - 60).coerceAtLeast(0), (i + 80).coerceAtMost(s.length))
  return "first difference at character $i: «${around(a)}» against «${around(b)}»"
}

/**
 * I6: the kind's shell, composed Prepared against capabilities that fail on any call, runs frames; nothing may be called.
 * A load, an analytics event or a read marked "seen" in a plain effect body or in the composition itself fails it.
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertInertWhenPrepared(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertInertWhenPrepared"
  kind.requireSamples(name)
  runTest {
    val g = guest(kind, fixtures, KindCapabilityMode.FailOnAnyCall)
    g.use {
      g.prepare()
      g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
    }
    val called = g.log.calls
    if (called.isNotEmpty()) {
      fail(name, kind.id, null, "I6: a prepared screen runs before any tap, so it calls no capability (HTTP, bridge, storage, analytics)", "It called: ${called.joinToString()}. Put the call in a LaunchedEffect keyed on the route (held until the bind), not in the composition or a SideEffect/DisposableEffect body.")
    }
  }
}

/**
 * I6: bind to each sample route, run its effects, pop. After the park no coroutine from the visit is alive and no call is made in
 * the following frames (the capabilities fail, and 30 s of virtual time pass).
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertInertAfterVisit(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertInertAfterVisit"
  kind.requireSamples(name)
  runTest {
    for (sample in kind.samples) {
      val g = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce)
      var after: List<KindCall> = emptyList()
      var before = 0
      var alive = 0
      g.use {
        g.prepare()
        before = g.appJobsAlive
        g.bind(sample)
        g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
        g.pop()
        alive = g.appJobsAlive
        g.log.mode = KindCapabilityMode.FailOnAnyCall
        val mark = g.log.calls.size
        g.runFor(30, 1_000)
        after = g.log.calls.drop(mark)
      }
      val rule = "I6: after the park nothing of the visit is alive: no coroutine, no call"
      val hint = "Launch the visit's work in a LaunchedEffect keyed on the route, not into a scope that outlives it."
      if (alive > before) {
        fail(name, kind.id, sample, rule, "${alive - before} coroutine(s) started during the visit are still running in the application's scope after the pop. $hint")
      }
      if (after.isNotEmpty()) {
        fail(name, kind.id, sample, rule, "After the pop, with every capability failing, it called: ${after.take(5).joinToString()}${if (after.size > 5) " (and ${after.size - 5} more)" else ""}. $hint")
      }
    }
  }
}

/**
 * I7: a fresh bind to `N` and a bind to `N` after a visit to `M` fold to the same tree, ids aside, both while the data is awaited
 * (capabilities that never answer) and once it has arrived. Fails a kind that keeps M's state under N.
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertRebindEquivalent(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertRebindEquivalent"
  kind.requireSamples(name)
  if (kind.samples.size < 2) {
    fail(name, kind.id, kind.samples.first(), "I7: a rebind is checked from one sample to another", "The kind declares one sample: add another.")
  }
  runTest {
    for (n in kind.samples) {
      for (m in kind.samples) {
        if (m == n) continue
        // M's visit is always answered (its data is loaded: that is what N must not show); N's own data is awaited or arrives.
        for (mode in listOf(KindCapabilityMode.NeverAnswer, KindCapabilityMode.AnswerAtOnce)) {
          val fresh = guest(kind, fixtures, mode).use { g ->
            g.prepare()
            g.bind(n)
            g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
            g.tree.kindDump(bound = true)
          }
          val rebound = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce).use { g ->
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
        }
      }
    }
  }
}

private fun <R : Any, A : R> KindFixtures<R, A>.allStrings(kind: KeliverNavKind<R, A>): List<Pair<A, String>> =
  kind.samples.flatMap { s -> dataStrings(s).map { s to it } }

/**
 * M7: the shell holds nothing of an item: after a visit to each sample (and the park) it is the fresh shell, and neither holds a
 * string the samples' data puts on screen. (That no frame ever shows item 7 under item 8's tap is I14's host test, not this one.)
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertShellHasNoData(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertShellHasNoData"
  if (!kind.revealable) return
  kind.requireSamples(name)
  val strings = fixtures.allStrings(kind)
  if (strings.isEmpty()) {
    fail(name, kind.id, kind.samples.first(), "M7: the shell holds no item's data, checked against the strings the fixtures name", "The fixtures' dataStrings are empty for every sample: name the strings the data puts on screen. Nothing was tested.")
  }
  runTest {
    val g = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce)
    g.use {
      g.prepare()
      val fresh = g.tree.kindDump(bound = false)
      for ((sample, s) in strings) {
        if (fresh.contains(s)) fail(name, kind.id, sample, "M7: the shell holds no item's data", "The fresh shell already holds «$s».")
      }
      for (sample in kind.samples) {
        g.bind(sample)
        g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
        g.pop()
        g.settle()
        val after = g.tree.kindDump(bound = false)
        for ((owner, s) in strings) {
          if (after.contains(s)) {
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

/**
 * M7: the shell is the loading UI. Each sample route bound against capabilities whose loads never complete folds to the shell's tree,
 * except at the nodes the arguments feed (those that differ between two samples' bound trees).
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertShellIsLoadingUi(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertShellIsLoadingUi"
  if (!kind.revealable) return
  kind.requireSamples(name)
  runTest {
    val shell = guest(kind, fixtures, KindCapabilityMode.NeverAnswer).use { g ->
      g.prepare()
      g.tree.kindContent(bound = false)
    }
    val bound = kind.samples.map { sample ->
      sample to guest(kind, fixtures, KindCapabilityMode.NeverAnswer).use { g ->
        g.prepare()
        g.bind(sample)
        g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
        g.tree.kindContent(bound = true)
      }
    }
    val (firstSample, first) = bound.first()
    for ((sample, tree) in bound.drop(1)) {
      if (tree.size != first.size) fail(name, kind.id, sample, "M7: the shell is the loading UI, whatever the route", "Bound to $sample the kind draws ${tree.size} roots, bound to $firstSample ${first.size}.")
    }
    for ((sample, tree) in bound) {
      if (tree.size != shell.size) {
        fail(name, kind.id, sample, "M7: a revealable kind's shell is its loading UI", "The shell draws ${shell.size} roots; bound with loads that never complete, the kind draws ${tree.size}.")
      }
      for (i in tree.indices) {
        // The nodes the arguments feed: what differs between this sample's tree and another's, the loads being equally pending.
        val other = bound.first { it.first != sample }.second
        val mask = tree[i].differences(other[i]) ?: fail(name, kind.id, sample, "M7: the shell is the loading UI, whatever the route", "The structure of the loading state depends on the route.")
        val a = shell[i].dump(mask = mask.toSet())
        val b = tree[i].dump(mask = mask.toSet())
        if (a != b) {
          fail(name, kind.id, sample, "M7: a revealable kind's shell is its loading UI: the same tree, texts the arguments feed aside", firstDifference(a, b))
        }
      }
    }
  }
}

/**
 * Decision 7: the kind's declared `dataArrives` is what it does. Each sample route bound against capabilities that never answer:
 * a `Fetch` kind makes at least one `http` call after the bind and draws none of the sample's data until it is answered (and does
 * once it is); an `Arguments` kind draws its data with every capability failing; a `Cache` kind calls only `storage` and draws it.
 */
@ExperimentalKeliverNavKindApi
public fun <R : Any, A : R> assertDataArrival(kind: KeliverNavKind<R, A>, fixtures: KindFixtures<R, A>) {
  val name = "assertDataArrival"
  kind.requireSamples(name)
  runTest {
    for (sample in kind.samples) {
      val strings = fixtures.dataStrings(sample)
      if (strings.isEmpty()) {
        fail(name, kind.id, sample, "decision 7: the declared dataArrives is checked against the data the fixtures name", "The fixtures' dataStrings for this sample are empty: name the strings its data puts on screen. Nothing was tested.")
      }
      val declared = kind.dataArrives
      val mode = if (declared == KeliverNavDataArrives.Arguments) KindCapabilityMode.FailOnAnyCall else KindCapabilityMode.NeverAnswer
      val g = guest(kind, fixtures, mode)
      var calls: List<KindCall> = emptyList()
      var text = ""
      g.use {
        g.prepare()
        g.bind(sample)
        g.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
        calls = g.log.calls
        text = g.tree.kindText(bound = true)
      }
      val missing = strings.filter { !text.contains(it) }
      val early = strings.filter { text.contains(it) }
      when (declared) {
        KeliverNavDataArrives.Arguments -> if (missing.isNotEmpty()) {
          fail(name, kind.id, sample, "decision 7: dataArrives = Arguments means the route carries everything the screen shows", "With every capability failing, the kind does not draw ${missing.joinToString { "«$it»" }}${if (calls.isNotEmpty()) " (it called ${calls.joinToString()})" else ""}. Declare Fetch or Cache, or put the data in the route.")
        }
        KeliverNavDataArrives.Fetch -> {
          if (calls.none { it.channel == "http" }) {
            fail(name, kind.id, sample, "decision 7: dataArrives = Fetch means the kind starts a network call after the bind", "No http call was made after the bind (calls: ${calls.ifEmpty { null } ?: "none"}).")
          }
          if (early.isNotEmpty()) {
            fail(name, kind.id, sample, "decision 7: a Fetch kind draws none of the sample's data until the fetch is answered", "It drew ${early.joinToString { "«$it»" }} with a fetch that never answered.")
          }
          val answered = guest(kind, fixtures, KindCapabilityMode.AnswerAtOnce)
          var answeredText = ""
          answered.use {
            answered.prepare()
            answered.bind(sample)
            answered.runFor(VISIT_FRAMES, VISIT_STEP_MILLIS)
            answeredText = answered.tree.kindText(bound = true)
          }
          val absent = strings.filter { !answeredText.contains(it) }
          if (absent.isNotEmpty()) {
            fail(name, kind.id, sample, "decision 7: once the fetch is answered the data is drawn", "Answered at once, the kind does not draw ${absent.joinToString { "«$it»" }}.")
          }
        }
        KeliverNavDataArrives.Cache -> {
          val other = calls.filter { it.channel != "storage" }
          if (other.isNotEmpty() || calls.isEmpty()) {
            fail(name, kind.id, sample, "decision 7: dataArrives = Cache means the kind reads only the app's storage", if (calls.isEmpty()) "It made no storage call." else "It also called ${other.joinToString()}.")
          }
          if (missing.isNotEmpty()) {
            fail(name, kind.id, sample, "decision 7: a Cache kind draws the cached data at the bind", "It does not draw ${missing.joinToString { "«$it»" }}.")
          }
        }
      }
    }
  }
}
