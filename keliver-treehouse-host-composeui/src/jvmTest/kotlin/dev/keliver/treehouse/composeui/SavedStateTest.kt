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
@file:OptIn(
  ExperimentalTestApi::class,
  ExperimentalKeliverBackApi::class,
  KeliverGuestStateApi::class,
  dev.keliver.RedwoodCodegenApi::class,
  dev.keliver.treehouse.KeliverFrameFoldApi::class,
)

package dev.keliver.treehouse.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.cash.zipline.Zipline
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.protocol.Change
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.guest.GuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolMismatchHandler
import dev.keliver.protocol.guest.ProtocolWidgetSystemFactory
import dev.keliver.treehouse.AppLifecycle
import dev.keliver.treehouse.CancellableService
import dev.keliver.treehouse.Content
import dev.keliver.treehouse.GuestBundle
import dev.keliver.treehouse.KeliverGuestStateApi
import dev.keliver.treehouse.OnBackPressedCallbackService
import dev.keliver.treehouse.RunningGuest
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseContentSource
import dev.keliver.treehouse.TreehouseDispatchers
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.TreehouseView
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import dev.keliver.widget.compose.ComposeWidgetChildren
import hosttemplate.KeliverCachedFrames
import hosttemplate.KeliverSwapContent
import hosttemplate.KeliverTreehouseContent
import javax.swing.SwingUtilities
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.plus
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json

/**
 * What a screen saves (`rememberSaveable`) survives what Android does to the content's activity: the composition is thrown away and made
 * again (a rotation), in another process too (a process death), with what the activity's saved state holds and nothing else.
 *
 * The guest is a real one (`TreehouseUi.asZiplineTreehouseUi`), on the JVM; only Zipline's hop between it and the host is left out.
 */
class SavedStateTest {
  /** The activity: its saved state is all that a recreation keeps. */
  private class Activity {
    var saved by mutableStateOf(registry(null))

    fun recreate() {
      saved = registry(saved.performSave())
    }

    /** Opened, not brought back. */
    fun open() {
      saved = registry(null)
    }

    // What Android's own registry takes from us must be Serializable (a Bundle's rule).
    private fun registry(restored: Map<String, List<Any?>>?) = SaveableStateRegistry(restored) { it is java.io.Serializable }
  }

  private val activity = Activity()
  private var session: String? = "ada"
  private var personChanges = 0
  private val source = TreehouseContentSource<FakeAppService> { error("the fake content makes its own UI") }

  private fun ComposeUiTest.show(
    app: () -> GuestApp,
    backEnabled: () -> Boolean = { true },
    around: @Composable (@Composable () -> Unit) -> Unit = { it() },
  ) {
    setContent {
      around {
        key(activity.saved) {
          CompositionLocalProvider(
            LocalSaveableStateRegistry provides activity.saved,
            LocalGuestStateOwner provides { GuestStateOwner(mapOf("session" to session, "route" to null), personChanges) },
          ) {
            // As the host templates have it: `key(app)` hashes by identity, so nothing under it finds its own key in another process.
            val shown = app()
            key(shown) { TreehouseContent(shown, NoWidgets, source, backEnabled()) }
          }
        }
      }
    }
    waitForIdle()
  }

  private fun ComposeUiTest.recreate() {
    runOnIdle { activity.recreate() }
    waitForIdle()
  }

  @Test
  fun whatAScreenSavesSurvivesARotation() = runComposeUiTest {
    val app = GuestApp()
    show({ app })
    app.screen.typed.value = "12 High Street"
    app.screen.date.longValue = 1_766_534_400_000L

    recreate()

    assertEquals(2, app.screens.size, "the content was made again")
    assertEquals("12 High Street", app.screen.typed.value)
    assertEquals(1_766_534_400_000L, app.screen.date.longValue)
    assertEquals(emptyList(), app.reports)
  }

  @Test
  fun andAProcessDeathWhereTheAppAndItsCodeAreNewObjects() = runComposeUiTest {
    var app by mutableStateOf(GuestApp())
    show({ app })
    app.screen.typed.value = "12 High Street"

    val next = GuestApp(codeLoaded = false)
    runOnIdle {
      activity.recreate()
      app = next
    }
    waitForIdle()
    // Killed again while its code was still loading: what was saved is still there.
    recreate()
    runOnIdle { next.loadCode() }

    assertEquals("12 High Street", next.screen.typed.value)
    recreate()
    assertEquals("12 High Street", next.screen.typed.value, "and the next rotation keeps it")
  }

