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

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo

/*
 * NF5 B4e (docs/SHOW_BEFORE_COMPUTE.md 3.2, "Accessibility", docs/nf5-b4/DESIGN.md 4c): what a reveal is for a screen reader, a
 * keyboard and focus. Nothing here is public, and an app without reveals never reaches it.
 */

/** The live region starts this long after the tap, so a reveal that goes live sooner never queues a announcement behind the pane's title. */
internal const val REVEAL_LIVE_REGION_DELAY_MS: Long = 500L

/**
 * The ONE node an inert shell has in semantics (the layer over it carries it; the shell's own nodes and the entry shown before the
 * tap are cleared). It is an indeterminate progress bar: the platform names that in the user's language ("In progress" on Android),
 * and no host or guest code adds a string. Compose has no "busy" property; an indeterminate progress bar is what it has. [live] makes it
 * a polite live region (from [REVEAL_LIVE_REGION_DELAY_MS]); [onDismiss], when given, is the escape gesture (VoiceOver's two-finger scrub).
 * It has no click and no focusable child.
 */
internal fun Modifier.revealLoadingSemantics(live: Boolean, onDismiss: (() -> Unit)?): Modifier = clearAndSetSemantics {
  progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
  if (live) liveRegion = LiveRegionMode.Polite
  if (onDismiss != null) {
    dismiss {
      onDismiss()
      true
    }
  }
}
