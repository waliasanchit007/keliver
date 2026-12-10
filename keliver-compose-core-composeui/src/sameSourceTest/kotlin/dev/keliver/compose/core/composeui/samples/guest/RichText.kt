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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.LinkAnnotation
import dev.keliver.compose.ui.text.LinkInteractionListener
import dev.keliver.compose.ui.text.ParagraphStyle
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.TextLinkStyles
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextDecoration
import dev.keliver.compose.ui.text.withLink
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-49: rich text with links. A styled link whose listener is the app's (`Clickable`), a styled `Url` link with no
 * listener (the platform's `UriHandler` opens it), a `Url` link whose listener replaces opening it, a link in Material's
 * own link style, and plain span styles. [onLink] reports a tapped listener's name.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun RichTextPanel(onLink: (String) -> Unit) {
  val linkStyles = TextLinkStyles(SpanStyle(color = Color(0xFF1565C0), textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Bold))
  Column(Modifier.fillMaxWidth().padding(16.dp)) {
    Text(
      buildAnnotatedString {
        append("Read the ")
        withLink(LinkAnnotation.Url("https://example.test/terms", linkStyles)) { append("terms") }
        append(" and the ")
        withLink(LinkAnnotation.Clickable("privacy", linkStyles, LinkInteractionListener { onLink("privacy") })) { append("privacy policy") }
        append(".")
      },
    )
    Text(
      buildAnnotatedString {
        append("Replaced: ")
        withLink(LinkAnnotation.Url("https://example.test/help", linkInteractionListener = LinkInteractionListener { onLink("help") })) { append("help") }
        append(", Material's own style: ")
        withLink(LinkAnnotation.Url("https://example.test/about")) { append("about") }
      },
    )
    Text(
      buildAnnotatedString {
        append("Plain ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color(0xFFC62828))) { append("bold red") }
        append(" and ")
        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, background = Color(0xFFFFF59D))) { append("struck") }
        append(" text")
      },
    )
    // Nested styles: the inner style wins where they overlap (annotation order is application order).
    Text(
      buildAnnotatedString {
        withStyle(SpanStyle(color = Color(0xFF616161))) {
          append("Total: ")
          withStyle(SpanStyle(color = Color(0xFFC62828), fontWeight = FontWeight.Bold)) { append("₹500") }
          append(" due")
        }
      },
    )
    // A paragraph style, and a surrogate pair (the offsets are UTF-16 units) before a span.
    Text(
      buildAnnotatedString {
        withStyle(ParagraphStyle(textAlign = TextAlign.Center)) {
          append("👍 ")
          withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = Color(0xFFB3E5FC))) { append("ok") }
        }
      },
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

/** MS4-49: a link with a PRESSED style, so a press held on it draws differently from the link at rest. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PressedLinkPanel(onLink: (String) -> Unit) {
  val styles = TextLinkStyles(
    SpanStyle(color = Color(0xFF1565C0), textDecoration = TextDecoration.Underline),
    pressedStyle = SpanStyle(color = Color(0xFFC62828), background = Color(0xFFFFF59D)),
  )
  Text(
    buildAnnotatedString {
      append("Hold ")
      withLink(LinkAnnotation.Clickable("hold", styles, LinkInteractionListener { onLink("hold") })) { append("here") }
    },
    modifier = Modifier.padding(16.dp),
  )
}