  @Test
  fun anotherPersonAnotherReleaseAndAnotherBuildStartClean() = runComposeUiTest {
    var app by mutableStateOf(GuestApp())
    show({ app })
    fun returnsAs(next: GuestApp): GuestApp {
      app.screen.typed.value = "Ada's address"
      runOnIdle {
        activity.recreate()
        app = next
      }
      waitForIdle()
      return next
    }

    val otherRelease = returnsAs(GuestApp(GuestBundle("8", "digest")))
    assertEquals("", otherRelease.screen.typed.value)
    assertContains(otherRelease.reports.single(), "sequence 7, and this one's is 8")

    val otherBuild = returnsAs(GuestApp(GuestBundle("8", "another digest")))
    assertEquals("", otherBuild.screen.typed.value)
    assertContains(otherBuild.reports.single(), "another build")

    otherBuild.screen.typed.value = "Ada's address"
    val saved = activity.saved
    runOnIdle { activity.recreate() }
    session = "grace" // Before the content composes again: signed out and in as somebody else.
    waitForIdle()
    assertTrue(saved !== activity.saved)
    assertEquals("", otherBuild.screen.typed.value)
    assertEquals("not restored: it belongs to another session", otherBuild.reports.last())
    assertFalse(otherBuild.reports.any { "ada" in it || "grace" in it }, "no report names a person")
  }

  /** Somebody else signs in while the guest runs: what it holds is the first person's, whoever is signed in when it is saved. */
  @Test
  fun aPersonReplacedUnderARunningGuestLeavesNothingToTheNextOne() = runComposeUiTest {
    val app = GuestApp()
    show({ app })
    app.screen.typed.value = "Ada's address"
    session = "grace"
    personChanges++

    recreate()

    assertEquals("", app.screen.typed.value)
    assertContains(app.reports.single(), "not saved: the person signed in was replaced")
    // The guest that started for the new person saves again.
    app.screen.typed.value = "Grace's address"
    recreate()
    assertEquals("Grace's address", app.screen.typed.value)
  }

  /** The text in a host's text field is a person's too. Only the guest's state, which says whose it is, goes into the activity's. */
  @Test
  fun aHostWidgetPutsNothingOfItsOwnIntoTheActivity() = runComposeUiTest {
    val app = GuestApp()
    show({ app })
    app.field.typed.value = "Ada's address"
    assertEquals(setOf("dev.keliver.guestState"), activity.saved.performSave().keys)
    recreate()
    recreate()
    assertEquals(setOf("dev.keliver.guestState"), activity.saved.performSave().keys)
  }

  /** Two screens in one activity find their own state by their place in the app, whichever is composed first in the new process. */
  @Test
  fun contentsWithAKeyFindTheirOwnState() = runComposeUiTest {
    val apps = mapOf("list" to GuestApp(), "detail" to GuestApp())
    var order by mutableStateOf(listOf("list", "detail"))
    setContent {
      key(activity.saved) {
        CompositionLocalProvider(LocalSaveableStateRegistry provides activity.saved) {
          for (place in order) {
            key(place) {
              CompositionLocalProvider(LocalGuestStateKey provides place) { TreehouseContent(apps.getValue(place), NoWidgets, source) }
            }
          }
        }
      }
    }
    waitForIdle()
    for ((place, app) in apps) app.screen.typed.value = "typed in the $place"
    runOnIdle {
      activity.recreate()
      order = order.reversed()
    }
    waitForIdle()
    for ((place, app) in apps) assertEquals("typed in the $place", app.screen.typed.value)
  }

  /** The app loaded beneath the one on show, before an update swap: the saved state is the shown one's. */
  @Test
  fun hiddenContentNeitherTakesNorSaves() = runComposeUiTest {
    val hidden = GuestApp()
    show({ hidden }, backEnabled = { false })
    hidden.screen.typed.value = "not on show"
    recreate()
    assertEquals("", hidden.screen.typed.value)
  }

  /** After an update swap the newer content is the one on show, and saves from then on. */
  @Test
  fun contentThatIsShownLaterSavesFromThenOn() = runComposeUiTest {
    val app = GuestApp()
    var shown by mutableStateOf(false)
    show({ app }, backEnabled = { shown })
    runOnIdle { shown = true }
    waitForIdle()
    app.screen.typed.value = "typed after the swap"
    recreate()
    assertEquals("typed after the swap", app.screen.typed.value)
  }

  /** Newer code replaces the running one (a hot reload): it starts clean, as today, and nothing old comes back at the next rotation. */
  @Test
  fun codeThatStartsAgainStartsCleanAndSavesItsOwn() = runComposeUiTest {
    val app = GuestApp()
    show({ app })
    app.screen.typed.value = "old"
    recreate()
    assertEquals("old", app.screen.typed.value)
    runOnIdle { app.loadCode() }
    assertEquals("", app.screen.typed.value)
    app.screen.typed.value = "new"
    recreate()
    assertEquals("new", app.screen.typed.value)
  }

