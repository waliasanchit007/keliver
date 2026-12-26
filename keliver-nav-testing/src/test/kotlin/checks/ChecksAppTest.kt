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
  ExperimentalKeliverNavApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  RedwoodCodegenApi::class,
  InternalKeliverGuestApi::class,
)

package checks

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.snapshots.Snapshot
import checks.logic.ChecksEnv
import checks.logic.Crc32
import checks.logic.FrameStats
import checks.logic.MIB
import checks.logic.Verdict
import checks.logic.Web
import checks.logic.WebResponse
import checks.logic.blurVerdict
import checks.logic.chatVerdict
import checks.logic.errorKind
import checks.logic.fieldVerdict
import checks.logic.gapVerdict
import checks.logic.maskVerdict
import checks.logic.sliderVerdict
import checks.logic.tagVerdict
import checks.screens.CardGroups
import checks.screens.ChecksApp
import checks.screens.HideAtTwelve
import checks.screens.LastFour
import checks.screens.MENU
import checks.screens.Route
import dev.keliver.RedwoodCodegenApi
import dev.keliver.capabilities.InternalKeliverGuestApi
import dev.keliver.capabilities.RequestProgress
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.testing.GuestNode
import dev.keliver.nav.testing.TreeFolder
import dev.keliver.nav.testing.throughTheHost
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The check app (reference/checks), run as the guest runs it: its real screens on the real guest Compose runtime and protocol,
 * the changes folded into a tree, taps and typing sent as the host's events. Time is virtual, the host's HTTP is a fake.
 */
class ChecksAppTest {
  @Test fun everyScreenOpensFromTheMenu() = guest {
    for ((name, route) in MENU) {
      click(name)
      assertEquals(route, nav.current, name)
      assertShows(name)
      click("‹ Back")
      assertEquals<Route>(Route.Menu, nav.current, "back from $name")
    }
    // The sheet's A0 reads the commit here; build.sh writes it over "unbuilt".
    assertShows("Bundle v1, built from commit unbuilt")
  }

  /** A field is the host's, so right behaviour is not a PASS: the line says what to compare. */
  /** The meter draws on the screen, so only the screens whose counters are read have it. */
  @Test fun onlyTheScreensThatReadThemHaveFrameCounters() = guest {
    for ((name, _) in MENU) {
      click(name)
      if (name == "Scroll: Reports" || name == "Scroll: Reports, slow guest" || name == "Http") {
        assertShows("Guest frames:")
      } else {
        assertShowsNo("Guest frames:")
      }
      click("‹ Back")
    }
  }

  @Test fun theMenuIsInTheSheetsOrder() {
    assertEquals(
      listOf(
        "Scroll: Plain", "Scroll: Reports", "Scroll: Reports, slow guest", "Drag and slider", "List", "Http",
        "Upload with progress", "Typing", "Typing: values", "Masks", "Swap", "Sheets and tabs", "Sheets: more", "Windows",
        "Back", "Back: handlers", "Shared states", "Back: kept screens", "Sections", "Themes", "Icons and pictures", "Links", "Platform",
        "Survives a kill", "Close",
      ),
      MENU.map { it.first },
    )
  }

  /** Each gesture reaches its own handler; what the host does with them (and the locals) only the person sees. */
  @Test fun longAndDoubleClickCountApart() = guest {
    click("Platform")
    gesture("Click, long click or double click me", "onClick")
    gesture("Click, long click or double click me", "onLongClick")
    gesture("Click, long click or double click me", "onLongClick")
    gesture("Click, long click or double click me", "onDoubleClick")
    assertShows("Counted: 1 clicks, 2 long, 1 double")
    gesture("Click with no ripple", "onClick")
    assertShows("Quiet clicks: 1")
    assertNoPass()
  }

