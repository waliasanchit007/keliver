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

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.LinkAnnotation
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.withLink
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-36 slice 2b: an annotated text that wraps in a narrow box (a bold span and a link in the middle of its lines), and a plain
 * `AnnotatedString` with no annotation, in a `Shell` frame (`ProductCorpusFrameGateTest.anAnnotatedTextInAShellFrameKeepsItsHeight`).
 * Not in `samples/guest`: that directory holds exactly the files the portal's ingest test checks.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnnotatedTextInANarrowBox() {
  Column {
    Text(
      buildAnnotatedString {
        append("Read the quick brown fox and the ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("terms") }
        append(" or ")
        withLink(LinkAnnotation.Url("https://example.test/terms")) { append("conditions") }
        append(" before it jumps over the lazy dog, then read it again")
      },
      modifier = Modifier.size(120.dp, 180.dp),
    )
    Text(buildAnnotatedString { append("No annotation at all, only a longer text that wraps a few times") }, modifier = Modifier.size(120.dp, 120.dp))
  }
}