  @Test
  fun aCrashedGuestSavesNothingAndIsNotAsked() = runComposeUiTest {
    val app = GuestApp()
    show({ app })
    app.screen.typed.value = "on its way out"
    runOnIdle { app.crash() }
    recreate()
    assertEquals("", app.screen.typed.value)
  }

  /** The host templates' own content (KeliverLine.kt): the person is the one `session(id)` named, and a deep link's route is its own. */
  @Test
  fun theHostTemplatesKeepItForOnePersonAndOneRoute() = runComposeUiTest {
    KeliverCachedFrames.uninstall() // As a new process.
    try {
      KeliverCachedFrames.session("ada")
      val app = GuestApp()
      var route by mutableStateOf<String?>("item/7")
      setContent {
        key(activity.saved) {
          CompositionLocalProvider(LocalSaveableStateRegistry provides activity.saved) {
            KeliverTreehouseContent(app, NoWidgets, source, Modifier, EmptyDynamicContentWidgetFactory, backEnabled = true, route = route)
          }
        }
      }
      waitForIdle()
      app.screen.typed.value = "Ada's comment"
      recreate()
      assertEquals("Ada's comment", app.screen.typed.value)

      runOnIdle {
        activity.recreate()
        route = "item/8"
      }
      waitForIdle()
      assertEquals("", app.screen.typed.value)
      assertEquals("not restored: it belongs to another route", app.reports.last())

      app.screen.typed.value = "Ada's other comment"
      runOnIdle {
        activity.recreate()
        KeliverCachedFrames.session(null)
      }
      waitForIdle()
      assertEquals("", app.screen.typed.value)
      assertEquals("not restored: it belongs to another session", app.reports.last())

      // A first sign-in replaces nobody: what was typed before it stays.
      app.screen.typed.value = "typed before signing in"
      KeliverCachedFrames.session("ada")
      recreate()
      assertEquals("typed before signing in", app.screen.typed.value)

      // Under the running guest, before the recreation: another person, or the same one again. The guest may hold either's.
      for (next in listOf(listOf("grace"), listOf(null, "grace"), listOf("ada", "grace"))) {
        app.screen.typed.value = "somebody's comment"
        next.forEach { KeliverCachedFrames.session(it) }
        recreate()
        assertEquals("", app.screen.typed.value, "after $next")
        assertContains(app.reports.last(), "was replaced")
      }
    } finally {
      KeliverCachedFrames.uninstall()
    }
  }

  /**
   * The table of docs/DEVICE_HOST.md, "Whose state it is": the orders of the host's `start()`, `session(…)` (an id, or `null` for signed out),
   * a recreation of the activity and a process death (`kill`), and whether what was typed last is on the screen after the last of them.
   */
  @Test
  fun whoSeesWhatWasTyped() = runComposeUiTest {
    var app by mutableStateOf<GuestApp?>(null)
    setContent {
      val running = app
      if (running != null) {
        key(activity.saved, running) {
          CompositionLocalProvider(LocalSaveableStateRegistry provides activity.saved) {
            KeliverTreehouseContent(running, NoWidgets, source, Modifier, EmptyDynamicContentWidgetFactory, backEnabled = true, route = null)
          }
        }
      }
    }
    fun after(order: String): String {
      runOnIdle {
        app = null
        activity.open()
        KeliverCachedFrames.uninstall() // As a new process.
      }
      for (step in order.split(' ')) {
        when (step) {
          "start" -> runOnIdle {
            KeliverCachedFrames.beginStart()
            app = GuestApp()
          }

          "type" -> app!!.screen.typed.value = "typed"

          "recreate" -> recreate()

          "kill" -> runOnIdle {
            activity.recreate()
            app = null
            KeliverCachedFrames.uninstall()
          }

          "null" -> KeliverCachedFrames.session(null)

          else -> KeliverCachedFrames.session(step)
        }
        waitForIdle()
      }
      return app!!.screen.typed.value
    }
    try {
      val seen = listOf(
        // The host is told before each start, as the docs ask.
        "A start type recreate",
        "A start type kill A start",
        "null start type A recreate",
        "null start type A kill A start",
        "A start null B recreate type recreate",
        // An app that never tells it has one owner.
        "start type recreate",
        "start type kill start",
        // A host told late: the next content saves as usual.
        "start A recreate type recreate",
        // Already on the screen when the person changes: the app's to clear, as every live screen is.
        "A start type recreate B",
        "start type kill start B",
      )
      val clean = listOf(
        "A start type kill B start",
        "A start type kill null start",
        "A start type kill start",
        "A start type B recreate",
        "A start type null recreate",
        "A start type null B recreate",
        "A start type null A recreate",
        "A start type null kill B start",
        "A start type recreate B recreate",
        "null start type A B recreate",
        // The first call comes under a running guest, whose person nobody named.
        "start type A recreate",
        "start type null recreate",
        "start type null B recreate",
        "start type null B kill B start",
        "start type B kill B start",
        "start type recreate null B recreate",
        "start type kill B start",
        "start type kill start B recreate",
        "start type kill start null B kill B start",
      )
      assertEquals(emptyList(), seen.filter { after(it) != "typed" }, "these lost it")
      assertEquals(emptyList(), clean.filter { after(it) != "" }, "these showed it")
    } finally {
      KeliverCachedFrames.uninstall()
    }
  }