  @Test fun typingFieldsSayWhatToCompare() = guest {
    click("Typing")
    for (chat in listOf("echo", "StateFlow", "slow app")) {
      type("Chat $chat", "hello")
      click("Send $chat")
      type("Chat $chat", "you")
      assertShows("Step 1, $chat: look, the field must show only what you typed after Send; the app holds \"you\".")
    }
    assertTrue(stalls.isNotEmpty(), "the slow app's field did not block")
    type("Digits, filtering", "12a3")
    assertShows("Step 7, type 12a3: look, the field must read 123; the app holds \"123\".")
    type("Upper case", "hello")
    assertShows("Type hello: look, the field must read HELLO; the app holds \"HELLO\".")
    type("At most 10", "abcdefghij")
    type("At most 10", "abcdefghijkl")
    assertShows("Type abcdefghijkl: look, the field must read abcdefghij; the app holds \"abcdefghij\".")
    click("Yes")
    type("Answer", "Yes please")
    assertShows("Step 9, chip then \" please\": look, the field must read Yes please")
    for (tag in listOf("a,", "b,", "c,")) type("Tags, a comma adds one", tag)
    assertShows("tags: [a] [b] [c]")
    assertShows("Type a,b,c,: look, ")
    focus("Validated on leaving", true)
    type("Validated on leaving", "hi")
    focus("Validated on leaving", false)
    assertShows("validator saw: hi")
    assertShows("Step 10, type then tap outside: look, ")
    assertNoPass()
  }

  @Test fun typingFieldsThatHoldTheWrongTextFail() = guest {
    click("Typing")
    // A lost letter, a send that came twice, and a field that was not cleared.
    type("Chat echo", "helo")
    click("Send echo")
    assertShows("Step 1, echo: FAIL.")
    click("Clear echo")
    assertShows("Step 1, echo: look, ")
    type("Chat echo", "hello")
    click("Send echo")
    click("Send echo")
    assertShows("Step 1, echo: FAIL.")
    type("Chat StateFlow", "hello")
    click("Send StateFlow")
    type("Chat StateFlow", "helloyou")
    assertShows("Step 1, StateFlow: FAIL.")
    type("Digits, filtering", "1223")
    assertShows("Step 7, type 12a3: FAIL.")
    type("Upper case", "hhello")
    assertShows("Type hello: FAIL.")
    type("At most 10", "abcdefghik")
    assertShows("Type abcdefghijkl: FAIL.")
    click("Yes")
    type("Answer", "Yes pleaseplease")
    assertShows("Step 9, chip then \" please\": FAIL.")
    type("Tags, a comma adds one", "a,")
    type("Tags, a comma adds one", "a,")
    assertShows("Type a,b,c,: FAIL.")
    // A keystroke that arrives after the field lost focus: the validator saw less than the field holds.
    focus("Validated on leaving", true)
    type("Validated on leaving", "hell")
    focus("Validated on leaving", false)
    type("Validated on leaving", "hello")
    assertShows("Step 10, type then tap outside: FAIL.")
    focus("Validated on leaving", true)
    assertShows("Step 10, type then tap outside: look, ")
  }

  /** The steps that need the caret, with a TextFieldValue: the app's formatting keeps it after the same digits. */
  @Test fun typingValuesKeepTheCaretAndSayWhatToCompare() = guest {
    click("Typing: values")
    typeValue("Chat value", "hello")
    click("Send value")
    typeValue("Chat value", "you")
    assertShows("Step 1, value: look, the field must show only what you typed after Send; the app holds \"you\".")
    typeValue("Step 6, phone", "9876543210")
    assertShows("Step 6, 9876543210: look, the field must read 98765-43210 with the caret at the end; the app holds \"98765-43210\".")
    typeValue("Step 11, refusing", "1234")
    typeValue("Step 11, refusing", "12a34")
    assertShows("Step 11, type 12a34: look, the field must read 1234; the app holds \"1234\".")
    // Two digits before the caret, a letter between them; then seven, across the dash.
    typeValue("Step 12, caret in the middle", "9a87654", caret = 3)
    assertEquals("98765-4" to 2, fieldValue("Step 12, caret in the middle"))
    typeValue("Step 12, caret in the middle", "98765439", caret = 7)
    assertEquals("98765-439" to 8, fieldValue("Step 12, caret in the middle"))
    assertNoPass()
  }

  @Test fun typingValuesThatHoldTheWrongTextFail() = guest {
    click("Typing: values")
    typeValue("Chat value", "helo")
    click("Send value")
    assertShows("Step 1, value: FAIL.")
    click("Clear value")
    assertShows("Step 1, value: look, ")
    typeValue("Step 6, phone", "987654320")
    assertShows("Step 6, 9876543210: FAIL.")
    typeValue("Step 11, refusing", "11234")
    assertShows("Step 11, type 12a34: FAIL.")
  }

  @Test fun theDialogsFieldWritesIntoTheDialogOnly() = guest {
    click("Windows")
    type("Behind the dialog", "x")
    click("Open a Dialog")
    type("In the dialog", "abc")
    assertShows("Field in a dialog: look, the keyboard must write into the dialog only; behind holds \"x\", the dialog holds \"abc\".")
    type("Behind the dialog", "xa")
    assertShows("Field in a dialog: FAIL.")
    click("Close the dialog")
    click("Open the menu")
    click("Second choice")
    assertShows("Picked: Second choice")
  }

