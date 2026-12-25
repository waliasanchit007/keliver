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

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import dev.keliver.compose.core.composeui.themescope.guest.BarSlotsPanel as GuestBars
import dev.keliver.compose.core.composeui.themescope.guest.ButtonSlotsPanel as GuestButtons
import dev.keliver.compose.core.composeui.themescope.guest.ChipSlotsPanel as GuestChips
import dev.keliver.compose.core.composeui.themescope.guest.ContainerSlotsPanel as GuestContainers
import dev.keliver.compose.core.composeui.themescope.guest.DialogSlotsPanel as GuestDialogs
import dev.keliver.compose.core.composeui.themescope.guest.FieldSlotsPanel as GuestFields
import dev.keliver.compose.core.composeui.themescope.guest.PageSlotsPanel as GuestPages
import dev.keliver.compose.core.composeui.themescope.guest.PopupSlotsPanel as GuestPopups
import dev.keliver.compose.core.composeui.themescope.guest.TabSlotsPanel as GuestTabs
import dev.keliver.compose.core.composeui.themescope.native.BarSlotsPanel as NativeBars
import dev.keliver.compose.core.composeui.themescope.native.ButtonSlotsPanel as NativeButtons
import dev.keliver.compose.core.composeui.themescope.native.ChipSlotsPanel as NativeChips
import dev.keliver.compose.core.composeui.themescope.native.ContainerSlotsPanel as NativeContainers
import dev.keliver.compose.core.composeui.themescope.native.DialogSlotsPanel as NativeDialogs
import dev.keliver.compose.core.composeui.themescope.native.FieldSlotsPanel as NativeFields
import dev.keliver.compose.core.composeui.themescope.native.PageSlotsPanel as NativePages
import dev.keliver.compose.core.composeui.themescope.native.PopupSlotsPanel as NativePopups
import dev.keliver.compose.core.composeui.themescope.native.TabSlotsPanel as NativeTabs
import dev.keliver.compose.material3.SlotTextStyles
import dev.keliver.compose.ui.text.TextStyle as GuestTextStyle
import dev.keliver.compose.ui.text.font.FontStyle as GuestFontStyle
import dev.keliver.compose.ui.text.style.TextAlign as GuestTextAlign
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `LocalTextStyle.current.fontSize` inside a Button is the number the Button draws with (review of #605, BLOCKING 2). The guest knows it
 * from a table of its own (`SlotTextStyles`); here every entry of that table is what Material itself gives the slot, read by the same
 * source in both, in a theme whose styles are all different and under an outer style no role has.
 */
@OptIn(ExperimentalTestApi::class, KeliverGeneratedApi::class)
class SlotTextStylesTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private class Panel(
    val native: @Composable ((String, TextStyle) -> Unit) -> Unit,
    val guest: @Composable ((String, GuestTextStyle) -> Unit) -> Unit,
  )

  private val panels = listOf(
    Panel({ NativeButtons(it) }, { GuestButtons(it) }),
    Panel({ NativeContainers(it) }, { GuestContainers(it) }),
    Panel({ NativeChips(it) }, { GuestChips(it) }),
    Panel({ NativeFields(it) }, { GuestFields(it) }),
    Panel({ NativeBars(it) }, { GuestBars(it) }),
    Panel({ NativeTabs(it) }, { GuestTabs(it) }),
    Panel({ NativePages(it) }, { GuestPages(it) }),
    Panel({ NativeDialogs(it) }, { GuestDialogs(it) }),
    Panel({ NativePopups(it) }, { GuestPopups(it) }),
  )

  private fun describe(s: TextStyle) =
    "${s.fontSize.value}/${s.lineHeight.value}/${s.letterSpacing.value} w${s.fontWeight?.weight} italic=${s.fontStyle == FontStyle.Italic} centred=${s.textAlign == TextAlign.Center}"

  private fun describe(s: GuestTextStyle) =
    "${s.fontSize.value}/${s.lineHeight.value}/${s.letterSpacing.value} w${s.fontWeight?.weight} italic=${s.fontStyle == GuestFontStyle.Italic} centred=${s.textAlign == GuestTextAlign.Center}"

  @Test fun aSlotsTextStyleIsTheOneMaterialGivesIt() {
    val material = mutableMapOf<String, String>()
    val guest = mutableMapOf<String, String>()
    for (panel in panels) {
      runSkikoComposeUiTest(size = Size(1200f, 4000f), density = Density(1f)) {
        setContent { MaterialTheme { panel.native { slot, style -> material[slot] = describe(style) } } }
        waitForIdle()
      }
      hosts += guestOnHost { panel.guest { slot, style -> guest[slot] = describe(style) } }
    }
    val known = SlotTextStyles.slots + OUTSIDE
    val wrong = known.filter { material[it] != guest[it] }.map { "$it: Material ${material[it]}, the guest ${guest[it]}" }
    assertEquals(emptyList(), wrong, "slots whose text style the guest tells wrong")
    assertEquals(emptyList(), known.filter { it !in material }, "slots of the table that no panel shows")
    assertEquals(UNKNOWN, (guest.keys + material.keys) - known, "slots whose style the guest does not say it knows")
  }

  private companion object {
    /** Not a slot: the style around the widgets, where the panels' own `ProvideTextStyle` is read. */
    const val OUTSIDE = "around"

    /** A text field's label moves between two styles, as the field is empty or not. */
    val UNKNOWN = setOf("TextField.label")
  }
}