  /** The host templates' screen in an update swap (KeliverLine.kt): [front] is on show, [back] is composed beneath it, hidden. */
  private inner class Swap(test: ComposeUiTest, first: GuestApp) {
    var front by mutableStateOf(first)
    var back by mutableStateOf<GuestApp?>(null)

    init {
      test.setContent {
        key(activity.saved) {
          CompositionLocalProvider(LocalSaveableStateRegistry provides activity.saved) {
            KeliverSwapContent(front, back) { app, hidden ->
              KeliverTreehouseContent(
                app,
                NoWidgets,
                source,
                Modifier,
                EmptyDynamicContentWidgetFactory,
                backEnabled = !hidden,
                route = null,
                stateKey = "screen",
              )
            }
          }
        }
      }
      test.waitForIdle()
    }
  }

  private fun release(sequence: String) = GuestApp(GuestBundle(sequence, "digest $sequence"))

  /** Two releases exist while an update swaps in. What the activity saves is the one's on show, and only that release gets it back. */
  @Test
  fun duringAnUpdateSwapTheStateSavedIsTheShownReleases() = runComposeUiTest {
    KeliverCachedFrames.uninstall() // As a new process.
    val swap = Swap(this, release("7"))
    runOnIdle { swap.back = release("8") }
    waitForIdle()
    swap.front.screen.typed.value = "typed in 7"
    swap.back!!.screen.typed.value = "never seen"
    assertEquals(1, activity.saved.performSave().getValue("dev.keliver.guestState/screen").size)

    recreate()
    assertEquals("typed in 7", swap.front.screen.typed.value)
    assertEquals("", swap.back!!.screen.typed.value)

    // Killed in the middle of the swap: the next process begins the same one, or starts from release 8.
    runOnIdle {
      activity.recreate()
      swap.front = release("7")
      swap.back = release("8")
    }
    waitForIdle()
    assertEquals("typed in 7", swap.front.screen.typed.value)
    assertEquals("", swap.back!!.screen.typed.value)
    assertEquals(emptyList(), swap.front.reports + swap.back!!.reports)
    runOnIdle {
      activity.recreate()
      swap.front = release("8")
      swap.back = null
    }
    waitForIdle()
    assertEquals("", swap.front.screen.typed.value)
    assertContains(swap.front.reports.single(), "sequence 7, and this one's is 8")

    // The swap: from here on the state is release 9's.
    val next = release("9")
    runOnIdle { swap.back = next }
    waitForIdle()
    runOnIdle {
      swap.front = next
      swap.back = null
    }
    waitForIdle()
    assertEquals(1, next.screens.size, "the swap restarts nothing")
    next.screen.typed.value = "typed in 9"
    recreate()
    assertEquals("typed in 9", next.screen.typed.value)
    assertEquals(emptyList(), next.reports)
  }

  /** A release that began loading for one person and is shown to the next one holds the first one's data: nothing of it is saved. */
  @Test
  fun aPersonReplacedDuringAnUpdateSwapLeavesNothingInTheNewRelease() = runComposeUiTest {
    KeliverCachedFrames.uninstall() // As a new process.
    try {
      KeliverCachedFrames.session("ada")
      val swap = Swap(this, release("7"))
      fun swapIn(next: GuestApp, whileItIsHidden: () -> Unit = {}): GuestApp {
        runOnIdle { swap.back = next }
        waitForIdle()
        whileItIsHidden()
        runOnIdle {
          swap.front = next
          swap.back = null
        }
        waitForIdle()
        next.screen.typed.value = "typed"
        recreate()
        return next
      }

      val startedForAda = swapIn(release("8")) { KeliverCachedFrames.session("grace") }
      assertEquals("", startedForAda.screen.typed.value)
      assertContains(startedForAda.reports.single(), "was replaced")

      val startedForGrace = swapIn(release("9"))
      assertEquals("typed", startedForGrace.screen.typed.value)
      assertEquals(emptyList(), startedForGrace.reports)
    } finally {
      KeliverCachedFrames.uninstall()
    }
  }

