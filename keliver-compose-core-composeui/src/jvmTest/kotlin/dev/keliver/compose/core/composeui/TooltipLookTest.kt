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

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TooltipDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.windows.guest.PlainWithArrow as GuestPlainWithArrow
import dev.keliver.compose.core.composeui.windows.guest.PlainWithoutArrow as GuestPlainWithoutArrow
import dev.keliver.compose.core.composeui.windows.guest.RichPlain as GuestRichPlain
import dev.keliver.compose.core.composeui.windows.guest.RichRaised as GuestRichRaised
import dev.keliver.compose.core.composeui.windows.native.PlainWithArrow as NativePlainWithArrow
import dev.keliver.compose.core.composeui.windows.native.RichPlain as NativeRichPlain
import dev.keliver.compose.core.composeui.windows.native.RichRaised as NativeRichRaised
import dev.keliver.compose.material3.TooltipDefaults as GuestTooltipDefaults
import dev.keliver.compose.ui.unit.Dp as GuestDp
import dev.keliver.compose.ui.unit.DpSize as GuestDpSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Design §58: a tooltip's arrow (`TooltipDefaults.caretShape`) and a rich tooltip's elevations, one source on both sides. */
@OptIn(ExperimentalMaterial3Api::class)
class TooltipLookTest {
  private fun pair(index: Int, name: String, native: @Composable () -> Unit, guest: @Composable () -> Unit) =
    renderPair(index, CorpusEntry(name, native), CorpusEntry(name, guest), artifacts = "tooltipLook")

  @Test fun oneSourceDrawsWhatNativeComposeDraws() {
    val pairs = listOf(
      Triple("arrow", @Composable { NativePlainWithArrow(null) }, @Composable { GuestPlainWithArrow(null) }),
      Triple("large arrow", @Composable { NativePlainWithArrow(DpSize(32.dp, 20.dp)) }, @Composable { GuestPlainWithArrow(GuestDpSize(GuestDp(32f), GuestDp(20f))) }),
      Triple("raised", @Composable { NativeRichRaised(12.dp, 16.dp) }, @Composable { GuestRichRaised(GuestDp(12f), GuestDp(16f)) }),
      Triple("Compose's elevations", @Composable { NativeRichPlain() }, @Composable { GuestRichPlain() }),
      // The two numbers the generator's config repeats from Compose's internal tokens.
      Triple("the defaults named", @Composable { NativeRichPlain() }, @Composable { GuestRichRaised(GuestDp(0f), GuestDp(3f)) }),
    )
    for ((i, p) in pairs.withIndex()) {
      val o = pair(i, p.first, p.second, p.third)
      assertTrue(o.drew, "${p.first} draws something")
      assertEquals(0, o.pixels, "${p.first}: pixels that differ")
      assertEquals(o.nativeSemantics, o.guestSemantics, "${p.first}: semantics")
      assertTrue("Add to favorites" in o.nativeSemantics || "Rich text" in o.nativeSemantics, "${p.first}: the tooltip shows: ${o.nativeSemantics}")
    }
  }

  /** The controls: an arrow, its size and an elevation that do not cross are seen. */
  @Test fun aLostLookIsSeen() {
    assertNotEquals(0, pair(10, "lost arrow", { NativePlainWithArrow(null) }, { GuestPlainWithoutArrow() }).pixels, "no arrow")
    assertNotEquals(0, pair(11, "lost size", { NativePlainWithArrow(DpSize(32.dp, 20.dp)) }, { GuestPlainWithArrow(null) }).pixels, "Compose's size")
    assertNotEquals(0, pair(12, "lost shadow", { NativeRichRaised(0.dp, 16.dp) }, { GuestRichPlain() }).pixels, "Compose's shadow")
  }

  @Test fun theArrowsSizeIsComposes() {
    assertEquals(TooltipDefaults.caretSize.width.value, GuestTooltipDefaults.caretSize.width.value)
    assertEquals(TooltipDefaults.caretSize.height.value, GuestTooltipDefaults.caretSize.height.value)
  }
}
