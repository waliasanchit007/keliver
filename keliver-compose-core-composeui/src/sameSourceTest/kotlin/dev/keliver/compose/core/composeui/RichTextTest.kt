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
package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.InlineContentPanel as GuestInlineContentPanel
import dev.keliver.compose.core.composeui.samples.guest.RichTextPanel as GuestRichTextPanel
import dev.keliver.compose.core.composeui.samples.native.InlineContentPanel as NativeInlineContentPanel
import dev.keliver.compose.core.composeui.samples.native.RichTextPanel as NativeRichTextPanel
import dev.keliver.compose.ui.text.AnnotatedString as GuestAnnotatedString
import dev.keliver.compose.ui.text.LinkAnnotation as GuestLink
import dev.keliver.compose.ui.text.LinkInteractionListener as GuestListener
import dev.keliver.compose.ui.text.SpanStyle as GuestSpanStyle
import dev.keliver.compose.ui.text.TextLinkStyles as GuestTextLinkStyles
import dev.keliver.compose.ui.text.buildAnnotatedString as guestBuildAnnotatedString
import dev.keliver.compose.ui.text.withLink as guestWithLink
import dev.keliver.compose.ui.text.withStyle as guestWithStyle
import dev.keliver.compose.wire.AnnotatedStringWire
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): `Text(AnnotatedString)` with links. The guest's rich text draws the same
 * pixels as native Compose's, a tap on a `Clickable` link (or a `Url` link given a listener) reaches the guest's own
 * listener through the widget's event, and a `Url` link with no listener opens its URL with the host's `UriHandler`,
 * as Compose does. Each tap is made on native Compose too and the two outcomes must agree.
 */