  private class Basket(val size: Int)

  /** The developer reads of a class of the app's own without a Saver as the screen first composes, not when a user has lost the basket. */
  @Test
  fun aTypeThatCannotBeSavedIsReportedAtTheFirstComposition() {
    val screen = object : TreehouseUi {
      @Composable
      override fun Show() {
        rememberSaveable { mutableStateOf(Basket(1)) }
        rememberSaveable { mutableStateOf(Basket(2)) }
        rememberSaveable { mutableStateOf("can be saved") }
      }
    }
    val log = java.io.ByteArrayOutputStream()
    val out = System.out
    System.setOut(java.io.PrintStream(log, true, "UTF-8"))
    try {
      // Closed: a guest that stays watches every write of every later test in this process.
      SwingUtilities.invokeAndWait {
        val ui = screen.asZiplineTreehouseUi(lifecycle())
        ui.start(GuestHost(MutableStateFlow(UiConfiguration()), null))
        ui.close()
      }
    } finally {
      System.setOut(out)
    }
    val reports = log.toString("UTF-8").lines().filter { it.startsWith("Keliver: ") }
    assertContains(reports.single(), "holds Basket")
    assertContains(reports.single(), "Basket(…)")
  }

  @Test
  fun theHostIsToldWhetherTheScreenWasBroughtBack() = runComposeUiTest {
    val seen = mutableListOf<Boolean>()
    setContent {
      key(activity.saved) {
        CompositionLocalProvider(LocalSaveableStateRegistry provides activity.saved) { seen += rememberBroughtBack() }
      }
    }
    waitForIdle()
    recreate()
    recreate()
    assertEquals(listOf(false, true, true), seen)
  }

  // The keeper alone, for what a content cannot be made to do.

  private val bundle = GuestBundle("7", "digest")

  /** Gives its [answers] one after the other; [requests] counts how often it was asked. */
  private class Asked(override val bundle: GuestBundle?, private vararg val answers: Deferred<StateSnapshot?>) : RunningGuest {
    override var started = true
    var requests = 0
    val reports = mutableListOf<String>()

    override fun requestSnapshot() = answers[requests++]

    override fun stateNotSaved(reason: String) {
      reports += reason
    }

    override fun stateNotRestored(reason: String) {
      reports += reason
    }
  }

  private fun answer(text: String, vararg notSaved: String) = CompletableDeferred<StateSnapshot?>(StateSnapshot(text, notSaved.toList()))

  /** How long the main thread was ready to wait, each time it had to; a guest that is waited for takes [answersAfter]. */
  private val waits = mutableListOf<Duration>()
  private var answersAfter = Duration.INFINITE
  private val time = TestTimeSource()
  private val saves = GuestSaves(time) { job, limit ->
    if (!job.isCompleted) {
      waits += limit
      time += minOf(limit, answersAfter)
      if (answersAfter <= limit) (job as CompletableDeferred<StateSnapshot?>).complete(StateSnapshot("in time"))
    }
    job.isCompleted
  }

  /** On show with [guest] running. */
  private fun saver(guest: RunningGuest, saves: GuestSaves = this.saves) =
    GuestStateSaver(null, { GuestStateOwner(emptyMap()) }, saves).also {
      saves.add(it)
      it.guestStarting(guest)
    }

  private fun ByteArray?.text(): String? = this?.decodeToString()?.substringAfterLast('\n')

  @Test
  fun aStateOverTheLimitIsNotSavedAndIsReported() {
    val limit = GuestStateSaver.SIZE_LIMIT_BYTES

    val atLimit = Asked(bundle, answer("x".repeat(limit)))
    assertTrue(saver(atLimit).save()!!.size > limit)
    assertEquals(emptyList(), atLimit.reports)

    // Counted in bytes, not in letters.
    val over = Asked(bundle, answer("हि".repeat(limit / 6 + 1)))
    assertEquals(null, saver(over).save())
    assertContains(over.reports.single(), "over the limit of $limit")
  }

  /** The contents of an activity share one transaction: past the limit the largest go, and the others are kept. */
  @Test
  fun contentsThatAreTooMuchTogetherLoseTheLargestOnes() {
    assertTrue(GuestSaves.ALL_CONTENTS_LIMIT_BYTES <= 512 * 1024 / 2, "half of a one-way Binder transaction is the app's own")
    val guests = listOf(100, 120, 90, 110).map { Asked(bundle, answer("x".repeat(it * 1024))) }
    val savers = guests.map { saver(it) }
    savers.forEach { it.stopping() }

    assertEquals(listOf(true, false, true, false), savers.map { it.save() != null })
    assertContains(guests[1].reports.single(), "over the limit of ${GuestSaves.ALL_CONTENTS_LIMIT_BYTES}")
    assertContains(guests[3].reports.single(), "the largest of them")
    assertEquals(emptyList(), guests[0].reports + guests[2].reports)
  }

