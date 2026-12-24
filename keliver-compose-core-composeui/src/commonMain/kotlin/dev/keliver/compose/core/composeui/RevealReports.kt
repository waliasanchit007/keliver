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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos

/**
 * NF5 B4f (docs/nf5-b4/DESIGN.md 4f): where the retained container tells its host what the reveal did, as counts. A host
 * provides it around the guest's content ([ProvideRevealReports]); null (the default) means nothing is reported, which is
 * what a container did before this existed. Three arguments and no type of their own, so a host's listener, a log and a counter
 * all fit it: `(name, kind, detail)`, `name` one of
 *
 * - `nav.revealDeclined`: the guest answered `Decline`; `detail` is the reason (`noNavigation`, `otherKind`, `cancelled`);
 * - `nav.revealSkipped`: a tap on a marked row that could not reveal; `detail` is `notPrepared` or `outstanding`;
 * - `nav.revealTimeout`: `REVEAL_LIMIT` passed; `detail` is the state it passed in (`Revealed`, `Binding`, `Declining`);
 * - `nav.cancelTimeout`: `CANCEL_LIMIT` passed without the guest's ack (no detail);
 * - `nav.revealLive`: the reveal ended with the detail live; `detail` is the tap-to-live time in milliseconds, on the machine's
 *   clock, which does not run while the host is stopped.
 *
 * - `nav.layoutShift` (NF5 B2, I4b; only where the host asked, [ProvideRevealReports]): `detail` is the largest move of a shell node
 *   in dp, after a reveal that went live;
 * - `nav.parked` and `nav.disposed` (NF5 B2, [watchEntryLife]): what became of each entry the container keeps; `detail` of a
 *   disposal is `removedShown`, `dropped` or `popped`. Reported for entries of no kind too (`kind` is "" then).
 *
 * [kind] is the id of the kind on the row. The report is made on the main thread, in the frame that decided it, and costs one
 * call: a host that counts does one increment (a release build adds nothing else to a frame).
 */
public val LocalRevealReports: ProvidableCompositionLocal<((name: String, kind: String, detail: String?) -> Unit)?> =
  staticCompositionLocalOf { null }

/**
 * Provides [LocalRevealReports] around [content]: every report goes to [onReport], and a `nav.revealLive` also runs [afterBindDraw]
 * once the frame that drew the bound content has been drawn (the report is made at the start of that frame, so the next frame
 * callback is the first one after it was drawn). That is the moment a screen reader may be told the screen changed: iOS posts
 * `.screenChanged` from it, sooner and VoiceOver may read the old tree (A4b's `swapDrawn` does the same for the cached frame).
 * Android has its own signal (the pane title, B4e) and passes nothing.
 *
 * [measureLayoutShift] (NF5 B2, I4b, gate B-8; false by default, and false in every release build of the templates): the container
 * measures how far a node of a revealed shell moves when the destination's data fills it in, and reports `nav.layoutShift` (`kind`,
 * the largest move in dp, one decimal) once per reveal that went live. It puts a position callback on each widget an entry draws, so
 * only a Debug or benchmark host asks for it.
 */
@Composable
public fun ProvideRevealReports(
  onReport: (name: String, kind: String, detail: String?) -> Unit,
  afterBindDraw: () -> Unit = {},
  measureLayoutShift: Boolean = false,
  content: @Composable () -> Unit,
) {
  val currentReport by rememberUpdatedState(onReport)
  val currentDrawn by rememberUpdatedState(afterBindDraw)
  var lives by remember { mutableIntStateOf(0) }
  val reports = remember {
    { name: String, kind: String, detail: String? ->
      currentReport(name, kind, detail)
      if (name == "nav.revealLive") lives++
    }
  }
  LaunchedEffect(lives) {
    if (lives > 0) {
      withFrameNanos { }
      currentDrawn()
    }
  }
  CompositionLocalProvider(LocalRevealReports provides reports, LocalMeasureLayoutShift provides measureLayoutShift, content = content)
}