@OptIn(ExperimentalTestApi::class)
class RichTextTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private class FakeUriHandler : UriHandler {
    val opened = mutableListOf<String>()
    override fun openUri(uri: String) {
      opened += uri
    }
  }

  @Composable
  private fun Theme(uris: UriHandler, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4)), content = { CompositionLocalProvider(LocalUriHandler provides uris, content = content) })
  }

  private fun ComposeUiTest.pump(host: GuestOnHost) {
    repeat(6) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  /** The tap outcomes of one rendering: the listeners the app ran, and the URLs the host's UriHandler opened. */
  private data class Outcome(val listeners: List<String>, val opened: List<String>)

  private fun ComposeUiTest.tapLink(paragraph: String, link: String) {
    val node = onNodeWithText(paragraph)
    val results = mutableListOf<TextLayoutResult>()
    node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
    val centre = results.single().getBoundingBox(paragraph.indexOf(link) + 1).center
    node.performTouchInput { click(centre) }
    waitForIdle()
  }

  private fun ComposeUiTest.tapAll(host: GuestOnHost?) {
    for ((paragraph, link) in listOf(
      "Read the terms and the privacy policy." to "terms",
      "Read the terms and the privacy policy." to "privacy policy",
      "Replaced: help, Material's own style: about" to "help",
      "Replaced: help, Material's own style: about" to "about",
    )) {
      tapLink(paragraph, link)
      host?.let { pump(it) }
    }
  }

  private fun runPanel(guest: Boolean, tap: Boolean): Pair<Outcome, androidx.compose.ui.graphics.ImageBitmap?> {
    var image: androidx.compose.ui.graphics.ImageBitmap? = null
    val listeners = mutableListOf<String>()
    val uris = FakeUriHandler()
    runComposeUiTest {
      val host = if (guest) guestOnHost { GuestRichTextPanel(onLink = { listeners += it }) }.also { hosts += it } else null
      setContent {
        Theme(uris) {
          Box(Modifier.size(360.dp, 240.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeRichTextPanel(onLink = { listeners += it })
          }
        }
      }
      if (host != null) pump(host) else waitForIdle()
      image = onNodeWithTag("slot").captureToImage()
      if (tap) tapAll(host)
    }
    return Outcome(listeners.toList(), uris.opened.toList()) to image
  }

  /** The inline-content panel on native Compose or the guest: its picture, and the taps its second entry reported. */
  private fun runInline(guest: Boolean, tap: Boolean): Pair<List<Int>, androidx.compose.ui.graphics.ImageBitmap> {
    lateinit var image: androidx.compose.ui.graphics.ImageBitmap
    val taps = mutableListOf<Int>()
    runComposeUiTest {
      val host = if (guest) guestOnHost { GuestInlineContentPanel(onTap = { taps += it }) }.also { hosts += it } else null
      setContent {
        Theme(FakeUriHandler()) {
          Box(Modifier.size(360.dp, 120.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeInlineContentPanel(onTap = { taps += it })
          }
        }
      }
      if (host != null) pump(host) else waitForIdle()
      image = onNodeWithTag("slot").captureToImage()
      if (tap) {
        repeat(2) {
          onNodeWithText("x$it").performTouchInput { click(center) }
          waitForIdle()
          host?.let { pump(it) }
        }
      }
    }
    return taps.toList() to image
  }

  @Test fun samePixelsForInlineContent() {
    val native = runInline(guest = false, tap = false).second
    val guest = runInline(guest = true, tap = false).second
    saveImage("ms4-49/inline-native.png", native)
    saveImage("ms4-49/inline-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-49/inline-diff.png"), "pixels that differ between native Compose and the generated guest")
  }

  /** The entry's content is composed in the guest, with its state: a tap on it counts, and the new count is drawn in the line. */
  @Test fun anInlineEntryIsComposedWithTheGuestsState() {
    val native = runInline(guest = false, tap = true).first
    val guest = runInline(guest = true, tap = true).first
    assertEquals(listOf(1, 2), native, "native Compose")
    assertEquals(native, guest, "the guest's entry counts the same taps")
  }

  @Test fun samePixelsForRichTextWithStyledLinks() {
    val native = runPanel(guest = false, tap = false).second!!
    val guest = runPanel(guest = true, tap = false).second!!
    saveImage("ms4-49/richtext-native.png", native)
    saveImage("ms4-49/richtext-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-49/richtext-diff.png"), "pixels that differ between native Compose and the generated guest")
  }

  @Test fun aLinkTapReachesTheGuestsListenerAndAUrlWithoutOneOpensTheUri() {
    val native = runPanel(guest = false, tap = true).first
    val guest = runPanel(guest = true, tap = true).first
    // Compose: `Clickable` runs its listener; a `Url` with a listener runs that instead of opening; one without opens the URL.
    assertEquals(Outcome(listOf("privacy", "help"), listOf("https://example.test/terms", "https://example.test/about")), native, "native Compose")
    assertEquals(native, guest, "the guest's tap outcomes equal native Compose's")
  }

  /** The wire (frozen at 0.5.0): the golden text of a string with a span, a styled Url, a Clickable with a listener, and a string annotation. */
  @Test fun theWireIsFrozen() {
    val string = guestBuildAnnotatedString {
      append("Hi ")
      guestWithStyle(GuestSpanStyle(color = dev.keliver.compose.ui.graphics.Color(0xFF112233))) { append("you") }
      append(" ")
      guestWithLink(GuestLink.Url("https://x.test", GuestTextLinkStyles(GuestSpanStyle(background = dev.keliver.compose.ui.graphics.Color(0xFF445566))))) { append("here") }
      append(" ")
      guestWithLink(GuestLink.Clickable("t", null, GuestListener { })) { append("tap") }
      addStringAnnotation("tag", "value", 0, 2)
    }
    val links = mutableListOf<GuestLink>()
    val wire = string.toWire(links)
    assertEquals(1, links.size)
    assertEquals(
      """["Hi you here tap",[["s",3,6,{"color":4279312947}],["u",7,11,"https://x.test",{"style":{"background":4282668390}},-1],["c",12,15,"t",null,0],["a",0,2,"tag","value"]]]""",
      wire.json.toString(),
    )
    assertEquals(wire, AnnotatedStringWire(Json.parseToJsonElement(wire.json.toString())), "the codec's round trip")
  }

  /** A wire a newer guest wrote: an unknown annotation kind and an out-of-range one are skipped and reported once; the rest draws. */
  @Test fun aNewerGuestsWireDrawsWhatThisHostKnows() = runComposeUiTest {
    val reports = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.sink = { reports += it }
    GeneratedMismatches.reset()
    try {
      val wire = AnnotatedStringWire(Json.parseToJsonElement("""["abcdef",[["z",0,2,"future"],["s",0,99,{}],["a",1,3,"tag","v"],["s",0,3,{"color":4278190335}]]]"""))
      val shown = mutableListOf<androidx.compose.ui.text.AnnotatedString>()
      setContent {
        shown += rememberHostAnnotatedString(wire) { }
      }
      waitForIdle()
      val last = shown.last()
      assertEquals("abcdef", last.text)
      assertEquals(1, last.spanStyles.size, "the known span; the unknown kind and the out-of-range one are skipped")
      assertEquals(1, last.getStringAnnotations("tag", 0, 6).size)
      assertEquals(2, reports.size, "reports: $reports")
      assertTrue(reports.any { "'z'" in it } && reports.any { "outside the text" in it }, "reports: $reports")
    } finally {
      GeneratedMismatches.sink = before
    }
  }

  @Test fun theGuestsAnnotatedStringKeepsComposesSemantics() {
    val a = guestBuildAnnotatedString { append("ab") }
    val b = guestBuildAnnotatedString { append("cd") }
    assertEquals("abcd", (a + b).text)
    assertEquals("b", a.subSequence(1, 2).text)
    assertEquals("""["x",[]]""", GuestAnnotatedString("x").toWire(mutableListOf()).json.toString())
    assertNotEquals(a, b)
    // `pop` ends what `push` started; an annotation still open ends with the text.
    val open = guestBuildAnnotatedString {
      append("x")
      pushStyle(GuestSpanStyle(color = dev.keliver.compose.ui.graphics.Color(0xFF000000)))
      append("yz")
    }
    assertEquals("""["xyz",[["s",1,3,{"color":4278190080}]]]""", open.toWire(mutableListOf()).json.toString())
    // A subsequence clips the annotations that overlap it and moves them.
    assertEquals("""["yz",[["s",0,2,{"color":4278190080}]]]""", open.subSequence(1, 3).toWire(mutableListOf()).json.toString())
  }
}