  @Test
  fun theGuestIsAskedAsTheScreenPausesAndTheSaveWaitsForNothing() {
    val guest = Asked(bundle, answer("at the pause"), answer("at the stop"))
    val saver = saver(guest)
    saver.pausing()
    assertEquals(1, guest.requests)
    saver.stopping()
    assertEquals("at the stop", saver.save().text())
    assertEquals("at the stop", saver.save().text(), "the platform may save twice")
    assertEquals(2, guest.requests)
    assertEquals(emptyList(), waits)
  }

  /** In the middle of a long frame at the pause, and done with it within the limit. */
  @Test
  fun theSaveWaitsForTheRestOfAnAnswer() {
    answersAfter = 30.milliseconds
    val guest = Asked(bundle, CompletableDeferred())
    val saver = saver(guest)
    saver.pausing()
    saver.stopping()
    assertEquals(emptyList(), waits, "nothing waits before the save")
    assertEquals("in time", saver.save().text())
    assertEquals(1, guest.requests)
  }

  @Test
  fun aGuestThatStaysBusyIsWaitedForNoLongerThanTheLimit() {
    val late = CompletableDeferred<StateSnapshot?>()
    val busy = Asked(bundle, late, answer("the next showing's"))
    val saver = saver(busy)
    saver.pausing()
    saver.stopping()
    assertEquals(null, saver.save())
    assertEquals(null, saver.save(), "and is not waited for again")
    assertEquals(listOf(200.milliseconds), waits)
    assertContains(busy.reports.single(), "did not answer within 200 ms")

    // Its answer comes after the save: no later save takes it.
    assertFalse(late.complete(StateSnapshot("late")))
    saver.showingAgain()
    assertEquals("the next showing's", saver.save().text())
  }

  @Test
  fun aGuestThatIsBusyAtTheSaveKeepsWhatItHeldAtThePause() {
    val busy = Asked(bundle, answer("at the pause"), CompletableDeferred(), CompletableDeferred())
    val saver = saver(busy)
    saver.pausing()
    saver.stopping()
    assertEquals("at the pause", saver.save().text())
    assertContains(busy.reports.single(), "what it held as the app paused is saved instead")

    // Back on show: that answer is another showing's now.
    saver.showingAgain()
    assertEquals(null, saver.save())
  }

  private fun restoredSaver(bytes: ByteArray) = GuestStateSaver(bytes, { GuestStateOwner(emptyMap()) }, saves).also(saves::add)

  private val savedBefore = writeGuestStateHeader(bundle, emptyMap()) + "{}".encodeToByteArray()

  /** Two rotations while a slow phone draws the first frame: the person's text and back stack are still there. */
  @Test
  fun aSaveDuringTheFirstCompositionKeepsWhatWasRestored() {
    val first = restoredSaver(savedBefore)
    assertEquals("{}", first.save().text(), "no guest has been given it")
    val guest = Asked(bundle, answer("its own")).apply { started = false }
    assertEquals("{}", first.guestStarting(guest)?.content)
    time += 1_900.milliseconds
    val saved = first.save()
    assertEquals("{}", saved.text())
    assertEquals("{}", first.save().text(), "saved twice")

    val second = restoredSaver(saved!!)
    val next = Asked(bundle).apply { started = false }
    assertEquals("{}", second.guestStarting(next)?.content)
    time += 1_900.milliseconds
    assertEquals("{}", second.save().text(), "this guest's time is its own")
    assertEquals(emptyList(), guest.reports + next.reports)

    guest.started = true
    assertEquals("its own", first.save().text())
  }

  /** The state may be what keeps the guest busy: saved again, it would do so at every start of the app. */
  @Test
  fun whatAGuestDoesNotFinishComposingWithIsNotSavedAgain() {
    val saver = restoredSaver(savedBefore)
    val guest = Asked(bundle, answer("its own")).apply { started = false }
    saver.guestStarting(guest)
    time += 1_000.milliseconds
    assertEquals("{}", saver.save().text())
    time += 1_100.milliseconds
    assertEquals(null, saver.save())
    assertContains(guest.reports.single(), "first composition")
    assertEquals(null, saver.save())

    guest.started = true
    assertEquals("its own", saver.save().text())
  }

  @Test
  fun anAnswerIsDroppedWhenTheScreenResumes() {
    val guest = Asked(bundle, answer("before the dialog"), answer("after it"))
    val saver = saver(guest)
    saver.pausing()
    saver.showingAgain()
    assertEquals("after it", saver.save().text())
  }