  @Test fun backGoesOneScreenAtATimeAndSaysWhatItLeftOpen() = guest {
    click("Back")
    click("Go deeper")
    click("Go deeper")
    assertShows("Back, screen 3 of 3")
    assertShows("Last back: look, nothing yet.")
    back()
    assertShows("Back, screen 2 of 3")
    assertShows("Last back: look, screen 3 left.")
    // A back that takes the screen and leaves its dialog: what the host's must never do.
    click("Back dialog")
    nav.pop()
    runFor(10, 100)
    assertShows("Back, screen 1 of 3")
    assertShows("Last back: FAIL: screen 2 left with its dialog open")
  }

  /**
   * The return from a second screen is counted for the part that opened it. A dialog's or a sheet's back is its window's,
   * which this fake host does not send, and a drawer or search bar closing is the host's report: only a phone shows those.
   */
  @Test fun keptScreensCountTheReturns() = guest {
    click("Back: kept screens")
    for ((button, part) in listOf("Second screen from the drawer" to "drawer", "Second screen from the search" to "search")) {
      click(button)
      assertShows("Back: the second screen")
      back()
      assertShows("Back: kept screens")
      assertShows("Backs taken here: 1 ($part)")
    }
    for ((open, close) in listOf("Draft dialog" to "Close the draft dialog", "Draft sheet" to "Close the draft sheet")) {
      click(open)
      type("Type a draft", "x")
      assertShowsNo("Discard the draft?")
      click(close)
    }
    assertShows("Backs taken here: 0 (dialog and sheet)")
  }

  /** The fake tells the counts where keliver-http's adapter would; a real host's counts only a device shows. */
  @Test fun theUploadAndTheDownloadShowTheirCounts() = guest {
    click("Upload with progress")
    click("Upload 8 MiB")
    runFor(80, 20)
    assertShows("Up: ${8 * MIB} of ${8 * MIB} bytes, 2 calls")
    assertShows("PASS: post 8 MiB: status 200")
    click("Download 8 MiB")
    runFor(80, 20)
    assertShows("Down: ${8 * MIB} of ${8 * MIB} bytes, 2 calls")
    assertShows("PASS: get 8 MiB: status 200, size ${8 * MIB}")
  }

  @Test fun anUploadThatArrivesWrongFails() = guest(web = FakeWeb(corrupt = true)) {
    click("Upload with progress")
    click("Upload 8 MiB")
    runFor(80, 20)
    assertShows("FAIL: post 8 MiB: status 200")
  }

  /** The filters and their caret offsets; how the field draws them only a device shows. */
  @Test fun theMasksShowTheirTextAndKeepTheCaret() {
    assertEquals("4242 4242 42", CardGroups.filter(AnnotatedString("4242424242")).text.text)
    val card = CardGroups.filter(AnnotatedString("4242424242424242"))
    assertEquals("4242 4242 4242 4242", card.text.text)
    for (offset in 0..16) {
      val shown = card.offsetMapping.originalToTransformed(offset)
      assertTrue(shown in 0..card.text.text.length, "$offset shows at $shown")
      assertEquals(offset, card.offsetMapping.transformedToOriginal(shown), "offset $offset")
    }
    assertEquals("\u2022".repeat(8) + "9012", LastFour.filter(AnnotatedString("123456789012")).text.text)
    assertEquals("123", LastFour.filter(AnnotatedString("123")).text.text)
    assertEquals("12345678901", HideAtTwelve.filter(AnnotatedString("12345678901")).text.text)
    assertEquals("\u2022".repeat(12), HideAtTwelve.filter(AnnotatedString("123456789012")).text.text)
    assertEquals(Verdict.WAITING, maskVerdict("123456789012"))
    assertEquals(Verdict.FAIL, maskVerdict("4242 4242"))
    assertEquals(Verdict.FAIL, maskVerdict("\u2022\u2022"))
  }

  @Test fun theMaskedFieldsHoldWhatWasTyped() = guest {
    click("Masks")
    type("Card number", "42424242424242429")
    assertShows("Card number, the app holds: \"4242424242424242\"")
    type("12 digits, hidden when whole", "123456789012")
    assertShows("12 digits, hidden when whole, the app holds: \"123456789012\"")
  }

