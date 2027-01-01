/*
 * What the guest on show says about the system bars (KeliverLine.kt's KeliverPage asks): Keliver 0.5.1 and later. An app on 0.5.0
 * gets groups/no-guest-bars.kt instead, because its libraries have no such question.
 */
@file:OptIn(KeliverExperimentalApi::class)

package @@PACKAGE@@

import androidx.compose.runtime.Composable
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.core.composeui.GuestSystemBars

@Composable
internal fun WithGuestBars(content: @Composable (GuestBars) -> Unit) = GuestSystemBars { guest ->
  content(GuestBars(guest.darkStatusBarIcons, guest.darkNavigationBarIcons, guest.background))
}
