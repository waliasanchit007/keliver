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
import dev.keliver.compose.core.composeui.samples.guest.PressedLinkPanel as GuestPressedLinkPanel
import dev.keliver.compose.core.composeui.samples.guest.RichTextPanel as GuestRichTextPanel
import dev.keliver.compose.core.composeui.samples.native.InlineContentPanel as NativeInlineContentPanel
import dev.keliver.compose.core.composeui.samples.native.PressedLinkPanel as NativePressedLinkPanel
import dev.keliver.compose.core.composeui.samples.native.RichTextPanel as NativeRichTextPanel
import dev.keliver.compose.foundation.text.appendInlineContent
import dev.keliver.compose.ui.text.AnnotatedString as GuestAnnotatedString
import dev.keliver.compose.ui.text.LinkAnnotation as GuestLink
import dev.keliver.compose.ui.text.LinkInteractionListener as GuestListener
import dev.keliver.compose.ui.text.Placeholder as GuestPlaceholder
import dev.keliver.compose.ui.text.PlaceholderVerticalAlign as GuestAlign
import dev.keliver.compose.ui.text.SpanStyle as GuestSpanStyle
import dev.keliver.compose.ui.text.TextLinkStyles as GuestTextLinkStyles
import dev.keliver.compose.ui.text.buildAnnotatedString as guestBuildAnnotatedString
import dev.keliver.compose.ui.text.withLink as guestWithLink
import dev.keliver.compose.ui.text.withStyle as guestWithStyle
import dev.keliver.compose.ui.unit.TextUnit as GuestTextUnit
import dev.keliver.compose.ui.unit.sp as guestSp
import dev.keliver.compose.wire.AnnotatedStringWire
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
          Box(Modifier.size(360.dp, 420.dp).testTag("slot")) {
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

  /** The pressed-link panel: the picture at rest, the picture while a press is HELD on the link, and what the listener got after the release. */
  private fun runPressed(guest: Boolean): Triple<androidx.compose.ui.graphics.ImageBitmap, androidx.compose.ui.graphics.ImageBitmap, List<String>> {
    lateinit var rest: androidx.compose.ui.graphics.ImageBitmap
    lateinit var held: androidx.compose.ui.graphics.ImageBitmap
    val listeners = mutableListOf<String>()
    runComposeUiTest {
      val host = if (guest) guestOnHost { GuestPressedLinkPanel(onLink = { listeners += it }) }.also { hosts += it } else null
      setContent {
        Theme(FakeUriHandler()) {
          Box(Modifier.size(240.dp, 80.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativePressedLinkPanel(onLink = { listeners += it })
          }
        }
      }
      if (host != null) pump(host) else waitForIdle()
      rest = onNodeWithTag("slot").captureToImage()
      val node = onNodeWithText("Hold here")
      val results = mutableListOf<TextLayoutResult>()
      node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
      val centre = results.single().getBoundingBox("Hold here".indexOf("here") + 1).center
      node.performTouchInput { down(centre) }
      waitForIdle()
      host?.let { pump(it) }
      held = onNodeWithTag("slot").captureToImage()
      node.performTouchInput { up() }
      waitForIdle()
      host?.let { pump(it) }
    }
    return Triple(rest, held, listeners.toList())
  }

  /** The PRESSED style is Compose's own on the host: a press held on the link draws what native Compose draws, and differs from the link at rest. */
  @Test fun aHeldPressDrawsTheLinksPressedStyle() {
    val native = runPressed(guest = false)
    val guest = runPressed(guest = true)
    saveImage("ms4-49/pressed-native.png", native.second)
    saveImage("ms4-49/pressed-guest.png", guest.second)
    assertEquals(0, differingPixels(native.first, guest.first, "ms4-49/pressed-rest-diff.png"), "the link at rest")
    assertEquals(0, differingPixels(native.second, guest.second, "ms4-49/pressed-held-diff.png"), "the link while pressed")
    assertTrue(differingPixels(native.first, native.second, "ms4-49/pressed-vs-rest.png") > 0, "native Compose draws the pressed style")
    assertEquals(listOf("hold"), native.third, "native: the release runs the listener")
    assertEquals(native.third, guest.third, "guest: the same")
  }

  /** The inline-content panel on native Compose or the guest: its picture, and the taps its second entry reported. */
  private fun runInline(guest: Boolean, tap: Boolean): Pair<List<String>, androidx.compose.ui.graphics.ImageBitmap> {
    lateinit var image: androidx.compose.ui.graphics.ImageBitmap
    val events = mutableListOf<String>()
    runComposeUiTest {
      val host = if (guest) guestOnHost { GuestInlineContentPanel(onEvent = { events += it }) }.also { hosts += it } else null
      setContent {
        Theme(FakeUriHandler()) {
          Box(Modifier.size(360.dp, 160.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeInlineContentPanel(onEvent = { events += it })
          }
        }
      }
      if (host != null) pump(host) else waitForIdle()
      image = onNodeWithTag("slot").captureToImage()
      if (tap) {
        // Each occurrence is its own instance with its own state, and is called with its own alternate text.
        for (label in listOf("[count]0", "[again]0", "[count]1")) {
          onNodeWithText(label).performTouchInput { click(center) }
          waitForIdle()
          host?.let { pump(it) }
        }
      }
    }
    return events.toList() to image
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
    // Compose: the id used twice has two instances (own state), the lambda gets the occurrence's alternate text, and the
    // entry no annotation names is not composed (no "unused" effect).
    assertEquals(listOf("[count]1", "[again]1", "[count]2"), native, "native Compose")
    assertEquals(native, guest, "the guest's entries behave the same")
  }

  /** Compose's `Placeholder` refuses an unspecified size; so does the guest's (in the guest, not on the host). */
  @Test fun aPlaceholderNeedsASize() {
    assertFailsWith<IllegalArgumentException> {
      androidx.compose.ui.text.Placeholder(androidx.compose.ui.unit.TextUnit.Unspecified, androidx.compose.ui.unit.TextUnit(1f, androidx.compose.ui.unit.TextUnitType.Sp), androidx.compose.ui.text.PlaceholderVerticalAlign.Center)
    }
    assertFailsWith<IllegalArgumentException> {
      GuestPlaceholder(GuestTextUnit.Unspecified, 1.guestSp, GuestAlign.Center)
    }
    assertFailsWith<IllegalArgumentException> {
      GuestPlaceholder(1.guestSp, GuestTextUnit.Unspecified, GuestAlign.Center)
    }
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

  /**
   * The annotation order is the APPLICATION order (the outer style before the style nested in it, as Compose's builder keeps
   * them, so the inner one wins), the offsets are UTF-16 units (a surrogate pair is two), a paragraph style is a `p`
   * annotation, and each inline occurrence goes out under its own id (`id#n`).
   */
  @Test fun theWireKeepsApplicationOrderUtf16OffsetsAndOccurrenceIds() {
    val string = guestBuildAnnotatedString {
      append("Hi ")
      guestWithStyle(GuestSpanStyle(color = dev.keliver.compose.ui.graphics.Color(0xFF112233))) {
        append("you")
        guestWithStyle(GuestSpanStyle(background = dev.keliver.compose.ui.graphics.Color(0xFF445566))) { append("!") }
      }
      append(" ")
      guestWithLink(GuestLink.Url("https://x.test")) { append("here") }
      append(" ")
      guestWithLink(GuestLink.Clickable("t", null, GuestListener { })) { append("tap") }
      guestWithStyle(dev.keliver.compose.ui.text.ParagraphStyle(textAlign = dev.keliver.compose.ui.text.style.TextAlign.Center)) {
        append("👍 ")
        appendInlineContent("i", "[i]")
        appendInlineContent("i", "[j]")
      }
      addStringAnnotation("tag", "value", 0, 2)
    }
    val wire = string.toWire(mutableListOf())
    assertEquals(
      """["Hi you! here tap👍 [i][j]",[["s",3,7,{"color":4279312947}],["s",6,7,{"background":4282668390}],["u",8,12,"https://x.test",null,-1],["c",13,16,"t",null,0],["p",16,25,{"textAlign":3}],["a",19,22,"androidx.compose.foundation.text.inlineContent","i#0"],["a",22,25,"androidx.compose.foundation.text.inlineContent","i#1"],["a",0,2,"tag","value"]]]""",
      wire.json.toString(),
    )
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

  /** One annotation this host cannot read skips only itself; a style field it does not know is reported once; no report holds the text. */
  @Test fun oneBadAnnotationSkipsOnlyItselfAndNoReportHoldsTheText() = runComposeUiTest {
    val reports = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.sink = { reports += it }
    GeneratedMismatches.reset()
    try {
      val wire = AnnotatedStringWire(
        Json.parseToJsonElement("""["secret text",[["s",0,3,{"fontWeight":"bad","newField":1}],["s",0,3,{"newField":2}],["a",1,3,"tag","v"]]]"""),
      )
      val shown = mutableListOf<androidx.compose.ui.text.AnnotatedString>()
      setContent {
        shown += rememberHostAnnotatedString(wire) { }
      }
      waitForIdle()
      val last = shown.last()
      assertEquals("secret text", last.text, "the string still draws")
      assertEquals(1, last.getStringAnnotations("tag", 0, 11).size, "the annotation after the bad one is kept")
      assertEquals(1, last.spanStyles.size, "the readable span is kept; the unreadable one is skipped")
      assertTrue(reports.none { "secret" in it }, "reports: $reports")
      assertTrue(reports.any { "'newField'" in it } && reports.any { "could not be read" in it }, "reports: $reports")
      assertEquals(reports.distinct(), reports, "each reported once")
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