  /** Both are asked of the host, each with a name of its own; which one is on show, and its Undo, only a host tells. */
  @Test fun deleteTwoAsksForTwoSnackbars() = guest {
    click("Sheets: more")
    click("Delete two")
    assertShows("g:1")
    assertShows("g:2")
    assertShows("Answers:")
  }

  /** The system ended the process: the host kept text, and a new guest is given it back. */
  @Test fun theScreenAndWhatItSavedComeBackAfterTheProcessWasEnded() = runTest {
    val first = ChecksGuest(this, canClose = true, FakeWeb(), SaveableStateRegistry(null) { true })
    first.click("Survives a kill")
    first.click("Second")
    first.type("Kept text", "milk")
    first.click("Count up")
    first.assertShows("Kept: 1, not kept: 1")
    val saved = throughTheHost(first.registry!!.performSave())
    first.close()
    assertEquals(emptyList<Throwable>(), first.uncaught)

    val second = ChecksGuest(this, canClose = true, FakeWeb(), SaveableStateRegistry(saved) { true })
    assertEquals<List<Route>>(listOf(Route.Menu, Route.Survives), second.nav.backstack)
    second.assertShows("Tab: Second")
    second.assertShows("milk")
    second.assertShows("Kept: 1, not kept: 0")
    second.close()
    assertEquals(emptyList<Throwable>(), second.uncaught)
  }

  @Test fun theSlowSwitchBlocksOnEveryChange() = guest {
    click("Typing")
    type("Chat echo", "a")
    assertEquals(emptyList<Long>(), stalls)
    click("‹ Back")
    set("Slow (300 ms) ", JsonPrimitive(true))
    click("Typing")
    type("Chat echo", "ab")
    assertEquals(listOf(300L), stalls)
  }

  @Test fun scrollRowsOpenAndTheSliderIsJudged() = guest {
    click("Scroll: Plain")
    click("Row 3")
    assertEquals<Route>(Route.Row(3), nav.current)
    click("‹ Back")
    assertShows("Rows opened: 1, last: 3")
    click("‹ Back")
    click("Drag and slider")
    set("Slider 50, lowest 50, highest 50", JsonPrimitive(0))
    assertShows("The app got 0 and 100: waiting")
    set("Slider 0, lowest 0, highest 50", JsonPrimitive(100))
    assertShows("The app got 0 and 100: PASS")
    assertShows("Returns counted: 0 of 5")
    set("Slider 100, lowest 0, highest 100", JsonPrimitive(150))
    assertShows("The app got 0 and 100: FAIL")
    assertEquals(Verdict.WAITING, sliderVerdict(0f, 99f))
    assertEquals(Verdict.FAIL, sliderVerdict(-1f, 100f))
  }

  /** Whether the list really kept its place only the eyes can tell: whatever the host reports, no verdict. */
  @Test fun theListPositionIsForThePersonToJudge() = guest {
    click("List")
    viewport(6, 20, 0)
    click("Item 7")
    click("‹ Back")
    assertShows("List keeps its place: look, after back the top entry must be the one you left (the app was last told Item 5).")
    viewport(0, 14, 0)
    assertShows("Now the app is told: \"Open the slow item\"")
    assertShowsNo("List keeps its place: PASS")
    assertShowsNo("List keeps its place: FAIL")
  }

  @Test fun theSlowItemLoads() = guest {
    click("List")
    click("Item 2")
    assertShows("The details of item 2")
    click("‹ Back")
    click("Open the slow item")
    assertShows("Loading")
    runFor(20, 100)
    assertShows("The details of slow item 1")
  }

  @Test fun httpIsJudgedByStatusSizeAndCrc() = guest {
    click("Http")
    click("Get 1 MiB")
    runFor(20, 10)
    assertShows("PASS: get 1 MiB: status 200, size $MIB")
    click("Post 1 MiB")
    runFor(20, 10)
    assertShows("PASS: post 1 MiB: status 200, sent $MIB")
    assertShowsNo("FAIL:")
  }

  @Test fun httpThatArrivesWrongFails() = guest(web = FakeWeb(corrupt = true)) {
    click("Http")
    click("Get 1 MiB")
    runFor(20, 10)
    assertShows("FAIL: get 1 MiB: status 200")
    click("Post 1 MiB")
    runFor(20, 10)
    assertShows("FAIL: post 1 MiB: status 200")
  }