  @Test
  fun allContentsShareOneWait() {
    answersAfter = 150.milliseconds
    val guests = List(3) { Asked(bundle, CompletableDeferred()) }
    val savers = guests.map { saver(it) }
    savers.forEach { it.stopping() }
    savers.first().save()
    assertEquals(listOf(1, 1, 1), guests.map { it.requests }, "all are asked before the first wait")
    savers.forEach { it.save() }
    assertEquals(listOf(200.milliseconds, 50.milliseconds, Duration.ZERO), waits)
    assertEquals(1, guests.count { it.reports.isEmpty() })
  }

  /** The platform's own events, through the content: paused, then busy as the app goes away. */
  @Test
  fun theContentFollowsItsActivitysLifecycle() = runComposeUiTest {
    val owner = object : LifecycleOwner {
      val registry = LifecycleRegistry.createUnsafe(this).also { it.currentState = Lifecycle.State.RESUMED }
      override val lifecycle: Lifecycle get() = registry
    }
    val app = GuestApp()
    show({ app }, around = { content ->
      CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalGuestSaves provides saves, content = content)
    })
    app.screen.typed.value = "typed before the pause"
    runOnIdle {
      owner.registry.currentState = Lifecycle.State.STARTED
      app.busy = true
      owner.registry.currentState = Lifecycle.State.CREATED
      activity.recreate()
    }
    waitForIdle()
    assertEquals("typed before the pause", app.screen.typed.value)
    assertContains(app.reports.single(), "did not answer")

    app.busy = false
    app.screen.typed.value = "shown again"
    runOnIdle {
      owner.registry.currentState = Lifecycle.State.RESUMED
      owner.registry.currentState = Lifecycle.State.STARTED
    }
    app.screen.typed.value = "typed beside another window"
    runOnIdle {
      owner.registry.currentState = Lifecycle.State.CREATED
      activity.recreate()
    }
    waitForIdle()
    assertEquals("typed beside another window", app.screen.typed.value)
  }

  @Test
  fun anOlderGuestThatCannotSayIsReportedAndNeverCrashesTheHost() {
    val failing = Asked(bundle, CompletableDeferred<StateSnapshot?>().apply { completeExceptionally(IllegalStateException("secret text")) })
    assertEquals(null, saver(failing).save())
    assertContains(failing.reports.single(), "IllegalStateException")
    assertFalse("secret" in failing.reports.single())
  }

  @Test
  fun aTypeThatCouldNotBeSavedIsNamedAndTheRestIsSaved() {
    val guest = Asked(bundle, answer("{}", "Tab"))
    assertTrue(saver(guest).save() != null)
    assertContains(guest.reports.single(), "Tab")
  }

  @Test
  fun anotherFormatStartsClean() {
    val guest = Asked(bundle)
    fun starting(bytes: String) = GuestStateSaver(bytes.encodeToByteArray(), { GuestStateOwner(emptyMap()) }, saves).guestStarting(guest)
    for (bytes in listOf("keliver-state 2\n7\ndigest\n\n{}", "", "keliver-state 1\n7")) {
      assertEquals(null, starting(bytes))
      assertContains(guest.reports.last(), "another format")
    }
    assertEquals("{\n}", starting("keliver-state 1\n7\ndigest\n\n{\n}")?.content)
  }
}

/** The screen of an ordinary app: Compose's own `rememberSaveable`, nothing of Keliver's. */
private class AddressScreen : TreehouseUi {
  lateinit var typed: MutableState<String>
  lateinit var date: MutableLongState

  @Composable
  override fun Show() {
    typed = rememberSaveable { mutableStateOf("") }
    date = rememberSaveable { mutableLongStateOf(0L) }
  }
}

/** A host's text field: it keeps its own text, as `rememberTextFieldState` does. */
private class HostField : Widget<@Composable (Modifier) -> Unit> {
  lateinit var typed: MutableState<String>
  override var modifier: RedwoodModifier = RedwoodModifier
  override val value: @Composable (Modifier) -> Unit = { typed = rememberSaveable { mutableStateOf("") } }
}

