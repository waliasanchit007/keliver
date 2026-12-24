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
import dev.keliver.widget.WidgetSystem
import hosttemplate.KeliverCachedFrames
import hosttemplate.KeliverTreehouseContent
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    // What Android's own registry takes from us must be Serializable (a Bundle's rule).
    private fun registry(restored: Map<String, List<Any?>>?) = SaveableStateRegistry(restored) { it is java.io.Serializable }
  }

  private val activity = Activity()
  private var session: String? = "ada"
  private var personChanges = 0
  private val source = TreehouseContentSource<FakeAppService> { error("the fake content makes its own UI") }

  private fun ComposeUiTest.show(app: () -> GuestApp, backEnabled: () -> Boolean = { true }) {
    setContent {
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

  private class Asked(override val bundle: GuestBundle?, val answer: Deferred<StateSnapshot?>) : RunningGuest {
    override var started = true
    val reports = mutableListOf<String>()

    override fun requestSnapshot() = answer

    override fun stateNotSaved(reason: String) {
      reports += reason
    }

    override fun stateNotRestored(reason: String) {
      reports += reason
    }
  }

  private fun saver(waitFor: (kotlinx.coroutines.Job, Long) -> Boolean = { _, _ -> error("the answer is there: no wait") }) =
    GuestStateSaver(null, { GuestStateOwner(emptyMap()) }) { job, millis -> job.isCompleted || waitFor(job, millis) }

  @Test
  fun aStateOverTheLimitIsNotSavedAndIsReported() {
    val limit = GuestStateSaver.SIZE_LIMIT_BYTES
    assertTrue(limit < 512 * 1024 / 2, "two contents fit in a one-way Binder transaction (half of the process's 1 MB)")

    val atLimit = Asked(bundle, CompletableDeferred(StateSnapshot("x".repeat(limit))))
    assertTrue(saver().also { it.guestStarting(atLimit) }.save()!!.size > limit)
    assertEquals(emptyList(), atLimit.reports)

    // Counted in bytes, not in letters.
    val over = Asked(bundle, CompletableDeferred(StateSnapshot("हि".repeat(limit / 6 + 1))))
    assertEquals(null, saver().also { it.guestStarting(over) }.save())
    assertContains(over.reports.single(), "over the limit of $limit")
  }

  @Test
  fun aGuestThatDoesNotAnswerIsNotWaitedForLongerThanTheLimit() {
    val busy = Asked(bundle, CompletableDeferred())
    val waited = mutableListOf<Long>()
    val saver = saver { _, millis ->
      waited += millis
      false
    }
    saver.guestStarting(busy)
    assertEquals(null, saver.save())
    assertEquals(listOf(500L), waited)
    assertContains(busy.reports.single(), "did not answer")
    assertTrue(busy.answer.isCancelled, "its late answer is of no use")
  }

  @Test
  fun anOlderGuestThatCannotSayIsReportedAndNeverCrashesTheHost() {
    val failing = Asked(bundle, CompletableDeferred<StateSnapshot?>().apply { completeExceptionally(IllegalStateException("secret text")) })
    assertEquals(null, saver().also { it.guestStarting(failing) }.save())
    assertContains(failing.reports.single(), "IllegalStateException")
    assertFalse("secret" in failing.reports.single())
  }

  @Test
  fun aTypeThatCouldNotBeSavedIsNamedAndTheRestIsSaved() {
    val guest = Asked(bundle, CompletableDeferred(StateSnapshot("{}", listOf("Tab"))))
    assertTrue(saver().also { it.guestStarting(guest) }.save() != null)
    assertContains(guest.reports.single(), "Tab")
  }

  @Test
  fun anotherFormatStartsClean() {
    val guest = Asked(bundle, CompletableDeferred())
    for (bytes in listOf("keliver-state 2\n7\ndigest\n\n{}", "", "keliver-state 1\n7")) {
      val saver = GuestStateSaver(bytes.encodeToByteArray(), { GuestStateOwner(emptyMap()) })
      assertEquals(null, saver.guestStarting(guest))
      assertContains(guest.reports.last(), "another format")
    }
    assertEquals("{\n}", GuestStateSaver("keliver-state 1\n7\ndigest\n\n{\n}".encodeToByteArray(), { GuestStateOwner(emptyMap()) }).guestStarting(guest)?.content)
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
    }

    fun stop() {
      view.guestState?.guestStopped(this)
      ui.close()
    }

    override fun requestSnapshot(): Deferred<StateSnapshot?> = CompletableDeferred(ui.snapshotState())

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

private fun lifecycle() = StandardAppLifecycle(NoGuestWidgets, Json, 1U).also { it.start(NoFrames) }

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