  /** Each request says what should happen; the fake here answers everything (a server that is up, a certificate trusted). */
  @Test fun anAnswerIsWrongWhereAnErrorIsExpected() = guest {
    click("Http")
    click("Request")
    runFor(5, 10)
    assertShows("PASS: hello: expected an answer, got status 200")
    click("Offline: stop the server, then tap")
    runFor(5, 10)
    assertShows("FAIL: hello: expected an error of kind \"offline\", got status 200")
    click("Timeout: the server waits 90 s")
    runFor(5, 10)
    assertShows("FAIL: slow: expected an error of kind \"timeout\", got status 200")
    click("Bad certificate (Android): serve --bad-cert, then tap")
    runFor(5, 10)
    assertShows("FAIL: hello: expected an error of kind \"bad certificate\", got status 200")
  }

  @Test fun theRightErrorPassesAndAnotherFails() {
    val cases = listOf(
      "Offline: stop the server, then tap" to "java.net.ConnectException: Failed to connect",
      "Timeout: the server waits 90 s" to "java.net.SocketTimeoutException: timeout",
      "Bad certificate (Android): serve --bad-cert, then tap" to "javax.net.ssl.SSLHandshakeException: Trust anchor",
    )
    for ((button, error) in cases) {
      for ((other, wrong) in cases) {
        val web = FakeWeb(error = wrong)
        guest(web = web) {
          click("Http")
          click(button)
          runFor(5, 10)
          assertShows(if (other == button) "PASS: " else "FAIL: ")
          if (button.startsWith("Timeout")) assertEquals(mapOf("seconds" to "90"), web.queries.single())
        }
      }
      // An error is wrong where an answer is expected.
      guest(web = FakeWeb(error = error)) {
        click("Http")
        click("Request")
        runFor(5, 10)
        assertShows("FAIL: hello: expected an answer, got error kind")
      }
    }
  }

  /** The longest gap of the guest's own frames during a transfer: a long one FAILS. */
  @Test fun aLongFrameGapFails() = guest(web = FakeWeb(delayMillis = 800)) {
    click("Http")
    click("Request") // the answer takes 800 ms, and the frames below come as far apart
    runFor(10, 800)
    assertShows("PASS: hello")
    val line = shown().single { it.startsWith("PASS: hello") }
    assertTrue("ms (FAIL, at most 700)" in line, line)
  }

  @Test fun closeAsksAndClosesOnce() = guest {
    click("Close") // the menu's button, then the screen's
    click("Close")
    assertShows("Discard?")
    click("Stay")
    assertShows("Chose Stay: 1 times")
    type("A draft", "x")
    back()
    assertShows("Discard?")
    assertShows("Close: look")
    click("Discard")
    assertEquals(1, closes)
    assertEquals<Route>(Route.Close, nav.current)
    assertShowsNo("Close: PASS")
    assertShowsNo("Close: FAIL")
  }

  /** The fake's close does nothing, as a host that lost it: the screen is still here, and says so. */
  @Test fun aScreenThatDoesNotCloseFails() = guest {
    click("Close")
    click("Close")
    click("Discard")
    runFor(5, 500)
    assertShows("Close: FAIL. Discard asked")
  }

  @Test fun aScreenWithoutARouteFails() = guest(canClose = false) {
    click("Close")
    assertShows("Close: FAIL. Opened without a route")
    assertShowsNo("Close: PASS")
  }

  @Test fun sheetsDialogsAndTheTabsOwnBack() = guest {
    click("Sheets and tabs")
    click("Open dialog")
    assertShows("A dialog")
    click("OK")
    assertShows("Sheets and dialogs closed: 1")
    click("Open sheet")
    assertShows("A sheet")
    click("Close sheet")
    assertShows("Sheets and dialogs closed: 2")
    click("Second")
    assertShows("Tab: Second")
    back()
    assertShows("Tab: First")
    assertShows("Back taken by the tab: 1")
    assertEquals<Route>(Route.Sheets, nav.current)
    back()
    assertEquals<Route>(Route.Menu, nav.current)
  }