/** An app whose content starts an [AddressScreen] as Treehouse does (TreehouseAppContent; GuestStateHostTest checks that half). */
private class GuestApp(
  private val bundle: GuestBundle = GuestBundle("7", "digest"),
  private var codeLoaded: Boolean = true,
) : TreehouseApp<FakeAppService>() {
  override val name: String = "app"
  override val dispatchers: TreehouseDispatchers get() = error("unused")
  override val zipline: StateFlow<Zipline?> = MutableStateFlow(null)

  val screens = mutableListOf<AddressScreen>()
  val screen: AddressScreen get() = screens.last()
  val reports = mutableListOf<String>()

  /** The one host widget the running guest shows. */
  lateinit var field: HostField

  /** Its guest is in the middle of something long, and answers nothing. */
  var busy = false

  private var view: TreehouseView<*>? = null
  private var running: Running? = null

  /** The code (again) loaded: the bound view's guest starts, and the one before it goes. */
  fun loadCode() {
    codeLoaded = true
    val view = view ?: return
    val previous = running
    running = Running(view).also { it.start() }
    previous?.stop()
  }

  fun crash() {
    running?.stop()
    running = null
  }

  private inner class Running(private val view: TreehouseView<*>) : RunningGuest {
    private val ui: ZiplineTreehouseUi = AddressScreen().also { screens += it }.asZiplineTreehouseUi(lifecycle())
    override val bundle: GuestBundle get() = this@GuestApp.bundle
    override var started = false

    fun start() {
      val restored = view.guestState?.guestStarting(this)
      ui.start(GuestHost(view.uiConfiguration, restored))
      started = true
      // Its first changes, in place of the guest's before it.
      val children = view.children as ComposeWidgetChildren
      if (children.widgets.isNotEmpty()) children.remove(0, 1)
      children.insert(0, HostField().also { field = it })
    }

    fun stop() {
      view.guestState?.guestStopped(this)
      ui.close()
    }

    override fun requestSnapshot(): Deferred<StateSnapshot?> = if (busy) CompletableDeferred() else CompletableDeferred(ui.snapshotState())

    override fun stateNotSaved(reason: String) {
      reports += "not saved: $reason"
    }

    override fun stateNotRestored(reason: String) {
      reports += "not restored: $reason"
    }
  }

  override fun createContent(source: TreehouseContentSource<FakeAppService>): Content = object : Content {
    override val state = MutableStateFlow(Content.State(loadCount = 0, attached = false, deliveredChangeCount = 0))

    override fun preload(onBackPressedDispatcher: OnBackPressedDispatcher, uiConfiguration: StateFlow<UiConfiguration>) = Unit

    override fun bind(view: TreehouseView<*>) {
      this@GuestApp.view = view
      if (codeLoaded) loadCode()
    }

    override fun unbind() {
      crash()
      view = null
    }
  }

  override fun start() = Unit
  override fun stop() = Unit
  override fun restart() = Unit
  override fun close() = Unit
}

private class GuestHost(
  override val uiConfigurations: StateFlow<UiConfiguration>,
  override val stateSnapshot: StateSnapshot?,
) : ZiplineTreehouseUi.Host {
  override fun sendChanges(changes: List<Change>) = Unit

  override fun addOnBackPressedCallback(onBackPressedCallbackService: OnBackPressedCallbackService): CancellableService = error("unexpected")
}

private fun lifecycle() = StandardAppLifecycle(NoGuestWidgets, Json, 1U).also {
  // A guest has one thread, its engine's. On the JVM the scope of its lifecycle, which is internal to the guest's module, would
  // take the default pool: then a guest applies snapshots and changes the theme's one holder (ThemeSnapshotState) on a worker while
  // the test's own UI runs, and a list broken there fails every later test of the process. Here it is the UI's thread.
  val scope = StandardAppLifecycle::class.java.getDeclaredField("coroutineScope").apply { isAccessible = true }
  scope.set(it, (scope.get(it) as CoroutineScope) + UiThread)
  it.start(NoFrames)
}

private object UiThread : CoroutineDispatcher() {
  override fun dispatch(context: CoroutineContext, block: Runnable) = SwingUtilities.invokeLater(block)
}

private object NoFrames : AppLifecycle.Host {
  override val hostProtocolVersion: RedwoodVersion get() = RedwoodVersion.Unknown
  override val hostFeatures: List<String> get() = emptyList()

  override fun requestFrame() = Unit

  override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = error("unexpected")

  override fun onUnknownEventNode(id: Id, tag: EventTag) = error("unexpected")

  override fun handleUncaughtException(exception: Throwable) = throw exception
}

private object NoGuestWidgets : ProtocolWidgetSystemFactory {
  override fun create(guestAdapter: GuestProtocolAdapter, mismatchHandler: ProtocolMismatchHandler): WidgetSystem<Unit> =
    object : WidgetSystem<Unit> {
      override fun apply(value: Unit, element: RedwoodModifier.UnscopedElement) = Unit
    }

  override fun <T : RedwoodModifier.Element> modifierTagAndSerializationStrategy(
    element: T,
  ): Pair<ModifierTag, SerializationStrategy<T>?> = error("unexpected")
}