  @Test fun judgesAndCounters() = runTest {
    assertEquals(Verdict.WAITING, chatVerdict(listOf("hello"), "you"))
    assertEquals(Verdict.WAITING, chatVerdict(listOf("Hello "), ""))
    assertEquals(Verdict.FAIL, chatVerdict(listOf("helloyou"), ""))
    assertEquals(Verdict.FAIL, chatVerdict(listOf("hello", ""), "you"))
    assertEquals(Verdict.FAIL, chatVerdict(listOf("hello"), "helloyou"))
    assertEquals(Verdict.WAITING, chatVerdict(listOf("\u0928\u092e\u0938\u094d\u0924\u0947"), "you"))
    assertEquals(Verdict.WAITING, fieldVerdict("HELLO", "HEL", ignoreCase = false))
    assertEquals(Verdict.FAIL, fieldVerdict("HELLO", "hel", ignoreCase = false))
    assertEquals(Verdict.WAITING, tagVerdict(listOf("A"), "b"))
    assertEquals(Verdict.FAIL, tagVerdict(listOf("b"), ""))
    assertEquals(Verdict.FAIL, tagVerdict(listOf("a"), "a"))
    assertEquals(Verdict.FAIL, blurVerdict("hell", "hello"))
    assertEquals("cbf43926", Crc32.of("123456789"))
    assertEquals("bad certificate", errorKind("javax.net.ssl.SSLHandshakeException: trust anchor"))
    assertEquals("timeout", errorKind("java.io.InterruptedIOException: timeout"))
    // The server is gone in the middle of the handshake: no certificate was tested.
    assertEquals("offline", errorKind("javax.net.ssl.SSLHandshakeException: connection closed\n\tat okio.AsyncTimeout.exit(AsyncTimeout.kt)"))
    assertEquals("bad certificate", errorKind("x.HostException: call failed\nCaused by: java.security.cert.CertPathValidatorException: Trust anchor for certification path not found."))
    assertEquals("offline", errorKind("java.net.ConnectException: Failed to connect to /127.0.0.1:8697"))
    assertEquals("offline", errorKind("The Internet connection appears to be offline."))
    assertEquals("timeout", errorKind("x.UrlSessionError: The request timed out."))
    assertEquals("bad certificate", errorKind("app.cash.zipline.ZiplineException: HostHttp tls: certificate expired"))
    assertEquals("timeout", errorKind("HostHttp timeout: no answer"))
    assertEquals("offline", errorKind("HostHttp offline: connection lost"))
    assertEquals("refused", errorKind("HostHttp refused: not allowed"))
    assertEquals(Verdict.PASS, gapVerdict(700))
    assertEquals(Verdict.FAIL, gapVerdict(701))
    val stats = FrameStats()
    var now = 0L
    repeat(30) {
      now += 16_000_000
      stats.frame(now)
    }
    assertEquals(0, stats.dropped)
    stats.frame(now + 320_000_000)
    assertEquals(320L, stats.longestMillis)
    assertEquals(19, stats.dropped)
  }

  private fun guest(canClose: Boolean = true, web: Web = FakeWeb(), test: ChecksGuest.() -> Unit) = runTest {
    val guest = ChecksGuest(this, canClose, web)
    try {
      guest.test()
      assertEquals(emptyList<Throwable>(), guest.uncaught)
    } finally {
      guest.close()
    }
  }
}

/**
 * A fake of the check server: the bodies and CRCs it sends. [corrupt]: what arrives differs from what was sent. [error]:
 * every small request fails with that message.
 */
private class FakeWeb(
  private val corrupt: Boolean = false,
  private val error: String? = null,
  private val delayMillis: Long = 0,
) : Web {
  private val body = "a".repeat(MIB)
  private var crc = ""
  val queries = mutableListOf<Map<String, String>>()

  override suspend fun send(method: String, path: String, query: Map<String, String>, body: String?): WebResponse = when (path) {
    "get" -> {
      val answer = this.body.repeat(query.getValue("mib").toInt())
      if (crc.isEmpty()) crc = Crc32.of(answer)
      tell(currentCoroutineContext()[RequestProgress]?.onDownload, answer.length)
      WebResponse(200, if (corrupt) "b" + answer.drop(1) else answer, mapOf("x-crc32" to crc))
    }
    "post" -> {
      tell(currentCoroutineContext()[RequestProgress]?.onUpload, body!!.length)
      WebResponse(200, "size=${body.length} crc32=${Crc32.of(if (corrupt) "" else body)}")
    }
    else -> {
      queries += query
      delay(delayMillis) // virtual time
      if (error != null) error(error)
      WebResponse(200, path)
    }
  }

  /** Half, then all. */
  private fun tell(listener: ((Long, Long?) -> Unit)?, bytes: Int) {
    listener?.invoke(bytes / 2L, bytes.toLong())
    listener?.invoke(bytes.toLong(), bytes.toLong())
  }
}

private class ChecksGuest(
  private val scope: TestScope,
  canClose: Boolean,
  web: Web,
  /** What outlives the guest; null where a test does not look. */
  val registry: SaveableStateRegistry? = null,
) {
  val stalls = mutableListOf<Long>()
  var closes = 0
  val uncaught = mutableListOf<Throwable>()

  private val clock = BroadcastFrameClock()
  private val job = Job()
  private val guestScope = CoroutineScope(
    StandardTestDispatcher(scope.testScheduler) + clock + job + CoroutineExceptionHandler { _, e -> uncaught += e },
  )
  private val callbacks = mutableListOf<OnBackPressedCallback>()
  private val adapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
  private val composition = ProtocolRedwoodComposition(
    scope = guestScope,
    guestAdapter = adapter,
    widgetVersion = UInt.MAX_VALUE,
    onBackPressedDispatcher = object : OnBackPressedDispatcher {
      override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
        callbacks += onBackPressedCallback
        return object : Cancellable {
          override fun cancel() {
            callbacks -= onBackPressedCallback
          }
        }
      }
    },
    saveableStateRegistry = registry,
    uiConfigurations = MutableStateFlow(UiConfiguration()),
  )
  private val folder = TreeFolder()
  lateinit var nav: KeliverNavController<Route>

  init {
    val env = ChecksEnv(web = web, closeScreen = if (canClose) ({ closes++ }) else null, stall = { stalls += it })
    composition.setContent {
      CompositionLocalProvider(
        LocalHostFeatures provides setOf(
          KeliverHostFeatures.NAV_RETAINED_CONTAINER_1,
          KeliverHostFeatures.NAV_RETAINED_CONTAINER_2,
          KeliverHostFeatures.NAV_REVEAL_1,
          KeliverHostFeatures.FOCUS_1,
        ),
      ) {
        ChecksApp(env, onNavigator = { nav = it })
      }
    }
    settle()
  }

  private fun frame() {
    Snapshot.sendApplyNotifications()
    scope.testScheduler.runCurrent()
    clock.sendFrame(scope.testScheduler.currentTime * 1_000_000L)
    Snapshot.sendApplyNotifications()
    scope.testScheduler.runCurrent()
    val changes = adapter.takeChanges()
    if (changes.isNotEmpty()) folder.apply(changes)
  }

  private fun settle() = repeat(12) { frame() }

  fun runFor(frames: Int, stepMillis: Long) {
    repeat(frames) {
      scope.testScheduler.advanceTimeBy(stepMillis)
      frame()
    }
  }

  /**
   * The nodes of the screen on top. The screens below stay in the tree (retention): the root is the retained container, its
   * children the entries in stack order, a prepared one after them. Only so many are kept below, and none that was never
   * shown (a guest given its stack back), so the tree can hold fewer than the stack; nothing is prepared then.
   */
  private fun nodes(): List<GuestNode> {
    val entries = folder.snapshot().root.single().allChildren
    return entries[minOf(nav.backstack.size, entries.size) - 1].descendants()
  }

  private fun strings(node: GuestNode): List<String> = node.properties.values.flatMap { it.strings() }

  private fun JsonElement.strings(): List<String> = when (this) {
    is JsonPrimitive -> if (isString) listOf(content) else emptyList()
    is JsonObject -> values.flatMap { it.strings() }
    is JsonArray -> flatMap { it.strings() }
  }

  /** Every text on the screen on top. */
  fun shown(): List<String> = nodes().flatMap { strings(it) }

  fun assertNoPass() = shown().forEach { assertTrue("PASS" !in it, it) }

  fun assertShows(text: String) {
    val all = shown()
    assertTrue(all.any { it.startsWith(text) }, "\"$text\" is not on screen: ${all.distinct()}")
  }

  fun assertShowsNo(text: String) {
    val all = nodes().flatMap { strings(it) }
    assertTrue(all.none { it.startsWith(text) }, "\"$text\" is on screen: ${all.distinct()}")
  }

  /** The nodes holding [label], the smallest subtree first: a button before the row or column around it. */
  private fun holding(label: String): List<GuestNode> =
    nodes().filter { n -> n.descendants().any { label in strings(it) } }.sortedBy { it.descendants().size }

  private fun events(node: GuestNode): List<Pair<Int, List<JsonElement>>> =
    node.properties.entries.sortedBy { it.key }
      .filter { (_, v) -> v is JsonPrimitive && !v.isString && v.content == "true" }
      .flatMap { (tag, _) ->
        if (tag != MODIFIER_EVENTS) {
          listOf(tag to emptyList())
        } else {
          node.modifier.flatMap { element ->
            (element.value as? JsonObject)?.get("onClick")?.let { listOf(tag to listOf(it)) }.orEmpty()
          }
        }
      }

  private fun send(node: GuestNode, tag: Int, args: List<JsonElement>): Boolean = try {
    adapter.sendEvent(Event(Id(node.id), EventTag(tag), args))
    true
  } catch (e: SerializationException) {
    false
  } catch (e: IndexOutOfBoundsException) {
    false
  } catch (e: IllegalArgumentException) {
    if (e.message.orEmpty().startsWith("Unknown event tag")) false else throw e
  }

  private fun fire(label: String, args: List<JsonElement>) {
    for (holder in holding(label)) {
      for (node in holder.descendants()) {
        for ((tag, handle) in events(node)) {
          // A modifier's click carries its handle; a widget's event takes the arguments given.
          if (send(node, tag, if (tag == MODIFIER_EVENTS) handle else args)) {
            runFor(4, 20)
            return
          }
        }
      }
    }
    fail("no event near \"$label\" took $args")
  }

  fun click(label: String) = fire(label, emptyList())

  fun set(label: String, value: JsonElement) = fire(label, listOf(value))

  fun type(field: String, value: String) = fire(field, listOf(JsonPrimitive(value)))

  /** A `TextFieldValue` field's report: the text, the selection and no composition. */
  fun typeValue(field: String, text: String, caret: Int = text.length) =
    set(field, JsonArray(listOf(JsonPrimitive(text), JsonPrimitive(caret), JsonPrimitive(caret), JsonPrimitive(-1), JsonPrimitive(-1))))

  /** The text and caret the app last sent that field. */
  fun fieldValue(field: String): Pair<String, Int> {
    val value = holding(field).flatMap { it.descendants() }
      .firstNotNullOfOrNull { n -> n.properties.values.filterIsInstance<JsonArray>().firstOrNull { it.size >= 3 } }
      ?: fail("no value near \"$field\"")
    return (value[0] as JsonPrimitive).content to (value[2] as JsonPrimitive).content.toInt()
  }

  /** The host's report of a field's focus: the state's word (bit 0: focused), then the callback's handle. */
  fun focus(field: String, focused: Boolean) {
    val (node, handle) = callback(field, "onFocusChanged")
    val word = if (focused) 3 else 0
    check(send(node, MODIFIER_EVENTS, listOf(JsonPrimitive(-1 - word))) && send(node, MODIFIER_EVENTS, listOf(handle)))
    runFor(4, 20)
  }

  /** One of the callbacks of a modifier near [label], by its name in Compose. */
  fun gesture(label: String, name: String) {
    val (node, handle) = callback(label, name)
    check(send(node, MODIFIER_EVENTS, listOf(handle)))
    runFor(4, 20)
  }

  private fun callback(label: String, name: String): Pair<GuestNode, JsonElement> {
    val near = holding(label).flatMap { it.descendants() }
    return near.firstNotNullOfOrNull { n ->
      n.modifier.firstNotNullOfOrNull { element ->
        val value = element.value as? JsonObject
        // Handle 0 is the wire's default and is left out: then only "IsDefault: false" says the callback is there.
        value?.get(name) ?: JsonPrimitive(0).takeIf { value?.get("${name}IsDefault") == JsonPrimitive(false) }
      }?.let { n to it }
    } ?: fail("no $name near \"$label\"")
  }

  /** The lazy list's report, as the host sends it: the first and last visible entries, and the first one's offset. */
  fun viewport(first: Int, last: Int, offset: Int) {
    val args = listOf(JsonPrimitive(first), JsonPrimitive(last), JsonPrimitive(offset))
    // The innermost node around the items that takes three numbers is the list. (A property that is just `true` looks like
    // an event, so a text inside it can look like a candidate.)
    val taken = holding("Item 3").any { n -> events(n).any { (tag, _) -> tag != MODIFIER_EVENTS && send(n, tag, args) } }
    check(taken) { "the list took no report" }
    runFor(4, 20)
  }

  /** A system back: the latest enabled handler, as the platform's dispatcher picks it. */
  fun back() {
    callbacks.last { it.isEnabled }.handleOnBackPressed()
    runFor(4, 20)
  }

  fun close() {
    composition.cancel()
    guestScope.cancel()
    job.cancel()
  }

  private companion object {
    /** The reserved property carrying modifier events (GuestTree.kt). */
    const val MODIFIER_EVENTS = 1000
  }
}
